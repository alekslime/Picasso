package app.picasso.tracer.ui.trace

import app.picasso.tracer.data.ImageStore
import app.picasso.tracer.domain.model.HelpLevel
import app.picasso.tracer.domain.model.LineColor
import app.picasso.tracer.domain.model.Project
import app.picasso.tracer.domain.model.TraceFilter
import app.picasso.tracer.domain.repository.SettingsRepository
import app.picasso.tracer.filters.FilterProcessor
import app.picasso.tracer.filters.ImageFilters
import app.picasso.tracer.filters.StepGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * How the reference image is shown: a filter, the step-by-step layers, or training wheels. The
 * three are mutually exclusive views of the active image, and their processed bitmaps belong to
 * that image, so switching images drops them ([cancelForImageSwitch]).
 */
internal class ReferenceController(
    private val scope: CoroutineScope,
    private val uiState: MutableStateFlow<TraceUiState>,
    private val imageStore: ImageStore,
    private val filters: FilterProcessor,
    private val stepGenerator: StepGenerator,
    private val settings: SettingsRepository,
) {
    private var thumbsJob: Job? = null
    private var filterJob: Job? = null
    private var stepsJob: Job? = null

    private val _filterThumbs = MutableStateFlow<FilterThumbs?>(null)
    val filterThumbs: StateFlow<FilterThumbs?> = _filterThumbs.asStateFlow()

    /** Stops filter and step work for the image being left. */
    fun cancelForImageSwitch() {
        filterJob?.cancel()
        stepsJob?.cancel()
    }

    // --- Filters ---

    fun setFilter(filter: TraceFilter) {
        val project = uiState.value.project ?: return
        filterJob?.cancel()
        // Filters, step layers and training wheels are mutually exclusive views of the reference.
        if (!filter.needsBitmap()) {
            uiState.update {
                it.copy(
                    filter = filter, filteredBitmap = null, filterLoading = false,
                    stepIndex = null, trainingLevel = null, suggestLessHelp = false,
                )
            }
            return
        }
        uiState.update {
            it.copy(
                filter = filter, filterLoading = true, stepIndex = null,
                trainingLevel = null, suggestLessHelp = false,
            )
        }
        applyBitmapFilter(project)
    }

    fun setLineColor(color: LineColor) {
        scope.launch { settings.setLineColor(color) }
    }

    /** Builds the filter picker's previews for the image being edited, once per image. */
    fun loadFilterThumbs() {
        val path = uiState.value.activeImagePath ?: return
        if (_filterThumbs.value?.path == path) return
        thumbsJob?.cancel()
        thumbsJob = scope.launch {
            val source = imageStore.loadBitmap(path, THUMB_DIMENSION) ?: return@launch
            _filterThumbs.value = withContext(Dispatchers.Default) {
                FilterThumbs(path, source, ImageFilters.edges(source), ImageFilters.posterize(source))
            }
        }
    }

    /** Renders the current bitmap filter for the active image. */
    fun applyBitmapFilter(project: Project) {
        filterJob?.cancel()
        filterJob = scope.launch {
            val filter = uiState.value.filter
            val path = uiState.value.activeImagePath ?: project.imagePath
            try {
                val source = imageStore.loadBitmap(path)
                    ?: throw IllegalStateException("Missing image")
                val bitmap = filters.filtered(path, source, filter)
                uiState.update {
                    if (it.filter == filter && it.activeImagePath == path) {
                        it.copy(filteredBitmap = bitmap, filterLoading = false)
                    } else it
                }
            } catch (_: Exception) {
                uiState.update { it.copy(filterLoading = false) }
            }
        }
    }

    // --- Step by step ---

    fun toggleSteps() {
        val state = uiState.value
        if (state.project == null) return
        if (state.trainingLevel != null) {
            uiState.update { it.copy(trainingLevel = null, suggestLessHelp = false) }
        }
        if (state.stepIndex != null) {
            stepsJob?.cancel()
            uiState.update { it.copy(stepIndex = null, stepsLoading = false) }
            return
        }
        if (state.steps.isNotEmpty()) {
            uiState.update { it.copy(stepIndex = 0) }
            return
        }
        stepsJob?.cancel()
        buildSteps(showFirst = true)
    }

    /** Builds the step layers for the active image without switching to the step view. */
    fun ensureSteps() {
        val state = uiState.value
        if (state.project == null) return
        if (state.steps.isNotEmpty() || state.stepsLoading) return
        buildSteps(showFirst = false)
    }

    fun nextStep() {
        uiState.update { state ->
            val index = state.stepIndex ?: return@update state
            state.copy(stepIndex = (index + 1).coerceAtMost(state.steps.lastIndex))
        }
    }

    fun previousStep() {
        uiState.update { state ->
            val index = state.stepIndex ?: return@update state
            state.copy(stepIndex = (index - 1).coerceAtLeast(0))
        }
    }

    /** Builds the active image's step layers; [showFirst] also opens the step view on step one. */
    private fun buildSteps(showFirst: Boolean) {
        val state = uiState.value
        val project = state.project ?: return
        uiState.update { it.copy(stepsLoading = true) }
        stepsJob = scope.launch {
            try {
                val path = state.activeImagePath ?: project.imagePath
                val source = imageStore.loadBitmap(path)
                    ?: throw IllegalStateException("Missing image")
                val steps = stepGenerator.buildSteps(path, source)
                uiState.update {
                    // Drop the result if the user switched images while it was building.
                    when {
                        it.activeImagePath != path -> it
                        showFirst -> it.copy(steps = steps, stepIndex = 0, stepsLoading = false)
                        else -> it.copy(steps = steps, stepsLoading = false)
                    }
                }
            } catch (_: Exception) {
                uiState.update { it.copy(stepsLoading = false) }
            }
        }
    }

    // --- Training wheels ---

    /**
     * Turns training wheels on at [level], or off with null. The processed reference layers
     * are built once and shared with the step-by-step feature. [persist] remembers the level.
     */
    fun applyTrainingLevel(level: HelpLevel?, persist: Boolean) {
        stepsJob?.cancel()
        filterJob?.cancel()
        uiState.update {
            it.copy(
                trainingLevel = level,
                stepIndex = null,
                stepsLoading = false,
                filterLoading = false,
                suggestLessHelp = false,
            )
        }
        if (persist) scope.launch { settings.setTrainingLevel(level) }
        if (level?.stepLayerIndex != null) ensureSteps()
    }

    /** Takes one level of help away; used by the "ready for less help?" suggestion. */
    fun lessHelp() {
        val level = uiState.value.trainingLevel ?: return
        applyTrainingLevel(level.lessHelp(), persist = true)
    }

    fun dismissHelpSuggestion() {
        uiState.update { it.copy(suggestLessHelp = false) }
    }

    private companion object {
        const val THUMB_DIMENSION = 160
    }
}
