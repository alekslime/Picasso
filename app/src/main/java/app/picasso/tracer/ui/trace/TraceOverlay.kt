package app.picasso.tracer.ui.trace

import app.picasso.tracer.domain.model.LineColor
import androidx.activity.compose.BackHandler
import android.graphics.Matrix
import android.graphics.RectF
import android.view.Surface
import android.graphics.SurfaceTexture
import android.view.TextureView
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.background
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import app.picasso.tracer.R
import app.picasso.tracer.domain.model.TraceFilter
import app.picasso.tracer.filters.GpuFilters
import app.picasso.tracer.ui.theme.PicassoBlack
import app.picasso.tracer.ui.theme.PicassoBlack
import app.picasso.tracer.ui.theme.PicassoPaper
import java.io.File

/**
 * The reference images drawn over the camera: the active image (with its filter, step or training
 * layer, crossfading on content changes) and, when no step view is on, the rest of the stack.
 */
@Composable
internal fun TraceOverlayStack(state: TraceUiState, viewModel: TraceViewModel) {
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
                            transform = state.transform,
                            anchor = { viewModel.effectiveTransform(state, it) },
                            opacity = entry.opacity,
                            locked = state.locked,
                            animationKey = state.placementTick,
                            // Light tuning applies on top of everything, including step layers.
                            colorFilter = remember(filter, state.brightness, state.contrast, lines) {
                                GpuFilters.colorFilterFor(filter, state.brightness, state.contrast, lines)
                            },
                            onGesture = viewModel::onOverlayGesture,
                            editingCorners = state.editingCorners,
                            onCornerDrag = viewModel::moveCorner,
                        )
                    }
                } else if (showOthers) {
                    StackOverlay(
                        entry = entry,
                        processed = state.stackBitmaps[entry.key],
                        transform = entry.transform,
                        anchor = { viewModel.effectiveTransform(state, it) },
                        brightness = state.brightness,
                        contrast = state.contrast,
                        lineColor = state.lineColor,
                        animationKey = state.placementTick,
                    )
                }
            }
        }
    }
}

/** Full-screen reference for projectors and big screens: no chrome, just the image. */
@Composable
internal fun WallModeView(state: TraceUiState, viewModel: TraceViewModel) {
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
                transform = state.transform,
                anchor = { viewModel.effectiveTransform(state, it) },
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

/**
 * A TextureView stretches the camera buffer over itself, upright for the phone's natural
 * orientation. This undoes the stretch, crops to fill, and turns the picture with the display.
 */
private fun viewfinderTransform(view: TextureView, bufferW: Int, bufferH: Int): Matrix {
    val rotation = view.display?.rotation ?: Surface.ROTATION_0
    val sideways = rotation == Surface.ROTATION_90 || rotation == Surface.ROTATION_270
    val viewRect = RectF(0f, 0f, view.width.toFloat(), view.height.toFloat())
    // Camera buffers are landscape; upright they are bufferH wide and bufferW tall.
    val picture = RectF(0f, 0f, bufferH.toFloat(), bufferW.toFloat())
    picture.offset(viewRect.centerX() - picture.centerX(), viewRect.centerY() - picture.centerY())
    val scale = if (sideways) {
        maxOf(viewRect.width() / bufferW, viewRect.height() / bufferH)
    } else {
        maxOf(viewRect.width() / bufferH, viewRect.height() / bufferW)
    }
    val degrees = when (rotation) {
        Surface.ROTATION_90 -> -90f
        Surface.ROTATION_180 -> 180f
        Surface.ROTATION_270 -> 90f
        else -> 0f
    }
    return Matrix().apply {
        setRectToRect(viewRect, picture, Matrix.ScaleToFit.FILL)
        postScale(scale, scale, viewRect.centerX(), viewRect.centerY())
        postRotate(degrees, viewRect.centerX(), viewRect.centerY())
    }
}

/**
 * ARCore viewfinder: a plain TextureView fed by the shared-camera session.
 * Center-crop fill matches the CameraX PreviewView behaviour.
 */
@Composable
internal fun ArCameraPreview(
    previewSize: Pair<Int, Int>?,
    onSurfaceReady: (SurfaceTexture, Int, Int) -> Unit,
    onResized: (Int, Int) -> Unit,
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
                    ) = onResized(width, height)

                    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture) = true

                    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                }
            }
        },
        update = { view ->
            val size = previewSize
            if (size != null && view.width > 0 && view.height > 0) {
                view.setTransform(viewfinderTransform(view, size.first, size.second))
            }
        },
        modifier = modifier,
    )
}
