package app.picasso.tracer.camera

import android.app.Activity
import android.content.Context
import android.graphics.SurfaceTexture
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import com.google.ar.core.Anchor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Frame
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Point
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.google.ar.core.exceptions.CameraNotAvailableException
import app.picasso.tracer.BuildConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.EnumSet
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max

/** ARCore tracking status surfaced to the trace UI. */
enum class ArStatus { Idle, Searching, Locked, Failed }

/** What the anchor stands on, best first. */
private enum class SurfaceKind { PLANE, POINT, GUESS }

/**
 * True world-anchored drift via ARCore shared camera.
 *
 * CameraX keeps no camera here: in AR mode CameraX unbinds and this source
 * owns the rear camera through Camera2, sharing the capture session with
 * ARCore ([com.google.ar.core.SharedCamera]). The flat surface in the middle of
 * the view, where the paper is, becomes the anchor; every frame works out how that whole surface
 * looks on screen ([ScreenWarp.ofLevelSurface]) and [PaperFollower] turns it into [warp].
 * Stills reuse ARCore's own CPU image, so the session carries no extra
 * streams beyond our preview surface.
 *
 * Every ARCore/Camera2 call is guarded: any failure reports [ArStatus.Failed]
 * and the trace screen falls back to the motion-sensor anchor, so AR mode
 * can never strand the user without a camera.
 */
@Singleton
class ArCoreAnchorSource @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    /** Where things the user placed on the paper belong on screen now. */
    val warp = kotlinx.coroutines.flow.MutableStateFlow(ScreenWarp.IDENTITY)
    val status = kotlinx.coroutines.flow.MutableStateFlow(ArStatus.Idle)
    val previewSize = kotlinx.coroutines.flow.MutableStateFlow<Pair<Int, Int>?>(null)

    private var thread: HandlerThread? = null
    private var bg: Handler? = null
    private var session: Session? = null
    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var requestBuilder: CaptureRequest.Builder? = null
    private var anchor: Anchor? = null
    private var surface: SurfaceKind? = null
    private var searchingSinceNs = 0L
    private var frames = 0
    private val follower = PaperFollower()
    private val rest = RestDetector()
    private val sensors = context.getSystemService(SensorManager::class.java)
    @Volatile private var running = false
    private var resumed = false
    private var failedUpdates = 0
    private var gl: OffscreenGl? = null
    private var torchOn = false
    private var stillCallback: StillRequest? = null
    private var viewWidth = 1
    private var viewHeight = 1

    private val restListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val (x, y, z) = event.values
            val size = kotlin.math.sqrt(x * x + y * y + z * z)
            if (event.sensor.type == Sensor.TYPE_GYROSCOPE) rest.onTurnRate(event.timestamp, size)
            else rest.onAcceleration(event.timestamp, size)
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private data class StillRequest(
        val onResult: (File) -> Unit,
        val onError: () -> Unit,
    )

    /**
     * Calls [onSupported] on the main thread if this device can run ARCore. The first question after
     * an app start has to be looked up, so the answer may take a moment.
     */
    fun whenSupported(onSupported: () -> Unit) {
        runCatching {
            ArCoreApk.getInstance().checkAvailabilityAsync(context) { if (it.isSupported) onSupported() }
        }
    }

    /**
     * Ensures the ARCore APK is installed. Returns true when a session can be
     * created now; false when the Play Store flow was launched (retry on
     * resume) or installation failed.
     */
    fun ensureInstalled(activity: Activity): Boolean = runCatching {
        ArCoreApk.getInstance().requestInstall(activity, true) ==
            ArCoreApk.InstallStatus.INSTALLED
    }.getOrDefault(false)

    /**
     * Starts tracking. [previewSurface] backs the trace viewfinder TextureView
     * (buffer sized to the AR camera texture); [viewWidthPx]/[viewHeightPx]
     * are that view's pixel size for projection.
     */
    fun start(
        activity: Activity,
        previewTexture: SurfaceTexture,
        viewWidthPx: Int,
        viewHeightPx: Int,
    ) {
        stop()
        viewWidth = max(1, viewWidthPx)
        viewHeight = max(1, viewHeightPx)
        status.value = ArStatus.Searching
        val handler = startBackgroundThread()
        try {
            val arSession = Session(activity, EnumSet.of(Session.Feature.SHARED_CAMERA))
            session = arSession
            arSession.configure(
                Config(arSession).apply {
                    planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                    focusMode = Config.FocusMode.AUTO
                    updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    instantPlacementMode = Config.InstantPlacementMode.LOCAL_Y_UP
                },
            )
            @Suppress("DEPRECATION")
            arSession.setDisplayGeometry(
                activity.windowManager.defaultDisplay.rotation,
                viewWidth,
                viewHeight,
            )
            // The same picture ARCore projects for, so its matrices match what the viewfinder shows.
            val buffer = arSession.cameraConfig.textureSize
            previewTexture.setDefaultBufferSize(buffer.width, buffer.height)
            previewSize.value = buffer.width to buffer.height
            val previewSurface = Surface(previewTexture)

            val sharedCamera = arSession.sharedCamera
            val cameraId = arSession.cameraConfig.cameraId
            sharedCamera.setAppSurfaces(cameraId, listOf(previewSurface))
            running = true
            // Without a gyroscope the phone never counts as resting, and the overlay just follows ARCore.
            sensors.getDefaultSensor(Sensor.TYPE_GYROSCOPE)?.let { gyro ->
                sensors.registerListener(restListener, gyro, SensorManager.SENSOR_DELAY_GAME, handler)
                sensors.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)?.let {
                    sensors.registerListener(restListener, it, SensorManager.SENSOR_DELAY_GAME, handler)
                }
            }
            handler.post {
                try {
                    // update() runs on this thread, so the GL context has to live here too.
                    val offscreen = OffscreenGl().also { gl = it }
                    arSession.setCameraTextureName(offscreen.textureId)
                    openCamera(cameraId, sharedCamera, previewSurface, handler)
                } catch (e: Exception) {
                    fail(e)
                }
            }
        } catch (e: Exception) {
            fail(e)
        }
    }

    /** The viewfinder changed size or orientation: placements are measured afresh from there. */
    fun resize(rotation: Int, widthPx: Int, heightPx: Int) {
        bg?.post {
            viewWidth = max(1, widthPx)
            viewHeight = max(1, heightPx)
            runCatching { session?.setDisplayGeometry(rotation, viewWidth, viewHeight) }
            follower.reset()
            warp.value = follower.shown
        }
    }

    private fun startBackgroundThread(): Handler {
        val t = HandlerThread("arcore-anchor").apply { start() }
        thread = t
        return Handler(t.looper).also { bg = it }
    }

    private fun openCamera(
        cameraId: String,
        sharedCamera: com.google.ar.core.SharedCamera,
        previewSurface: Surface,
        handler: Handler,
    ) {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        try {
            manager.openCamera(
                cameraId,
                sharedCamera.createARDeviceStateCallback(
                    object : CameraDevice.StateCallback() {
                        override fun onOpened(device: CameraDevice) {
                            cameraDevice = device
                            createSession(device, sharedCamera, previewSurface, handler)
                        }

                        override fun onDisconnected(device: CameraDevice) {
                            device.close()
                            if (running) fail(IllegalStateException("AR camera disconnected"))
                        }

                        override fun onError(device: CameraDevice, error: Int) {
                            device.close()
                            if (running) fail(IllegalStateException("AR camera error $error"))
                        }
                    },
                    handler,
                ),
                handler,
            )
        } catch (e: SecurityException) {
            fail(e)
        } catch (e: CameraNotAvailableException) {
            fail(e)
        }
    }

    private fun createSession(
        device: CameraDevice,
        sharedCamera: com.google.ar.core.SharedCamera,
        previewSurface: Surface,
        handler: Handler,
    ) {
        try {
            val surfaces = ArrayList(sharedCamera.arCoreSurfaces).also { it.add(previewSurface) }
            device.createCaptureSession(
                surfaces,
                sharedCamera.createARSessionStateCallback(
                    object : CameraCaptureSession.StateCallback() {
                        override fun onConfigured(s: CameraCaptureSession) {
                            captureSession = s
                            startRepeating(device, surfaces, handler)
                        }

                        override fun onActive(s: CameraCaptureSession) {
                            // With a shared camera ARCore may only start once the capture session runs.
                            if (!running || resumed) return
                            try {
                                session?.resume()
                                resumed = true
                            } catch (e: Exception) {
                                fail(e)
                            }
                        }

                        override fun onConfigureFailed(s: CameraCaptureSession) {
                            fail(IllegalStateException("AR session configuration failed"))
                        }
                    },
                    handler,
                ),
                handler,
            )
        } catch (e: Exception) {
            fail(e)
        }
    }

    private fun startRepeating(
        device: CameraDevice,
        surfaces: List<Surface>,
        handler: Handler,
    ) {
        try {
            val builder = device.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).also {
                requestBuilder = it
                if (torchOn) it.set(CaptureRequest.FLASH_MODE, CaptureRequest.FLASH_MODE_TORCH)
            }
            for (surface in surfaces) builder.addTarget(surface)
            captureSession?.setRepeatingRequest(
                builder.build(),
                frameCallback,
                handler,
            )
        } catch (e: Exception) {
            fail(e)
        }
    }

    /** Drives tracking. Every repeating request must carry it, or tracking stops. */
    private val frameCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            s: CameraCaptureSession,
            request: CaptureRequest,
            result: android.hardware.camera2.TotalCaptureResult,
        ) {
            onFrame()
        }
    }

    private fun onFrame() {
        if (!running || !resumed) return
        val arSession = session ?: return
        val frame = try {
            arSession.update()
        } catch (e: Exception) {
            // One bad frame is fine; a session that never updates must fall back, not search forever.
            if (++failedUpdates >= MAX_FAILED_UPDATES) fail(e)
            return
        }
        failedUpdates = 0
        // One-shot still from ARCore's own CPU image: no extra session stream.
        val still = stillCallback
        if (still != null) {
            stillCallback = null
            saveCpuImage(frame, still)
        }
        if (frame.camera.trackingState != TrackingState.TRACKING) {
            follower.pause()
            if (status.value == ArStatus.Locked) status.value = ArStatus.Searching
            return
        }
        // A stopped anchor never comes back; a paused one does, in the right place.
        if (anchor?.trackingState == TrackingState.STOPPED) dropAnchor()
        findSurface(frame)
        val locked = anchor?.takeIf { it.trackingState == TrackingState.TRACKING } ?: return
        follow(frame, locked)
    }

    /**
     * Anchors to the flat surface in the middle of the view, not to any table that happens to be
     * found. Blank paper gives ARCore little to see, so after a while a lone point or a typical
     * tracing distance has to do; a better surface replaces it as soon as there is one.
     */
    private fun findSurface(frame: Frame) {
        if (surface == SurfaceKind.PLANE) return
        val now = System.nanoTime()
        if (searchingSinceNs == 0L) searchingSinceNs = now
        val x = viewWidth / 2f
        val y = viewHeight / 2f
        val hits = frame.hitTest(x, y)
        val plane = hits.firstOrNull { hit ->
            val it = hit.trackable as? Plane
            it != null && it.trackingState == TrackingState.TRACKING &&
                it.type == Plane.Type.HORIZONTAL_UPWARD_FACING && it.isPoseInPolygon(hit.hitPose)
        }
        if (plane != null) return lockOn(plane, SurfaceKind.PLANE)
        if (now - searchingSinceNs < PLANE_PATIENCE_NS || surface == SurfaceKind.POINT) return
        val point = hits.firstOrNull { it.trackable is Point && it.distance in MIN_POINT_M..MAX_POINT_M }
        if (point != null) return lockOn(point, SurfaceKind.POINT)
        if (surface == null) {
            frame.hitTestInstantPlacement(x, y, TYPICAL_DISTANCE_M).firstOrNull()?.let { lockOn(it, SurfaceKind.GUESS) }
        }
    }

    private fun lockOn(hit: HitResult, kind: SurfaceKind) {
        val next = runCatching { hit.createAnchor() }.getOrNull() ?: return
        dropAnchor()
        anchor = next
        surface = kind
        if (BuildConfig.DEBUG) android.util.Log.d(TAG, "locked on $kind at ${hit.distance} m")
    }

    private fun dropAnchor() {
        runCatching { anchor?.detach() }
        anchor = null
        surface = null
        follower.changeSurface()
    }

    private fun follow(frame: Frame, locked: Anchor) {
        val view = FloatArray(16)
        val proj = FloatArray(16)
        frame.camera.getViewMatrix(view, 0)
        frame.camera.getProjectionMatrix(proj, 0, 0.1f, 100f)
        val paper = ScreenWarp.ofLevelSurface(locked.pose.translation, view, proj, viewWidth, viewHeight) ?: return
        val now = System.nanoTime()
        val resting = rest.isResting(android.os.SystemClock.elapsedRealtimeNanos())
        warp.value = follower.onFrame(now, paper, resting)
        if (status.value == ArStatus.Searching) status.value = ArStatus.Locked
        if (BuildConfig.DEBUG && ++frames % LOG_EVERY == 0) logState(paper, resting)
    }

    /** Numbers to judge the anchor by on a real phone: adb logcat -s PicassoAr */
    private fun logState(paper: ScreenWarp, resting: Boolean) {
        val cx = viewWidth / 2f
        val cy = viewHeight / 2f
        val (x, y) = warp.value.map(cx, cy)
        val (rx, ry) = warp.value.map(cx + 100f, cy)
        val raw = paper.inverse()?.map(cx, cy)
        android.util.Log.d(
            TAG,
            "%s resting=%b move=(%.1f, %.1f)px size=%.3f raw=(%.4f, %.4f)m".format(
                java.util.Locale.ROOT, surface, resting, x - cx, y - cy,
                kotlin.math.hypot(rx - x, ry - y) / 100f, raw?.first ?: 0f, raw?.second ?: 0f,
            ),
        )
    }

    private fun saveCpuImage(frame: Frame, still: StillRequest) {
        try {
            frame.acquireCameraImage().use { image ->
                if (image.format != android.graphics.ImageFormat.YUV_420_888) {
                    still.onError()
                    return
                }
                val planes = image.planes
                val nv21 = YuvConverter.toNv21(
                    planes[0].buffer, planes[1].buffer, planes[2].buffer,
                    image.width, image.height,
                    planes[0].rowStride, planes[1].rowStride, planes[1].pixelStride,
                )
                val jpeg = YuvConverter.compressJpeg(nv21, image.width, image.height)
                val file = File.createTempFile("ar-still", ".jpg", context.cacheDir)
                file.writeBytes(jpeg)
                still.onResult(file)
            }
        } catch (_: Exception) {
            still.onError()
        }
    }

    /** One still from the AR camera feed. Works for timelapse/before-after in AR mode. */
    fun captureStill(onResult: (File) -> Unit, onError: () -> Unit) {
        if (!running || session == null) {
            onError()
            return
        }
        stillCallback = StillRequest(onResult, onError)
    }

    fun setTorch(on: Boolean) {
        torchOn = on
        val builder = requestBuilder ?: return
        val s = captureSession ?: return
        val handler = bg ?: return
        try {
            val characteristics = (context.getSystemService(Context.CAMERA_SERVICE) as CameraManager)
                .getCameraCharacteristics(session?.cameraConfig?.cameraId ?: return)
            if (characteristics.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) != true) return
            builder.set(
                CaptureRequest.FLASH_MODE,
                if (on) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF,
            )
            s.setRepeatingRequest(builder.build(), frameCallback, handler)
        } catch (_: Exception) {
        }
    }

    fun stop() {
        running = false
        previewSize.value = null
        stillCallback = null
        val worker = thread
        if (worker == null || Thread.currentThread() === worker) {
            release()
        } else {
            // Closing the session while the worker is inside update() crashes natively, so the
            // worker closes it itself; waiting means the camera is free when this returns.
            bg?.post { release() }
            worker.quitSafely()
            runCatching { worker.join(STOP_TIMEOUT_MS) }
        }
        worker?.quitSafely()
        thread = null
        bg = null
        if (status.value != ArStatus.Idle) status.value = ArStatus.Idle
        warp.value = ScreenWarp.IDENTITY
    }

    private fun release() {
        sensors.unregisterListener(restListener)
        runCatching { captureSession?.close() }
        captureSession = null
        requestBuilder = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        dropAnchor()
        follower.reset()
        rest.reset()
        searchingSinceNs = 0L
        runCatching { session?.pause() }
        runCatching { session?.close() }
        session = null
        resumed = false
        failedUpdates = 0
        runCatching { gl?.release() }
        gl = null
    }

    private fun fail(e: Exception) {
        android.util.Log.w(TAG, "AR anchor stopped", e)
        running = false
        status.value = ArStatus.Failed
        stop()
        status.value = ArStatus.Failed
    }

    private companion object {
        const val MAX_FAILED_UPDATES = 60
        const val STOP_TIMEOUT_MS = 1_500L
        const val TAG = "PicassoAr"
        const val LOG_EVERY = 10

        /** How long to wait for a real surface before settling for less. */
        const val PLANE_PATIENCE_NS = 2_000_000_000L
        const val MIN_POINT_M = 0.08f
        const val MAX_POINT_M = 1.5f

        /** A phone on a glass or a stand above the paper. */
        const val TYPICAL_DISTANCE_M = 0.22f
    }
}
