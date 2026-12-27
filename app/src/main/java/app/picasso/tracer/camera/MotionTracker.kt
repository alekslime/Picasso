package app.picasso.tracer.camera

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.display.DisplayManager
import android.view.Display
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Feeds [AnchorDrift] for AR anchor mode from the game rotation-vector
 * sensor. The first frame after [start] becomes the reference pose; later
 * frames are converted to a smoothed, clamped screen-space drift so the
 * overlay counter-moves with the phone and appears fixed to the paper.
 *
 * Deliberately behind this seam: an ARCore session can replace the
 * sensor math later without changing ViewModel or UI code.
 */
@Singleton
class MotionTracker @Inject constructor(
    @ApplicationContext private val appContext: Context,
) : SensorEventListener {

    private val sensorManager =
        appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val displays = appContext.getSystemService(DisplayManager::class.java)
    private val sensor: Sensor? =
        sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)

    val available: Boolean get() = sensor != null

    private var onDrift: ((AnchorDrift) -> Unit)? = null
    private var reference: FloatArray? = null
    private var smoothed = AnchorDrift()

    fun start(onDrift: (AnchorDrift) -> Unit) {
        stop()
        val s = sensor ?: run {
            onDrift(AnchorDrift())
            return
        }
        this.onDrift = onDrift
        reference = null
        smoothed = AnchorDrift()
        sensorManager.registerListener(this, s, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        sensorManager.unregisterListener(this)
        onDrift = null
        reference = null
        smoothed = AnchorDrift()
    }

    override fun onSensorChanged(event: SensorEvent) {
        val emit = onDrift ?: return
        val current = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(current, event.values)
        val ref = reference
        if (ref == null) {
            reference = current
            return
        }
        val metrics = appContext.resources.displayMetrics
        val longSide = maxOf(metrics.widthPixels, metrics.heightPixels).toFloat()
        val turns = displays.getDisplay(Display.DEFAULT_DISPLAY)?.rotation ?: 0
        val raw = ArProjection.turnDrift(ref, current, longSide * FOCAL_PER_LONG_SIDE, turns) ?: return
        val limit = longSide * MAX_DRIFT_PER_LONG_SIDE
        val target = AnchorDrift(
            x = raw.x.coerceIn(-limit, limit),
            y = raw.y.coerceIn(-limit, limit),
            rotationDeg = raw.rotationDeg.coerceIn(-MAX_DRIFT_DEG, MAX_DRIFT_DEG),
        )
        // Ignore micro-jitter, then low-pass smooth what remains.
        smoothed = AnchorDrift(
            x = smooth(smoothed.x, target.x),
            y = smooth(smoothed.y, target.y),
            rotationDeg = smooth(smoothed.rotationDeg, target.rotationDeg),
        )
        emit(smoothed)
    }

    private fun smooth(previous: Float, target: Float): Float {
        if (abs(target - previous) < DEAD_ZONE) return previous
        return previous + (target - previous) * SMOOTHING
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private companion object {
        /** A phone's main camera sees about 65 degrees along the viewfinder, which is about 3/4 of the screen. */
        const val FOCAL_PER_LONG_SIDE = 0.6f
        const val MAX_DRIFT_PER_LONG_SIDE = 0.4f
        const val MAX_DRIFT_DEG = 30f
        const val SMOOTHING = 0.25f
        const val DEAD_ZONE = 0.35f
    }
}
