package app.picasso.tracer.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.Choreographer
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import app.picasso.tracer.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.Locale
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * The AR anchor for phones without ARCore: watches the paper through the viewfinder with
 * [PaperTracker] and says where the overlay belongs now.
 *
 * It looks at small copies of what the viewfinder shows, not at a camera stream of its own: many
 * phones can't run a fourth stream next to preview, video and stills, and this way recording works.
 *
 * While the phone rests, nothing on screen moves and the kept picture is renewed every second. So
 * when the phone is bumped, it is compared with how things looked just before, new pencil lines
 * included. Everything here runs on the main thread except the tracking itself.
 */
class PaperWatcher @Inject constructor(
    @ApplicationContext context: Context,
) {
    private val sensors = context.getSystemService(SensorManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val rest = RestDetector()

    private var viewfinder: View? = null
    private var onWarp: ((ScreenWarp) -> Unit)? = null
    private var onStatus: ((ArStatus) -> Unit)? = null
    private var worker: HandlerThread? = null
    private var tracker = PaperTracker()

    /** Results of an earlier [start] are ignored. */
    private var round = 0
    private var busy = false
    private var status = ArStatus.Idle
    private var shown = ScreenWarp.IDENTITY
    private var shownWhenKept = ScreenWarp.IDENTITY
    private var toScreen: ScreenWarp? = null
    private var hasKept = false

    /** Found the paper at least once since the phone came to rest. */
    private var settled = false
    private var misses = 0
    private var lastLookNs = 0L
    private var looks = 0

    private val restListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val (x, y, z) = event.values
            val size = sqrt(x * x + y * y + z * z)
            if (event.sensor.type == Sensor.TYPE_GYROSCOPE) rest.onTurnRate(event.timestamp, size)
            else rest.onAcceleration(event.timestamp, size)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val everyFrame = object : Choreographer.FrameCallback {
        override fun doFrame(frameTimeNanos: Long) {
            if (onWarp == null) return
            Choreographer.getInstance().postFrameCallback(this)
            if (!busy) look(frameTimeNanos)
        }
    }

    /** The CameraX viewfinder; the overlay must cover exactly the same area. */
    fun watch(view: View) {
        if (view === viewfinder) return
        viewfinder = view
        if (onWarp != null) restart()
    }

    fun start(onStatus: (ArStatus) -> Unit, onWarp: (ScreenWarp) -> Unit) {
        stop()
        this.onStatus = onStatus
        this.onWarp = onWarp
        worker = HandlerThread("paper-watcher").apply { start() }
        // Without a gyroscope the phone never counts as resting, and the overlay just follows the picture.
        sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { gyro ->
            sensors.registerListener(restListener, gyro, SensorManager.SENSOR_DELAY_GAME)
            sensors.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)?.let {
                sensors.registerListener(restListener, it, SensorManager.SENSOR_DELAY_GAME)
            }
        }
        restart()
        report(ArStatus.Searching)
        Choreographer.getInstance().postFrameCallback(everyFrame)
    }

    fun stop() {
        onWarp = null
        onStatus = null
        status = ArStatus.Idle
        Choreographer.getInstance().removeFrameCallback(everyFrame)
        sensors.unregisterListener(restListener)
        rest.reset()
        worker?.quitSafely()
        worker = null
        restart()
    }

    /** Whatever is on screen now is the new starting point. */
    private fun restart() {
        round++
        busy = false
        tracker = PaperTracker()
        shown = ScreenWarp.IDENTITY
        shownWhenKept = ScreenWarp.IDENTITY
        toScreen = null
        hasKept = false
        settled = false
        misses = 0
        lastLookNs = 0
        onWarp?.invoke(shown)
    }

    private fun report(next: ArStatus) {
        if (next == status) return
        status = next
        onStatus?.invoke(next)
    }

    private fun look(nowNs: Long) {
        val resting = rest.isResting(SystemClock.elapsedRealtimeNanos())
        if (!resting) settled = false
        val sinceNs = nowNs - lastLookNs
        val renew = !hasKept || (resting && settled)
        // Nothing moves while resting, and a paper that stays out of sight isn't worth a warm phone.
        if (renew && sinceNs < RENEW_NS) return
        if (misses > PATIENT_MISSES && sinceNs < RETRY_NS) return
        val texture = viewfinder?.let(::findTexture)?.takeIf { it.isAvailable && it.width > 0 && it.height > 0 } ?: return
        val scale = SHORT_SIDE / minOf(texture.width, texture.height).toFloat()
        val small = Bitmap.createBitmap(
            (texture.width * scale).roundToInt(), (texture.height * scale).roundToInt(), Bitmap.Config.ARGB_8888,
        )
        val placement = placementOf(texture, small)
        val before = toScreen
        if (before != null && !before.isSameAs(placement)) {
            // The viewfinder changed size or orientation.
            restart()
            return
        }
        toScreen = placement
        lastLookNs = nowNs
        texture.getBitmap(small)
        busy = true
        val started = round
        val using = tracker
        Handler(worker?.looper ?: return).post {
            val from = System.nanoTime()
            val image = small.toGray()
            small.recycle()
            val match = if (renew) null.also { using.keep(image) } else using.find(image)
            val spots = using.spotCount
            // Keep going from here before too little of the first picture is left in view.
            val renewed = match != null && !resting && match.share < THIN_SHARE && match.points >= SOLID_POINTS
            if (renewed) using.keep(image)
            val tookMs = (System.nanoTime() - from) / 1e6
            main.post {
                if (started != round) return@post
                busy = false
                if (renew) onKept(spots) else onLooked(match, renewed, resting)
                if (BuildConfig.DEBUG && (++looks % LOG_EVERY == 0 || renew)) {
                    val (x, y) = shown.map(texture.width / 2f, texture.height / 2f)
                    Log.d(
                        TAG,
                        "%s resting=%b spots=%d found=%d share=%.2f move=(%.1f, %.1f)px took=%.1fms".format(
                            Locale.ROOT, if (renew) "keep" else "look", resting, spots, match?.points ?: 0,
                            match?.share ?: 0f, x - texture.width / 2f, y - texture.height / 2f, tookMs,
                        ),
                    )
                }
            }
        }
    }

    private fun onKept(spots: Int) {
        shownWhenKept = shown
        hasKept = spots >= ENOUGH_SPOTS
        misses = 0
        report(if (hasKept) ArStatus.Locked else ArStatus.Searching)
    }

    private fun onLooked(match: PaperTracker.Match?, renewed: Boolean, resting: Boolean) {
        val place = toScreen ?: return
        val back = place.inverse()
        if (match == null || back == null) {
            if (++misses >= LOST_AFTER) report(ArStatus.Searching)
            return
        }
        misses = 0
        settled = resting
        shown = (place * match.warp * back * shownWhenKept).normalized() ?: shown
        if (renewed) shownWhenKept = shown
        onWarp?.invoke(shown)
        report(ArStatus.Locked)
    }

    /** From pixels of the small copy to pixels of the viewfinder. */
    private fun placementOf(texture: TextureView, small: Bitmap): ScreenWarp {
        val m = Matrix()
        m.setScale(texture.width / small.width.toFloat(), texture.height / small.height.toFloat())
        // The copy is the raw picture; CameraX then turns and crops it with these two.
        m.postConcat(texture.getTransform(null))
        m.postConcat(texture.matrix)
        m.postTranslate(texture.left.toFloat(), texture.top.toFloat())
        val values = FloatArray(9).also(m::getValues)
        return ScreenWarp(DoubleArray(9) { values[it].toDouble() })
    }

    private fun ScreenWarp.isSameAs(other: ScreenWarp) = m.indices.all { kotlin.math.abs(m[it] - other.m[it]) < 1e-3 }

    private fun findTexture(view: View): TextureView? = when (view) {
        is TextureView -> view
        is ViewGroup -> (0 until view.childCount).firstNotNullOfOrNull { findTexture(view.getChildAt(it)) }
        else -> null
    }

    private fun Bitmap.toGray(): GrayImage {
        val argb = IntArray(width * height).also { getPixels(it, 0, width, 0, 0, width, height) }
        return GrayImage(
            width, height,
            FloatArray(argb.size) {
                val c = argb[it]
                0.299f * (c shr 16 and 255) + 0.587f * (c shr 8 and 255) + 0.114f * (c and 255)
            },
        )
    }

    private companion object {
        const val TAG = "PicassoAr"
        const val LOG_EVERY = 10

        /** Pixels across the small copy: enough to place the overlay to about a screen pixel. */
        const val SHORT_SIDE = 240f
        const val RENEW_NS = 1_000_000_000L
        const val RETRY_NS = 300_000_000L
        const val ENOUGH_SPOTS = 14
        const val LOST_AFTER = 5
        const val PATIENT_MISSES = 60
        const val THIN_SHARE = 0.45f
        const val SOLID_POINTS = 16
    }
}
