package app.picasso.tracer.ui.trace

import android.graphics.Bitmap
import android.net.Uri
import app.picasso.tracer.camera.AnchorDrift
import app.picasso.tracer.camera.ArEngine
import app.picasso.tracer.camera.ArStatus
import app.picasso.tracer.camera.OverlayMode
import app.picasso.tracer.camera.RecordingSpeed
import app.picasso.tracer.domain.model.GuideType
import app.picasso.tracer.domain.model.HelpLevel
import app.picasso.tracer.domain.model.LineColor
import app.picasso.tracer.domain.model.OverlayLayer
import app.picasso.tracer.domain.model.OverlayTransform
import app.picasso.tracer.domain.model.Project
import app.picasso.tracer.domain.model.TraceFilter
import app.picasso.tracer.filters.StepGenerator
import app.picasso.tracer.filters.StepLayer
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.drop
import java.io.File

data class TraceUiState(
    val project: Project? = null,
    val loading: Boolean = true,
    val errorRes: Int? = null,
    val transform: OverlayTransform = OverlayTransform.initial(),
    /** Bumped when the transform jumps (reset, flip) so the overlay can animate it instead of snapping. */
    val placementTick: Int = 0,
    val opacity: Float = 0.5f,
    val locked: Boolean = false,
    // Session-only: the corner handles for perspective correction are showing.
    val editingCorners: Boolean = false,
    val filter: TraceFilter = TraceFilter.ORIGINAL,
    val filteredBitmap: Bitmap? = null,
    val filterLoading: Boolean = false,
    val gridVisible: Boolean = false,
    val gridRows: Int = 3,
    val gridCols: Int = 3,
    val guideType: GuideType = GuideType.GRID,
    val strobeOn: Boolean = false,
    val strobeHz: Float = 1f,
    val strobePhase: Boolean = true,
    val steps: List<StepLayer> = emptyList(),
    val stepIndex: Int? = null,
    val stepsLoading: Boolean = false,
    // Light tuning of the reference; saved with the project.
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    val lightExpanded: Boolean = false,
    val noticeRes: Int? = null,
    // AR anchor mode is session-only (reference pose dies with the session).
    val overlayMode: OverlayMode = OverlayMode.CLASSIC,
    val anchorDrift: AnchorDrift = AnchorDrift(),
    val arEngine: ArEngine = ArEngine.OFF,
    val arStatus: ArStatus = ArStatus.Idle,
    val arPreviewSize: Pair<Int, Int>? = null,
    val arInstallNudged: Boolean = false,
    val torchOn: Boolean = false,
    // Session-only: how the camera is held while drawing. Reapplied whenever the camera restarts.
    val cameraZoom: Float = 1f,
    val focusLocked: Boolean = false,
    // The sheet that explains Pro and its price before anything is bought.
    val showPro: Boolean = false,
    val proPrice: String? = null,
    val proUnlocked: Boolean = false,
    // Timelapse is session-only; frames land in Pictures/Picasso.
    val timelapseActive: Boolean = false,
    val timelapseIntervalSec: Int = 10,
    val timelapseCount: Int = 0,
    // Speed new video recordings are saved at (remembered in settings); processing is true while
    // a finished recording is still being sped up and filed.
    val recordingSpeed: RecordingSpeed = RecordingSpeed.DEFAULT,
    val recordingProcessing: Boolean = false,
    // Where the last finished recording was saved, so its "saved" snackbar can offer Share.
    val savedVideo: Uri? = null,
    /** How long the last saved timelapse plays. */
    val savedVideoMs: Long = 0,
    // A finished timelapse recording waiting for the user to pick a speed.
    val pendingTimelapse: PendingTimelapse? = null,
    val beforeAfterSaving: Boolean = false,
    val stillSaving: Boolean = false,
    val wallMode: Boolean = false,
    val showTutorial: Boolean = false,
    val tutorialStep: Int = 0,
    // Extra reference images on this project. Session-only selection: null = base image.
    val layers: List<OverlayLayer> = emptyList(),
    val activeLayerId: Long? = null,
    val layerBusy: Boolean = false,
    // Processed bitmaps for stacked images other than the active one, by stack key.
    val stackBitmaps: Map<Long, StackBitmap> = emptyMap(),
    // Training wheels: null = off. The level is remembered across sessions in settings.
    val trainingLevel: HelpLevel? = null,
    // Set after a finished tracing is saved: offers to take one level of help away.
    val suggestLessHelp: Boolean = false,
    // Colour of outline drawings (remembered in settings).
    val lineColor: LineColor = LineColor.DARK,
) {
    /** True when the image on screen is a line drawing, which [lineColor] applies to. */
    val showsOutline: Boolean
        get() {
            val step = if (trainingLevel != null) trainingLevel.stepLayerIndex else stepIndex
            return when {
                step != null -> step in StepGenerator.OUTLINE_LAYERS
                trainingLevel != null -> false
                else -> filter == TraceFilter.EDGES
            }
        }

    /** True when training wheels are on and there is still help left to remove. */
    val canGraduate: Boolean
        get() = trainingLevel?.canGraduate == true

    /** The image the overlay, filters, steps and wall mode currently use. */
    val activeImagePath: String?
        get() = layers.firstOrNull { it.id == activeLayerId }?.imagePath ?: project?.imagePath

    /** The layer on screen, or null when the base image is active. */
    val activeLayer: OverlayLayer?
        get() = layers.firstOrNull { it.id == activeLayerId }

    /**
     * Copies the on-screen placement and filter back into whichever image owns them (the base
     * project, or the active layer), so they survive switching to another image.
     */
    fun withActiveSettingsStored(): TraceUiState {
        val layer = activeLayer
        return if (layer == null) {
            copy(project = project?.copy(transform = transform, filter = filter))
        } else {
            copy(
                layers = layers.map {
                    if (it.id == layer.id) it.copy(transform = transform, filter = filter) else it
                },
            )
        }
    }

    /**
     * Shows [layerId]'s image (null = the base image): loads that image's own placement and
     * filter onto the screen. The overlay springs from the old placement to the new one.
     */
    fun withActiveImage(layerId: Long?): TraceUiState {
        val layer = layers.firstOrNull { it.id == layerId }
        return copy(
            activeLayerId = layer?.id,
            transform = layer?.transform ?: project?.transform ?: transform,
            filter = layer?.filter ?: project?.filter ?: filter,
            placementTick = placementTick + 1,
        )
    }
}

/** A finished 1x recording in private storage, not yet sped up and saved. */
data class PendingTimelapse(val source: File, val stamp: Long, val recordedMs: Long)

/** The parts of [TraceUiState] that get stored; anything else changing must not touch auto-save. */
private data class SavedFields(
    val project: Project?,
    val activeLayerId: Long?,
    val transform: OverlayTransform,
    val filter: TraceFilter,
    val opacity: Float,
    val gridVisible: Boolean,
    val gridRows: Int,
    val gridCols: Int,
    val guideType: GuideType,
    val brightness: Float,
    val contrast: Float,
)

private fun TraceUiState.savedFields() = SavedFields(
    project, activeLayerId, transform, filter, opacity, gridVisible, gridRows, gridCols, guideType,
    brightness, contrast,
)

/**
 * States worth saving: one per settled change to a stored field. Compare flash and AR drift update
 * the state many times a second, so without the filter the debounce would never fire.
 */
@OptIn(FlowPreview::class)
internal fun Flow<TraceUiState>.autoSaves(quietMs: Long = 600): Flow<TraceUiState> =
    distinctUntilChangedBy { it.savedFields() }.drop(1).debounce(quietMs)

/** Small previews of one image for the filter picker; the GPU filters reuse [source]. */
data class FilterThumbs(
    val path: String,
    val source: Bitmap,
    val edges: Bitmap,
    val posterized: Bitmap,
)
