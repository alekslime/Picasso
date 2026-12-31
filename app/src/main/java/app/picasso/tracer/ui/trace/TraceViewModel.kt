package app.picasso.tracer.ui.trace

import app.picasso.tracer.domain.model.LineColor
import android.app.Activity
import android.graphics.SurfaceTexture
import android.net.Uri
import androidx.compose.ui.geometry.Offset
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.picasso.tracer.R
import app.picasso.tracer.camera.ArCoreAnchorSource
import app.picasso.tracer.camera.ArEngine
import app.picasso.tracer.camera.CameraManager
import app.picasso.tracer.camera.PaperWatcher
import app.picasso.tracer.camera.OverlayMode
import app.picasso.tracer.camera.RecordingExporter
import app.picasso.tracer.camera.RecordingSpeed
import app.picasso.tracer.data.ImageStore
import app.picasso.tracer.domain.model.CornerWarp
import app.picasso.tracer.domain.model.GuideType
import app.picasso.tracer.domain.model.HelpLevel
import app.picasso.tracer.domain.model.OverlayLayer
import app.picasso.tracer.domain.model.OverlayTransform
import app.picasso.tracer.domain.model.TraceFilter
import app.picasso.tracer.domain.repository.ProjectRepository
import app.picasso.tracer.domain.repository.SettingsRepository
import app.picasso.tracer.filters.FilterProcessor
import app.picasso.tracer.filters.GpuFilters
import app.picasso.tracer.filters.StepGenerator
import app.picasso.tracer.monetization.ProBilling
import app.picasso.tracer.monetization.ProEvent
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/** What a reset replaced, so it can be undone. */
private data class ResetSnapshot(val layerId: Long?, val transform: OverlayTransform, val opacity: Float)

@HiltViewModel
class TraceViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: ProjectRepository,
    val cameraManager: CameraManager,
    private val paperWatcher: PaperWatcher,
    private val arCore: ArCoreAnchorSource,
    private val proBilling: ProBilling,
    private val imageStore: ImageStore,
    private val filters: FilterProcessor,
    private val stepGenerator: StepGenerator,
    private val settings: SettingsRepository,
    recordingExporter: RecordingExporter,
) : ViewModel() {

    private val projectId: Long = savedStateHandle.get<Long>("projectId") ?: -1L

    private val _uiState = MutableStateFlow(TraceUiState())
    val uiState: StateFlow<TraceUiState> = _uiState.asStateFlow()

    /** Outlives this ViewModel just long enough to finish the save made on the way out. */
    private val exitSaveScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var beforeReset: ResetSnapshot? = null
    private var strobeJob: Job? = null

    private val arController = ArAnchorController(
        scope = viewModelScope,
        uiState = _uiState,
        cameraManager = cameraManager,
        paperWatcher = paperWatcher,
        arCore = arCore,
        onNeedsPro = ::showPro,
    )

    private val captureController = CaptureController(
        scope = viewModelScope,
        uiState = _uiState,
        cameraManager = cameraManager,
        arCore = arCore,
        imageStore = imageStore,
        settings = settings,
        recordingExporter = recordingExporter,
    )

    private val reference = ReferenceController(
        scope = viewModelScope,
        uiState = _uiState,
        imageStore = imageStore,
        filters = filters,
        stepGenerator = stepGenerator,
        settings = settings,
    )

    val filterThumbs: StateFlow<FilterThumbs?> = reference.filterThumbs

    private val layerController = LayerController(
        projectId = projectId,
        scope = viewModelScope,
        uiState = _uiState,
        repository = repository,
        imageStore = imageStore,
        filters = filters,
        onSwitchImage = ::showImage,
    )

    val cameraState = cameraManager.state
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), cameraManager.state.value)

    val recordingElapsedSec: StateFlow<Long> = captureController.recordingElapsedSec

    init {
        viewModelScope.launch {
            val project = repository.getProject(projectId)
            if (project == null) {
                _uiState.update { it.copy(loading = false, errorRes = R.string.project_not_found) }
            } else {
                _uiState.update {
                    it.copy(
                        project = project,
                        loading = false,
                        transform = project.transform,
                        opacity = project.opacity,
                        filter = project.filter,
                        gridVisible = project.gridVisible,
                        gridRows = project.gridRows,
                        gridCols = project.gridCols,
                        guideType = project.guideType,
                        brightness = project.brightness,
                        contrast = project.contrast,
                    )
                }
                if (!settings.settings.first().tutorialCompleted) {
                    _uiState.update { it.copy(showTutorial = true, tutorialStep = 0) }
                }
                if (project.filter.needsBitmap()) reference.applyBitmapFilter(project)
                layerController.refreshStackBitmaps()
                settings.settings.first().trainingLevel?.let { reference.applyTrainingLevel(it, persist = false) }
            }
        }
        startAutoSave()
        captureController.observe()
        layerController.observe()
        arController.observe()

        viewModelScope.launch {
            settings.settings.map { it.proUnlocked }.distinctUntilChanged().collect { pro ->
                _uiState.update { it.copy(proUnlocked = pro) }
            }
        }
        viewModelScope.launch {
            settings.settings.map { it.lineColor }.distinctUntilChanged().collect { color ->
                _uiState.update { it.copy(lineColor = color) }
            }
        }
        proBilling.connect()
        viewModelScope.launch {
            proBilling.events.collect { event ->
                when (event) {
                    ProEvent.Purchased -> _uiState.update { it.copy(noticeRes = R.string.pro_welcome, showPro = false) }
                    ProEvent.Restored, ProEvent.NothingToRestore, ProEvent.Cancelled -> Unit
                    ProEvent.Failed -> _uiState.update { it.copy(noticeRes = R.string.pro_failed) }
                    ProEvent.Unavailable -> _uiState.update { it.copy(noticeRes = R.string.pro_unavailable) }
                }
            }
        }
    }

    // --- Pro ---

    /** Opens the sheet that explains Pro; the price is filled in once Play answers. */
    private fun showPro() {
        _uiState.update { it.copy(showPro = true) }
        if (_uiState.value.proPrice != null) return
        viewModelScope.launch {
            val price = proBilling.proPrice()
            _uiState.update { it.copy(proPrice = price) }
        }
    }

    fun hidePro() {
        _uiState.update { it.copy(showPro = false) }
    }

    fun buyPro(activity: Activity) {
        // Closed first so a "billing unavailable" notice isn't hidden behind the sheet.
        hidePro()
        proBilling.buyPro(activity)
    }

    // --- Layers ---

    fun addLayer(source: Uri, name: String) = layerController.addLayer(source, name)

    fun selectLayer(layerId: Long?) = layerController.selectLayer(layerId)

    fun moveLayer(layerId: Long, offset: Int) = layerController.moveLayer(layerId, offset)

    fun setLayerVisible(layerId: Long, visible: Boolean) = layerController.setLayerVisible(layerId, visible)

    fun setBaseVisible(visible: Boolean) = layerController.setBaseVisible(visible)

    fun deleteLayer(layer: OverlayLayer) = layerController.deleteLayer(layer)

    fun setLayerOpacity(layerId: Long, opacity: Float) = layerController.setLayerOpacity(layerId, opacity)

    fun renameLayer(layerId: Long, name: String) = layerController.renameLayer(layerId, name)

    /**
     * Switches the displayed image. Filtered bitmaps and step layers belong to one image,
     * so both are dropped and rebuilt lazily for the new one.
     */
    private fun showImage(layerId: Long?, storeLeaving: Boolean = true) {
        reference.cancelForImageSwitch()
        val leaving = _uiState.value
        _uiState.update {
            val next = (if (storeLeaving) it.withActiveSettingsStored() else it).withActiveImage(layerId)
            next.copy(
                filteredBitmap = null,
                filterLoading = next.filter.needsBitmap() && next.trainingLevel == null,
                steps = emptyList(),
                stepIndex = null,
                stepsLoading = false,
            )
        }
        // The debounced saver would write the new image's settings; save the old ones right now.
        if (storeLeaving && leaving.activeLayerId != null) viewModelScope.launch { persist(leaving) }
        layerController.refreshStackBitmaps()
        val state = _uiState.value
        val project = state.project ?: return
        if (state.trainingLevel != null) {
            if (state.trainingLevel.stepLayerIndex != null) reference.ensureSteps()
        } else if (state.filter.needsBitmap()) {
            reference.applyBitmapFilter(project)
        }
    }

    // --- Persistence ---

    // Persists overlay state shortly after the last change that is actually stored. One-way:
    // saving never writes back into _uiState, so this cannot loop.
    private fun startAutoSave() {
        viewModelScope.launch {
            _uiState.autoSaves().collect { state -> persist(state) }
        }
    }

    /** Immediate save for screen exit; the debounced saver covers everything else. */
    fun saveNow() {
        // Leaving the screen cancels viewModelScope, which could drop this last write.
        exitSaveScope.launch { persist(_uiState.value) }
    }

    private suspend fun persist(state: TraceUiState) {
        val project = state.project ?: return
        if (state.loading) return
        val layer = state.activeLayer
        runCatching {
            // On screen is the base image's placement and filter, unless a layer is active: then
            // the base keeps what the project already holds and the layer gets the on-screen ones.
            val base = if (layer == null) project.copy(transform = state.transform, filter = state.filter) else project
            repository.updateProject(
                base.copy(
                    opacity = state.opacity,
                    gridVisible = state.gridVisible,
                    gridRows = state.gridRows,
                    gridCols = state.gridCols,
                    guideType = state.guideType,
                    brightness = state.brightness,
                    contrast = state.contrast,
                ),
            )
            if (layer != null && (layer.transform != state.transform || layer.filter != state.filter)) {
                repository.updateLayer(layer.copy(transform = state.transform, filter = state.filter))
            }
        }
    }

    // --- Transform, Opacity, Tutorial ---

    /** One gesture frame from the overlay, in view units; ignored while locked. Drift is display-only. */
    fun onOverlayGesture(pivot: Offset, pan: Offset, zoom: Float, rotation: Float) {
        if (_uiState.value.showTutorial && _uiState.value.tutorialStep == 0) {
            _uiState.update { it.copy(tutorialStep = 1) }
        }
        _uiState.update { state ->
            if (state.locked) return@update state
            val next = state.transform.applyGesture(pan.x, pan.y, zoom, rotation, pivot.x, pivot.y)
            state.copy(transform = next)
        }
    }

    fun setOpacity(opacity: Float) {
        _uiState.update { it.copy(opacity = opacity.coerceIn(0f, 1f)) }
    }

    fun toggleLock() {
        _uiState.update { state ->
            // Locking ends corner editing: the handles only make sense on a movable overlay.
            val next = state.copy(locked = !state.locked, editingCorners = state.editingCorners && state.locked)
            if (next.showTutorial && next.tutorialStep == 1 && next.locked) {
                next.copy(tutorialStep = 2)
            } else {
                next
            }
        }
    }

    /** Opening the panel advances to step 4 ("add a layer"); at step 4 it finishes. */
    fun onTutorialExpand() {
        val s = _uiState.value
        when (s.tutorialStep) {
            2 -> _uiState.update { it.copy(tutorialStep = 3) }
            3 -> completeTutorial()
            else -> Unit
        }
    }

    fun nextTutorialStep() {
        val s = _uiState.value
        if (!s.showTutorial) return
        if (s.tutorialStep >= 3) completeTutorial()
        else _uiState.update { it.copy(tutorialStep = it.tutorialStep + 1) }
    }

    fun skipTutorial() = completeTutorial()

    private fun completeTutorial() {
        _uiState.update { it.copy(showTutorial = false) }
        viewModelScope.launch { settings.setTutorialCompleted() }
    }

    // --- Perspective ---

    /** Shows the corner handles; the overlay is unlocked so it can be bent. */
    fun startCornerEditing() {
        _uiState.update { it.copy(editingCorners = true, locked = false) }
    }

    fun finishCornerEditing() {
        _uiState.update { it.copy(editingCorners = false) }
    }

    /** Moves one corner by ([dx], [dy]) fractions of the image box; only while editing. */
    fun moveCorner(index: Int, dx: Float, dy: Float) {
        _uiState.update {
            if (!it.editingCorners) it
            else it.copy(transform = it.transform.copy(warp = it.transform.warp.moved(index, dx, dy)))
        }
    }

    /** Takes the warp away; the overlay springs back flat. */
    fun resetCorners() {
        _uiState.update {
            if (it.transform.warp.isNone) it
            else it.copy(
                transform = it.transform.copy(warp = CornerWarp.NONE),
                placementTick = it.placementTick + 1,
            )
        }
    }

    fun flipHorizontal() {
        _uiState.update { it.copy(transform = it.transform.toggledFlipH(), placementTick = it.placementTick + 1) }
    }

    fun flipVertical() {
        _uiState.update { it.copy(transform = it.transform.toggledFlipV(), placementTick = it.placementTick + 1) }
    }

    fun resetView() {
        viewModelScope.launch {
            val opacity = settings.settings.first().defaultOpacity
            val current = _uiState.value
            val layer = current.activeLayer
            val currentOpacity = layer?.opacity ?: current.opacity
            if (current.transform == OverlayTransform.initial() && currentOpacity == opacity) return@launch
            beforeReset = ResetSnapshot(layer?.id, current.transform, currentOpacity)
            // A layer resets its own opacity; the base opacity stays with the base image.
            if (layer != null) runCatching { repository.updateLayer(layerController.liveLayer(layer).copy(opacity = opacity)) }
            _uiState.update {
                it.copy(
                    transform = OverlayTransform.initial(),
                    opacity = if (layer == null) opacity else it.opacity,
                    placementTick = it.placementTick + 1,
                    noticeRes = R.string.view_reset,
                )
            }
        }
    }

    /** Puts back the placement and opacity the last reset replaced, if that image is still on screen. */
    fun undoReset() {
        val before = beforeReset ?: return
        beforeReset = null
        val layer = _uiState.value.activeLayer
        if (layer?.id != before.layerId) return
        _uiState.update {
            it.copy(
                transform = before.transform,
                opacity = if (layer == null) before.opacity else it.opacity,
                placementTick = it.placementTick + 1,
            )
        }
        if (layer != null) layerController.setLayerOpacity(layer.id, before.opacity)
    }

    // --- AR Anchoring ---

    /** The viewfinder the AR anchor may look at. */
    fun watchViewfinder(view: android.view.View) = paperWatcher.watch(view)

    /** See [ArAnchorController.warp]; read it while drawing. */
    val anchorWarp get() = arController.warp

    fun toggleAnchorMode(activity: Activity) = arController.toggleAnchorMode(activity)

    fun setAnchorMode(mode: OverlayMode) = arController.setAnchorMode(mode)

    fun startCoreAnchor(activity: Activity, texture: SurfaceTexture, widthPx: Int, heightPx: Int) =
        arController.startCoreAnchor(activity, texture, widthPx, heightPx)

    fun resizeCoreAnchor(rotation: Int, widthPx: Int, heightPx: Int) = arCore.resize(rotation, widthPx, heightPx)

    fun retryArCore(activity: Activity) = arController.retryArCore(activity)

    // --- Filters, Steps & Training Wheels ---

    fun setFilter(filter: TraceFilter) = reference.setFilter(filter)

    fun setLineColor(color: LineColor) = reference.setLineColor(color)

    fun loadFilterThumbs() = reference.loadFilterThumbs()

    fun toggleSteps() = reference.toggleSteps()

    fun setTrainingLevel(level: HelpLevel?) = reference.applyTrainingLevel(level, persist = true)

    fun lessHelp() = reference.lessHelp()

    fun dismissHelpSuggestion() = reference.dismissHelpSuggestion()

    fun nextStep() = reference.nextStep()

    fun previousStep() = reference.previousStep()

    // --- Guides, Strobe, Torch, Light ---

    fun toggleGrid() {
        _uiState.update { it.copy(gridVisible = !it.gridVisible) }
    }

    /** Selecting a guide turns guides on; Off is expressed via toggleGrid/visible. */
    fun setGuideType(type: GuideType) {
        _uiState.update { it.copy(guideType = type, gridVisible = true) }
    }

    fun setGridRows(rows: Int) {
        _uiState.update { it.copy(gridRows = rows.coerceIn(1, 8)) }
    }

    fun setGridCols(cols: Int) {
        _uiState.update { it.copy(gridCols = cols.coerceIn(1, 8)) }
    }

    fun toggleStrobe() {
        strobeJob?.cancel()
        strobeJob = null
        if (_uiState.value.strobeOn) {
            _uiState.update { it.copy(strobeOn = false, strobePhase = true) }
            return
        }
        _uiState.update { it.copy(strobeOn = true, strobePhase = true) }
        strobeJob = viewModelScope.launch {
            // Half-period toggles: full on/off cycle takes 1/hz seconds.
            while (true) {
                val hz = _uiState.value.strobeHz.coerceIn(MIN_STROBE_HZ, MAX_STROBE_HZ)
                delay((500f / hz).toLong().coerceAtLeast(50L))
                _uiState.update { it.copy(strobePhase = !it.strobePhase) }
            }
        }
    }

    fun setStrobeHz(hz: Float) {
        _uiState.update { it.copy(strobeHz = hz.coerceIn(MIN_STROBE_HZ, MAX_STROBE_HZ)) }
    }

    fun setTorch(on: Boolean) {
        _uiState.update { it.copy(torchOn = on) }
        if (_uiState.value.arEngine == ArEngine.CORE) arCore.setTorch(on)
        else cameraManager.setTorch(on)
        // The locked exposure was measured in the old light.
        if (_uiState.value.focusLocked) applyFocusLock()
    }

    // --- Camera zoom & focus lock ---

    private var focusJob: Job? = null

    fun setCameraZoom(ratio: Float) {
        _uiState.update { it.copy(cameraZoom = ratio) }
        cameraManager.setZoom(ratio)
    }

    /** Holds focus, exposure and white balance still, so a hand over the paper doesn't shift them. */
    fun toggleFocusLock() {
        _uiState.update { it.copy(focusLocked = !it.focusLocked) }
        applyFocusLock()
    }

    private fun applyFocusLock() {
        focusJob?.cancel()
        if (_uiState.value.focusLocked) focusJob = viewModelScope.launch { cameraManager.lockFocus() }
        else cameraManager.unlockFocus()
    }

    /** CameraX forgets zoom and focus whenever the camera restarts (coming back to the app, leaving AR). */
    fun restoreCameraControls() {
        val state = _uiState.value
        if (state.arEngine == ArEngine.CORE) return
        if (state.cameraZoom != 1f) cameraManager.setZoom(state.cameraZoom)
        if (state.focusLocked) applyFocusLock()
    }

    /** Rebinds CameraX after ARCore releases the camera; restores the torch. */
    suspend fun rebindCamera(owner: LifecycleOwner) {
        cameraManager.bindPreview(owner)
        if (_uiState.value.torchOn && _uiState.value.arEngine != ArEngine.CORE) {
            cameraManager.setTorch(true)
        }
        restoreCameraControls()
    }

    fun toggleLight() {
        _uiState.update { it.copy(lightExpanded = !it.lightExpanded) }
    }

    fun setBrightness(brightness: Float) {
        _uiState.update { it.copy(brightness = brightness.coerceIn(-1f, 1f)) }
    }

    fun setContrast(contrast: Float) {
        _uiState.update {
            it.copy(contrast = contrast.coerceIn(GpuFilters.MIN_CONTRAST, GpuFilters.MAX_CONTRAST))
        }
    }

    fun resetLight() {
        _uiState.update { it.copy(brightness = 0f, contrast = 1f) }
    }

    // --- Capture & Wall Mode ---

    fun captureBeforeAfter() = captureController.captureBeforeAfter()

    fun saveImage() = captureController.saveImage()

    fun setRecordingSpeed(speed: RecordingSpeed) = captureController.setRecordingSpeed(speed)

    fun startRecording(withAudio: Boolean) = captureController.startRecording(withAudio)

    fun stopRecording() = captureController.stopRecording()

    fun exportTimelapse() = captureController.exportPending()

    fun discardTimelapse() = captureController.discardPending()

    fun notifyRecordingFailed() {
        _uiState.update { it.copy(noticeRes = R.string.recording_failed) }
    }

    fun notifyNoRecordingInAr() {
        _uiState.update { it.copy(noticeRes = R.string.recording_not_in_ar) }
    }

    fun clearNotice() {
        _uiState.update { it.copy(noticeRes = null) }
    }

    fun toggleWallMode() {
        _uiState.update { it.copy(wallMode = !it.wallMode) }
    }

    fun toggleTimelapse() = captureController.toggleTimelapse()

    fun setTimelapseInterval(seconds: Int) = captureController.setTimelapseInterval(seconds)

    override fun onCleared() {
        captureController.stop()
        arController.stop()
        cameraManager.unbind()
        super.onCleared()
    }
}
