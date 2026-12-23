package app.picasso.tracer.ui.trace

import app.picasso.tracer.ui.common.labelRes
import app.picasso.tracer.domain.model.LineColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.animation.core.animateFloatAsState
import android.view.accessibility.AccessibilityManager
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import app.picasso.tracer.ui.common.shareVideo
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.picasso.tracer.MainActivity
import app.picasso.tracer.R
import kotlinx.coroutines.delay
import app.picasso.tracer.camera.ArEngine
import app.picasso.tracer.camera.OverlayMode
import app.picasso.tracer.domain.model.TraceFilter
import app.picasso.tracer.filters.GpuFilters
import app.picasso.tracer.ui.permission.CameraPermissionScreen
import app.picasso.tracer.ui.theme.PicassoBlack
import app.picasso.tracer.ui.theme.PicassoBlack
import app.picasso.tracer.ui.theme.PicassoOchre
import app.picasso.tracer.ui.theme.PicassoInk
import app.picasso.tracer.ui.theme.PicassoPaper
import app.picasso.tracer.ui.theme.PicassoPaperMuted
import java.io.File

/** How long the controls stay after locking or touching the screen before focus mode hides them. */
private const val FOCUS_DELAY_MS = 3_000L

@Composable
fun TraceScreen(
    onBack: () -> Unit,
    viewModel: TraceViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    // Strings come from LocalResources so they follow configuration changes (e.g. language).
    val resources = LocalResources.current
    val activity = context as? Activity
    // The top of this screen is the live camera (or a black wall view), so keep status-bar icons light
    // even when the app theme is Light, and restore the previous style when leaving.
    val view = LocalView.current
    DisposableEffect(activity) {
        val controller = activity?.window?.let { WindowCompat.getInsetsController(it, view) }
        val previous = controller?.isAppearanceLightStatusBars
        controller?.isAppearanceLightStatusBars = false
        onDispose {
            if (controller != null && previous != null) controller.isAppearanceLightStatusBars = previous
        }
    }
    val state by viewModel.uiState.collectAsState()
    val layerName = stringResource(R.string.layer_default_name, state.layers.size + 1)
    val pickLayerImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) viewModel.addLayer(uri, layerName)
    }
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var permanentlyDenied by remember { mutableStateOf(false) }
    val requestPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasPermission = granted
        if (!granted) {
            val activity = context as? MainActivity
            permanentlyDenied = activity?.let {
                !ActivityCompat.shouldShowRequestPermissionRationale(it, Manifest.permission.CAMERA)
            } ?: true
        }
    }

    if (!hasPermission) {
        CameraPermissionScreen(
            permanentlyDenied = permanentlyDenied,
            onGrant = { requestPermission.launch(Manifest.permission.CAMERA) },
            onOpenSettings = {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    },
                )
            },
        )
        return
    }

    // Tracing sessions run long; never let the screen sleep here.
    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose {
            viewModel.saveNow()
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    val cameraState by viewModel.cameraState.collectAsState()
    val filterThumbs by viewModel.filterThumbs.collectAsState()
    val recordingElapsedSec by viewModel.recordingElapsedSec.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var showAudioDialog by remember { mutableStateOf(false) }
    val haptics = LocalHapticFeedback.current

    var toolsOpen by remember { mutableStateOf(false) }
    val dockOpacity = state.activeLayer?.opacity ?: state.opacity

    // Focus mode: once the overlay is locked, the controls fade so only the drawing is left. Touching
    // the screen or using a control brings them back. Never with TalkBack, which needs them present.
    val touchExploration = remember {
        context.getSystemService(AccessibilityManager::class.java)?.isTouchExplorationEnabled == true
    }
    var wakeTick by remember { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    LaunchedEffect(
        state.locked, wakeTick, toolsOpen, dockOpacity, state.torchOn, state.showTutorial,
        cameraState.recording, state.placementTick,
    ) {
        focused = false
        if (state.locked && !toolsOpen && !state.showTutorial && !touchExploration) {
            delay(FOCUS_DELAY_MS)
            focused = true
        }
    }
    val chromeAlpha by animateFloatAsState(
        targetValue = if (focused) 0f else 1f,
        animationSpec = tween(if (focused) 600 else 150),
        label = "chrome",
    )
    val chromeShown = chromeAlpha > 0.01f

    // Bumped whenever something finished successfully; drives the check-mark pulse over the camera.
    var successTick by remember { mutableIntStateOf(0) }
    // A timelapse "finishes" when it stops after capturing at least one frame this run. The short wait
    // means an interval change (which stops and restarts it) doesn't count as finishing.
    var timelapseStartCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(state.timelapseActive) {
        if (state.timelapseActive) {
            timelapseStartCount = state.timelapseCount
        } else if (state.timelapseCount > timelapseStartCount) {
            delay(200)
            timelapseStartCount = state.timelapseCount
            successTick++
        }
    }
    val noticeRes = state.noticeRes
    LaunchedEffect(noticeRes) {
        if (noticeRes != null) {
            if (noticeRes == R.string.saved_image ||
                noticeRes == R.string.before_after_saved ||
                noticeRes == R.string.recording_saved ||
                noticeRes == R.string.timelapse_video_saved
            ) {
                successTick++
            }
            // A saved video's snackbar offers Share, so a timelapse goes straight to chat or social.
            val savedVideo = state.savedVideo.takeIf {
                noticeRes == R.string.recording_saved ||
                    noticeRes == R.string.timelapse_video_saved ||
                    noticeRes == R.string.timelapse_video_unchanged
            }
            val result = snackbar.showSnackbar(
                message = resources.getString(noticeRes),
                actionLabel = when {
                    savedVideo != null -> resources.getString(R.string.share)
                    noticeRes == R.string.view_reset -> resources.getString(R.string.undo)
                    else -> null
                },
                duration = if (savedVideo != null || noticeRes == R.string.view_reset) {
                    SnackbarDuration.Long
                } else {
                    SnackbarDuration.Short
                },
            )
            if (result == SnackbarResult.ActionPerformed && noticeRes == R.string.view_reset) viewModel.undoReset()
            if (result == SnackbarResult.ActionPerformed && savedVideo != null) {
                if (!shareVideo(context, savedVideo)) {
                    snackbar.showSnackbar(resources.getString(R.string.share_failed))
                }
            }
            viewModel.clearNotice()
        }
    }

    fun isGranted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    // Re-checks the real permission state so partially-granted results still record.
    val requestRecordPermissions = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        val storageOk = Build.VERSION.SDK_INT > Build.VERSION_CODES.P ||
            isGranted(Manifest.permission.WRITE_EXTERNAL_STORAGE)
        if (storageOk) viewModel.startRecording(isGranted(Manifest.permission.RECORD_AUDIO))
        else viewModel.notifyRecordingFailed()
    }

    fun onRecordToggle() {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        if (cameraState.recording) {
            viewModel.stopRecording()
            return
        }
        if (state.recordingSpeed.isSpedUp) {
            // Timelapses are silent, so there is no microphone prompt; only old Androids
            // still need storage permission for the gallery.
            val storageOk = Build.VERSION.SDK_INT > Build.VERSION_CODES.P ||
                isGranted(Manifest.permission.WRITE_EXTERNAL_STORAGE)
            if (storageOk) {
                viewModel.startRecording(withAudio = false)
            } else {
                requestRecordPermissions.launch(arrayOf(Manifest.permission.WRITE_EXTERNAL_STORAGE))
            }
        } else if (isGranted(Manifest.permission.RECORD_AUDIO)) {
            viewModel.startRecording(withAudio = true)
        } else {
            showAudioDialog = true
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val screenMaxWidth = maxWidth
        val landscape = screenMaxWidth > maxHeight
        Box(modifier = Modifier.fillMaxSize().background(PicassoBlack)) {
            // Camera card takes all the room; a slim dock sits beneath it (landscape: beside it)
            // and the full settings open on demand in a bottom sheet.
            val cameraShape = RoundedCornerShape(24.dp)
            val cameraCard: @Composable (Modifier) -> Unit = { cardModifier ->
                Box(
                    modifier = cardModifier
                        .clip(cameraShape)
                        .pointerInput(state.locked) {
                            if (state.locked) detectTapGestures { wakeTick++ }
                        },
                ) {
                    val coreCamera = state.overlayMode == OverlayMode.AR && state.arEngine == ArEngine.CORE
                    if (coreCamera) {
                        ArCameraPreview(
                            previewSize = state.arPreviewSize,
                            onSurfaceReady = { texture, w, h ->
                                activity?.let { viewModel.startCoreAnchor(it, texture, w, h) }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        AndroidView(
                            factory = { ctx ->
                                PreviewView(ctx).apply {
                                    scaleType = PreviewView.ScaleType.FILL_CENTER
                                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                                }
                            },
                            update = { previewView ->
                                viewModel.cameraManager.preview.setSurfaceProvider(previewView.surfaceProvider)
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                    LaunchedEffect(lifecycleOwner, coreCamera) {
                        // ARCore owns the camera in core mode; every other state uses CameraX.
                        if (!coreCamera) viewModel.rebindCamera(lifecycleOwner)
                    }
                    DisposableEffect(lifecycleOwner) {
                        // Catches the return from the ARCore install flow: upgrades sensor AR silently.
                        val observer = LifecycleEventObserver { _, event ->
                            if (event == Lifecycle.Event.ON_RESUME) {
                                activity?.let { viewModel.retryArCore(it) }
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
                    }

                    val overlayVisible = !state.strobeOn || state.strobePhase
                    state.project?.let { project ->
                        if (!overlayVisible) return@let
                        val training = state.trainingLevel
                        // Training wheels past the outline draw no reference at all.
                        if (training != null && !training.showsImage) return@let
                        val stepBitmap = if (training != null) {
                            training.stepLayerIndex?.let { state.steps.getOrNull(it)?.bitmap }
                                // Wait for the layer instead of flashing the full image.
                                ?: if (training.stepLayerIndex != null) return@let else null
                        } else {
                            state.stepIndex?.let { index -> state.steps.getOrNull(index)?.bitmap }
                        }
                        val stepActive = state.stepIndex != null || training != null
                        val filtered = state.filteredBitmap?.takeIf { !stepActive && state.filter.needsBitmap() }
                        val stepOrFiltered = stepBitmap ?: filtered
                        // Crossfade only on content/filter/step switches, never on gestures
                        // or slider drags: each slot renders its own key, transform stays live.
                        val overlayContent = stepOrFiltered?.let { OverlayContent.Pixels(it) }
                            ?: OverlayContent.FileImage(File(state.activeImagePath ?: project.imagePath))
                        val effectiveFilter = if (stepActive) TraceFilter.ORIGINAL else state.filter
                        // Steps and training wheels are about the image being edited; while they are on,
                        // the rest of the stack stays out of the way.
                        val showOthers = training == null && state.stepIndex == null
                        state.overlayStack().forEach { entry ->
                            key(entry.key) {
                                if (entry.isActive) {
                                    Crossfade(
                                        targetState = Triple(overlayContent, effectiveFilter, state.showsOutline),
                                        label = "overlay",
                                    ) { (content, filter, outline) ->
                                        val lines = if (outline) state.lineColor else LineColor.DARK
                                        OverlayImage(
                                            content = content,
                                            transform = viewModel.effectiveTransform(state),
                                            opacity = entry.opacity,
                                            locked = state.locked,
                                            animationKey = state.placementTick,
                                            // Light tuning applies on top of everything, including step layers.
                                            colorFilter = remember(filter, state.brightness, state.contrast, lines) {
                                                GpuFilters.colorFilterFor(filter, state.brightness, state.contrast, lines)
                                            },
                                            onGesture = viewModel::onOverlayGesture,
                                        )
                                    }
                                } else if (showOthers) {
                                    StackOverlay(
                                        entry = entry,
                                        processed = state.stackBitmaps[entry.key],
                                        transform = viewModel.effectiveTransform(state, entry.transform),
                                        brightness = state.brightness,
                                        contrast = state.contrast,
                                        lineColor = state.lineColor,
                                        animationKey = state.placementTick,
                                    )
                                }
                            }
                        }
                    }
                    val trainingGuides = state.trainingLevel == app.picasso.tracer.domain.model.HelpLevel.GUIDES
                    if (state.gridVisible || trainingGuides) {
                        ProportionGrid(
                            type = if (trainingGuides && !state.gridVisible) {
                                app.picasso.tracer.domain.model.GuideType.THIRDS
                            } else {
                                state.guideType
                            },
                            rows = state.gridRows,
                            columns = state.gridCols,
                        )
                    }

                    if (state.loading || state.filterLoading || state.stepsLoading) {
                        CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))
                    }
                    state.errorRes?.let { Text(stringResource(it), modifier = Modifier.align(Alignment.Center)) }
                    cameraState.error?.let {
                        Text(
                            stringResource(R.string.camera_error, it),
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.align(Alignment.Center),
                        )
                    }

                    AnimatedVisibility(
                        visible = state.showTutorial,
                        enter = slideInVertically(tween(320)) { it / 2 } + fadeIn(tween(260)),
                        exit = slideOutVertically(tween(240)) { it / 2 } + fadeOut(tween(180)),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 12.dp),
                    ) {
                        TutorialCard(
                            step = state.tutorialStep,
                            onNext = viewModel::nextTutorialStep,
                            onSkip = viewModel::skipTutorial,
                        )
                    }

                    if (chromeShown) FilledIconButton(
                        onClick = onBack,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = PicassoBlack.copy(alpha = 0.65f),
                            contentColor = PicassoPaper,
                        ),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(8.dp)
                            .graphicsLayer { alpha = chromeAlpha },
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.back))
                    }

                    // Figma top readout: TRACE + active layer name or filter, mono, top-end over the camera.
                    // Hidden while recording: the REC pill needs the room on narrow phones.
                    if (chromeShown && !cameraState.recording) Column(
                        horizontalAlignment = Alignment.End,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(12.dp)
                            .graphicsLayer { alpha = chromeAlpha }
                            .background(PicassoBlack.copy(alpha = 0.45f), CircleShape)
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Text(
                            stringResource(R.string.trace_readout),
                            style = MaterialTheme.typography.labelSmall,
                            color = PicassoPaperMuted,
                        )
                        Text(
                            state.activeLayer?.name ?: stringResource(state.filter.labelRes()),
                            style = MaterialTheme.typography.labelMedium,
                            color = PicassoPaper,
                        )
                    }

                    if (cameraState.recording) {
                        RecordingPill(
                            elapsedSec = recordingElapsedSec,
                            speed = state.recordingSpeed,
                            onStop = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.stopRecording()
                            },
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 8.dp),
                        )
                    }

                    // Everything that floats at the bottom shares one column, so nothing overlaps.
                    if (!state.showTutorial) Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                    ) {
                        if (state.recordingProcessing) ProcessingPill()
                        AnimatedVisibility(visible = state.suggestLessHelp && state.canGraduate) {
                            LessHelpCard(
                                onLessHelp = viewModel::lessHelp,
                                onDismiss = viewModel::dismissHelpSuggestion,
                            )
                        }
                        state.stepIndex?.let { index ->
                            StepsPill(
                                steps = state.steps,
                                stepIndex = index,
                                onPrevious = viewModel::previousStep,
                                onNext = viewModel::nextStep,
                                onClose = viewModel::toggleSteps,
                            )
                        }
                    }

                    SnackbarHost(
                        snackbar,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 56.dp),
                    )

                    SuccessPulse(trigger = successTick, modifier = Modifier.align(Alignment.Center))
                }
            }
            val controlsPanel: @Composable (Modifier) -> Unit = { panelModifier ->
                Box(contentAlignment = Alignment.Center, modifier = panelModifier) {
                TraceDock(
                    opacity = dockOpacity,
                    recording = cameraState.recording,
                    locked = state.locked,
                    torchOn = state.torchOn,
                    onOpacity = { value ->
                        val layer = state.activeLayer
                        if (layer != null) viewModel.setLayerOpacity(layer.id, value)
                        else viewModel.setOpacity(value)
                    },
                    onToggleLock = viewModel::toggleLock,
                    onRecord = ::onRecordToggle,
                    onToggleTorch = { viewModel.setTorch(!state.torchOn) },
                    onResetView = viewModel::resetView,
                    onOpenTools = {
                        toolsOpen = true
                        viewModel.onTutorialExpand()
                    },
                    // The dock keeps its space while hidden: resizing the camera would shift the overlay.
                    modifier = Modifier.fillMaxWidth().graphicsLayer { alpha = chromeAlpha },
                )
                if (focused) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .matchParentSize()
                            .pointerInput(Unit) { detectTapGestures { wakeTick++ } },
                    ) {
                        FocusUnlockButton(
                            onUnlock = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                viewModel.toggleLock()
                            },
                            modifier = Modifier.graphicsLayer { alpha = 1f - chromeAlpha },
                        )
                    }
                }
                }
            }
            if (landscape) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(8.dp),
                ) {
                    cameraCard(Modifier.weight(1f).fillMaxHeight())
                    controlsPanel(Modifier.width(if (screenMaxWidth >= 840.dp) 380.dp else 320.dp).align(Alignment.CenterVertically))
                }
            } else {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                ) {
                    cameraCard(Modifier.weight(1f).fillMaxWidth())
                    // The dock is a thumb-sized strip: on a tablet it stays that size, centred, instead of stretching.
                    controlsPanel(Modifier.align(Alignment.CenterHorizontally).widthIn(max = 560.dp).fillMaxWidth())
                }
            }

            if (toolsOpen) {
                ToolsSheet(
                    onDismiss = { toolsOpen = false },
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
                                    onAdd = {
                                        pickLayerImage.launch(
                                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                        )
                                    },
                                    onDelete = viewModel::deleteLayer,
                                    onOpacity = viewModel::setLayerOpacity,
                                    onRename = viewModel::renameLayer,
                                )
                                FlipBar(onFlipH = viewModel::flipHorizontal, onFlipV = viewModel::flipVertical)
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
                                        if (state.stepIndex == null) toolsOpen = false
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
                                    onToggle = { activity?.let { viewModel.toggleAnchorMode(it) } },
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
                                    recording = cameraState.recording,
                                    speed = state.recordingSpeed,
                                    processing = state.recordingProcessing,
                                    onSpeed = viewModel::setRecordingSpeed,
                                    onToggle = ::onRecordToggle,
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
                                        toolsOpen = false
                                        viewModel.captureBeforeAfter()
                                    },
                                )
                                WallModeBar(onClick = viewModel::toggleWallMode)
                                PicassoFilterChip(
                                    selected = false,
                                    onClick = {
                                        toolsOpen = false
                                        viewModel.saveImage()
                                    },
                                    label = stringResource(R.string.save_image),
                                )
                    },
                )
            }

            if (state.wallMode) {
                // Full-screen reference for projectors and big screens. The phone
                // screen is what gets mirrored — no chrome, just the image.
                BackHandler { viewModel.toggleWallMode() }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(PicassoBlack),
                ) {
                    state.project?.let { project ->
                        OverlayImage(
                            content = OverlayContent.FileImage(File(state.activeImagePath ?: project.imagePath)),
                            transform = viewModel.effectiveTransform(state),
                            opacity = 1f,
                            locked = false,
                            colorFilter = remember(state.filter, state.brightness, state.contrast) {
                                GpuFilters.colorFilterFor(state.filter, state.brightness, state.contrast)
                            },
                            onGesture = viewModel::onOverlayGesture,
                        )
                    }
                    if (state.gridVisible) {
                        ProportionGrid(
                            type = state.guideType,
                            rows = state.gridRows,
                            columns = state.gridCols,
                        )
                    }
                    Text(
                        stringResource(R.string.wall_hint),
                        style = MaterialTheme.typography.labelSmall,
                        color = PicassoPaper,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(20.dp),
                    )
                    FilledIconButton(
                        onClick = viewModel::toggleWallMode,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = PicassoBlack.copy(alpha = 0.65f),
                            contentColor = PicassoPaper,
                        ),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .statusBarsPadding()
                            .padding(8.dp),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.close))
                    }
                    PicassoFilterChip(
                        selected = state.gridVisible,
                        onClick = viewModel::toggleGrid,
                        label = stringResource(R.string.grid),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(12.dp),
                    )
                }
            }

            if (showAudioDialog) {
                AlertDialog(
                    onDismissRequest = { showAudioDialog = false },
                    text = { Text(stringResource(R.string.audio_permission_text)) },
                    confirmButton = {
                        TextButton(onClick = {
                            showAudioDialog = false
                            val wanted = buildList {
                                add(Manifest.permission.RECORD_AUDIO)
                                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P) {
                                    add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
                                }
                            }
                            requestRecordPermissions.launch(wanted.toTypedArray())
                        }) {
                            Text(stringResource(R.string.audio_permission_grant))
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = {
                            showAudioDialog = false
                            viewModel.startRecording(withAudio = false)
                        }) {
                            Text(stringResource(R.string.skip))
                        }
                    },
                )
            }
        }
    }
}

/**
 * ARCore viewfinder: a plain TextureView fed by the shared-camera session.
 * Center-crop fill matches the CameraX PreviewView behaviour.
 */
@Composable
private fun ArCameraPreview(
    previewSize: Pair<Int, Int>?,
    onSurfaceReady: (SurfaceTexture, Int, Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    androidx.compose.ui.viewinterop.AndroidView(
        factory = { ctx ->
            TextureView(ctx).apply {
                surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                    override fun onSurfaceTextureAvailable(
                        texture: SurfaceTexture,
                        width: Int,
                        height: Int,
                    ) {
                        onSurfaceReady(texture, width, height)
                    }

                    override fun onSurfaceTextureSizeChanged(
                        texture: SurfaceTexture,
                        width: Int,
                        height: Int,
                    ) = Unit

                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture) = true

                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                }
            }
        },
        update = { view ->
            val size = previewSize
            if (size != null && view.width > 0 && view.height > 0) {
                val (bufferW, bufferH) = size
                val scale = maxOf(
                    view.width / bufferW.toFloat(),
                    view.height / bufferH.toFloat(),
                )
                view.setTransform(
                    Matrix().apply {
                        setScale(scale, scale)
                        postTranslate(
                            (view.width - bufferW * scale) / 2f,
                            (view.height - bufferH * scale) / 2f,
                        )
                    },
                )
            }
        },
        modifier = modifier,
    )
}
