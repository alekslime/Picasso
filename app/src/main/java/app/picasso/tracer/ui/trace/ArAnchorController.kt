package app.picasso.tracer.ui.trace

import android.app.Activity
import android.graphics.SurfaceTexture
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.picasso.tracer.R
import app.picasso.tracer.camera.ArCoreAnchorSource
import app.picasso.tracer.camera.ArEngine
import app.picasso.tracer.camera.ArStatus
import app.picasso.tracer.camera.CameraManager
import app.picasso.tracer.camera.OverlayMode
import app.picasso.tracer.camera.PaperWatcher
import app.picasso.tracer.camera.ScreenWarp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Coordinates ARCore and camera-picture anchoring for a trace session.
 * Falls back from ARCore to following the paper in the picture when ARCore is unavailable or fails mid-session.
 */
internal class ArAnchorController(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<TraceUiState>,
    private val cameraManager: CameraManager,
    private val paperWatcher: PaperWatcher,
    private val arCore: ArCoreAnchorSource,
    private val onNeedsPro: () -> Unit,
) {
    /**
     * How the camera sees the paper now, compared to when the overlay was placed. Compose state of its own:
     * it changes every camera frame, and reading it while drawing repaints without recomposing.
     */
    var warp by mutableStateOf(ScreenWarp.IDENTITY)
        private set

    fun observe() {
        scope.launch {
            arCore.warp.collect { warp = it }
        }
        scope.launch {
            arCore.previewSize.collect { size ->
                uiState.update { it.copy(arPreviewSize = size) }
            }
        }
        scope.launch {
            arCore.status.collect { status ->
                val wasCore = uiState.value.arEngine == ArEngine.CORE
                val fresh = uiState.value.arStatus != ArStatus.Locked
                uiState.update { it.copy(arStatus = status) }
                if (status == ArStatus.Locked && wasCore && fresh) {
                    uiState.update { it.copy(noticeRes = R.string.ar_locked_on) }
                }
                if (status == ArStatus.Failed && wasCore) {
                    // True AR failed mid-session: follow the paper in the picture instead.
                    startPaperAnchor()
                    uiState.update {
                        it.copy(arEngine = ArEngine.VISION, noticeRes = R.string.ar_core_fallback)
                    }
                }
            }
        }
    }

    fun toggleAnchorMode(activity: Activity) {
        if (uiState.value.overlayMode == OverlayMode.AR) {
            setAnchorMode(OverlayMode.CLASSIC)
        } else {
            enableArMode(activity)
        }
    }

    /** Kept for callers without an Activity; AR entry goes through [enableArMode]. */
    fun setAnchorMode(mode: OverlayMode) {
        if (mode == OverlayMode.AR) {
            startPaperAnchor()
            uiState.update { it.copy(overlayMode = OverlayMode.AR) }
        } else {
            stop()
            uiState.update {
                it.copy(
                    overlayMode = OverlayMode.CLASSIC,
                    arEngine = ArEngine.OFF,
                    arStatus = ArStatus.Idle,
                    arInstallNudged = false,
                )
            }
        }
    }

    private fun enableArMode(activity: Activity) {
        if (cameraManager.state.value.recording) {
            uiState.update { it.copy(noticeRes = R.string.ar_no_recording) }
            return
        }
        if (!uiState.value.proUnlocked) {
            // Say what Pro is and what it costs first; buying is a button on that sheet.
            onNeedsPro()
            return
        }
        // Following the picture starts instantly; true AR upgrades it once the surface is ready.
        if (uiState.value.arEngine != ArEngine.VISION) {
            startPaperAnchor()
            uiState.update { it.copy(overlayMode = OverlayMode.AR) }
        }
        arCore.whenSupported {
            if (!canUpgrade(activity)) return@whenSupported
            if (arCore.ensureInstalled(activity)) {
                uiState.update { it.copy(arEngine = ArEngine.CORE, arStatus = ArStatus.Searching) }
            } else {
                uiState.update { it.copy(noticeRes = R.string.ar_install, arInstallNudged = true) }
            }
        }
    }

    /** The user may have left AR, or the screen, while ARCore was being looked up. */
    private fun canUpgrade(activity: Activity) = !activity.isFinishing && !activity.isDestroyed &&
        uiState.value.overlayMode == OverlayMode.AR && uiState.value.arEngine != ArEngine.CORE

    /**
     * Called when the AR TextureView surface is ready. CameraX releases the
     * camera here so ARCore can take it through the shared session.
     */
    fun startCoreAnchor(activity: Activity, texture: SurfaceTexture, widthPx: Int, heightPx: Int) {
        if (uiState.value.arEngine != ArEngine.CORE) return
        paperWatcher.stop()
        cameraManager.unbind()
        arCore.start(activity, texture, widthPx, heightPx)
        uiState.update { it.copy(noticeRes = R.string.ar_searching) }
    }

    /** Auto-upgrades to true AR after the user returns from ARCore install. */
    fun retryArCore(activity: Activity) {
        if (uiState.value.overlayMode != OverlayMode.AR) return
        if (uiState.value.arEngine == ArEngine.CORE) return
        if (uiState.value.arInstallNudged) {
            // Still check silently: the user may have completed the install.
            arCore.whenSupported {
                if (canUpgrade(activity) && arCore.ensureInstalled(activity)) {
                    uiState.update { it.copy(arEngine = ArEngine.CORE, arStatus = ArStatus.Searching) }
                }
            }
            return
        }
        enableArMode(activity)
    }

    private fun startPaperAnchor() {
        arCore.stop()
        uiState.update { it.copy(arEngine = ArEngine.VISION, arStatus = ArStatus.Searching) }
        paperWatcher.start(
            onStatus = { status -> uiState.update { it.copy(arStatus = status) } },
            onWarp = { warp = it },
        )
    }

    fun stop() {
        paperWatcher.stop()
        arCore.stop()
        warp = ScreenWarp.IDENTITY
    }
}
