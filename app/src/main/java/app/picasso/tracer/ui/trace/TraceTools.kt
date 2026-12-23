package app.picasso.tracer.ui.trace

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.res.stringResource
import app.picasso.tracer.R

/** The Tools sheet's four tabs: image, guides, assist and capture. */
@Composable
internal fun TraceToolsSheet(
    state: TraceUiState,
    recording: Boolean,
    filterThumbs: FilterThumbs?,
    viewModel: TraceViewModel,
    onClose: () -> Unit,
    onAddLayer: () -> Unit,
    onToggleAnchor: () -> Unit,
    onRecordToggle: () -> Unit,
) {
    ToolsSheet(
        onDismiss = onClose,
        image = {
            LayersBar(
                layers = state.layers,
                activeLayerId = state.activeLayerId,
                baseVisible = state.project?.baseVisible ?: true,
                busy = state.layerBusy,
                onSelect = viewModel::selectLayer,
                onMove = viewModel::moveLayer,
                onToggleVisible = { id ->
                    if (id == null) {
                        viewModel.setBaseVisible(state.project?.baseVisible != true)
                    } else {
                        viewModel.setLayerVisible(id, state.layers.firstOrNull { it.id == id }?.visible != true)
                    }
                },
                onAdd = onAddLayer,
                onDelete = viewModel::deleteLayer,
                onOpacity = viewModel::setLayerOpacity,
                onRename = viewModel::renameLayer,
            )
            FlipBar(onFlipH = viewModel::flipHorizontal, onFlipV = viewModel::flipVertical)
            PerspectiveBar(
                onFix = {
                    // The handles live over the camera, so get out of the way.
                    onClose()
                    viewModel.startCornerEditing()
                },
            )
            LaunchedEffect(state.activeImagePath) { viewModel.loadFilterThumbs() }
            FilterBar(
                selected = state.filter,
                thumbs = filterThumbs?.takeIf { it.path == state.activeImagePath },
                lineColor = state.lineColor,
                onSelect = viewModel::setFilter,
                onLineColor = viewModel::setLineColor,
            )
            LightBar(
                expanded = state.lightExpanded,
                brightness = state.brightness,
                contrast = state.contrast,
                onToggle = viewModel::toggleLight,
                onBrightness = viewModel::setBrightness,
                onContrast = viewModel::setContrast,
                onReset = viewModel::resetLight,
            )
        },
        guides = {
            GridBar(
                visible = state.gridVisible,
                type = state.guideType,
                rows = state.gridRows,
                columns = state.gridCols,
                onToggle = viewModel::toggleGrid,
                onType = viewModel::setGuideType,
                onRows = viewModel::setGridRows,
                onColumns = viewModel::setGridCols,
            )
            TrainingWheelsBar(
                level = state.trainingLevel,
                lineColor = state.lineColor,
                onSelect = viewModel::setTrainingLevel,
                onLineColor = viewModel::setLineColor,
            )
            StepsBar(
                active = state.stepIndex != null,
                onToggle = {
                    // Its controls live over the camera, so get out of the way.
                    if (state.stepIndex == null) onClose()
                    viewModel.toggleSteps()
                },
            )
        },
        assist = {
            AnchorBar(
                mode = state.overlayMode,
                engine = state.arEngine,
                status = state.arStatus,
                isPro = state.proUnlocked,
                onToggle = onToggleAnchor,
            )
            StrobeBar(
                enabled = state.strobeOn,
                hz = state.strobeHz,
                onToggle = viewModel::toggleStrobe,
                onHz = viewModel::setStrobeHz,
            )
        },
        capture = {
            RecordBar(
                recording = recording,
                speed = state.recordingSpeed,
                processing = state.recordingProcessing,
                onSpeed = viewModel::setRecordingSpeed,
                onToggle = onRecordToggle,
            )
            TimelapseBar(
                active = state.timelapseActive,
                intervalSec = state.timelapseIntervalSec,
                frameCount = state.timelapseCount,
                onToggle = viewModel::toggleTimelapse,
                onInterval = viewModel::setTimelapseInterval,
            )
            BeforeAfterBar(
                saving = state.beforeAfterSaving,
                onClick = {
                    onClose()
                    viewModel.captureBeforeAfter()
                },
            )
            WallModeBar(onClick = viewModel::toggleWallMode)
            PicassoFilterChip(
                selected = false,
                onClick = {
                    onClose()
                    viewModel.saveImage()
                },
                label = stringResource(R.string.save_image),
            )
        },
    )
}
