package app.picasso.tracer.ui.trace

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import app.picasso.tracer.domain.model.CornerWarp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import app.picasso.tracer.R
import app.picasso.tracer.camera.ScreenWarp
import app.picasso.tracer.domain.model.OverlayTransform
import app.picasso.tracer.domain.model.normalizeDegrees
import app.picasso.tracer.ui.theme.PicassoPaper
import coil3.compose.AsyncImage
import java.io.File

/** What the overlay shows: the raw file, or a processed bitmap (filters/steps). */
sealed interface OverlayContent {
    data class FileImage(val file: File) : OverlayContent
    data class Pixels(val bitmap: Bitmap) : OverlayContent
}

/** Remembers the previous transform so a jump (reset, flip) can be animated from where it was. */
private class PlacementTracker(var last: OverlayTransform, var key: Int, var from: OverlayTransform) {
    var interrupted = false
}

/** The length overlay offsets are fractions of: the shorter side of the view. */
/** [point] through this mapping; unchanged when there is none. */
internal fun ScreenWarp?.mapped(point: Offset): Offset =
    if (this == null) point else map(point.x, point.y).let { (x, y) -> Offset(x, y) }

private fun unitOf(size: Size): Float = minOf(size.width, size.height).coerceAtLeast(1f)

/**
 * Reference overlay: drag to move, pinch to scale, two-finger twist to rotate.
 * The transform math lives in [OverlayTransform.applyGesture]; this only forwards frames.
 * A small corner cue marks the unlocked overlay.
 *
 * [animationKey] changes when the transform jumps (reset, flip); the overlay then springs from its
 * previous placement instead of snapping. Gestures and the AR anchor are never animated.
 *
 * The transform's corner warp bends the image to correct perspective. With [editingCorners], the
 * overlay shows a handle on each corner instead of taking move/zoom/rotate gestures, and reports
 * corner drags to [onCornerDrag] as fractions of the image box.
 *
 * [transform] and everything passed to [onGesture] are in view units (see [OverlayTransform]); the
 * gesture's pivot is measured from the view's centre. [anchorWarp] is what the AR anchor adds: it
 * bends the whole picture to the paper as the camera sees it now. It is only read while drawing or
 * touching, so it can change every frame.
 */
@Composable
fun OverlayImage(
    content: OverlayContent,
    transform: OverlayTransform,
    opacity: Float,
    locked: Boolean,
    colorFilter: ColorFilter?,
    animationKey: Int = 0,
    onGesture: (pivot: Offset, pan: Offset, zoom: Float, rotation: Float) -> Unit,
    anchorWarp: () -> ScreenWarp = { ScreenWarp.IDENTITY },
    modifier: Modifier = Modifier,
    editingCorners: Boolean = false,
    onCornerDrag: (index: Int, dx: Float, dy: Float) -> Unit = { _, _, _ -> },
) {
    // The image's own size, to find where ContentScale.Fit draws it: known at once for a bitmap,
    // once loaded for a file.
    val imageSize = remember(content) {
        mutableStateOf(
            if (content is OverlayContent.Pixels) Size(content.bitmap.width.toFloat(), content.bitmap.height.toFloat())
            else Size.Unspecified,
        )
    }
    var boxSize by remember { mutableStateOf(Size.Unspecified) }
    val tracker = remember { PlacementTracker(transform, animationKey, transform) }
    val progress = remember { mutableFloatStateOf(1f) }
    if (tracker.key != animationKey) {
        tracker.key = animationKey
        tracker.from = tracker.last
        tracker.interrupted = false
        progress.floatValue = 0f
    }
    tracker.last = transform
    LaunchedEffect(animationKey) {
        if (progress.floatValue < 1f) {
            animate(
                initialValue = 0f,
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessLow),
            ) { value, _ -> if (!tracker.interrupted) progress.floatValue = value }
            if (!tracker.interrupted) progress.floatValue = 1f
        }
    }
    // The gesture detector outlives recompositions, so it reads the latest values through these.
    val currentWarp by rememberUpdatedState(anchorWarp)
    val gestureModifier = if (locked || editingCorners) {
        Modifier
    } else {
        Modifier.pointerInput(Unit) {
            detectTransformGestures { touch, touchPan, zoom, rotation ->
                // Where the fingers are on the paper as the user placed the picture on it.
                val back = currentWarp().takeIf { !it.isIdentity }?.inverse()
                val centroid = back.mapped(touch)
                val pan = centroid - back.mapped(touch - touchPan)
                // A touch takes over immediately; never fight the finger with a running spring.
                tracker.interrupted = true
                progress.floatValue = 1f
                val unit = unitOf(size.toSize())
                val pivot = Offset(centroid.x - size.width / 2f, centroid.y - size.height / 2f)
                onGesture(pivot / unit, pan / unit, zoom, rotation)
            }
        }
    }
    Box(modifier = modifier.fillMaxSize().onSizeChanged { boxSize = it.toSize() }) {
        val drawModifier = modifier
            .fillMaxSize()
            .then(gestureModifier)
            .drawWithContent {
                val warp = anchorWarp()
                if (warp.isIdentity) {
                    drawContent()
                } else {
                    drawContext.canvas.save()
                    drawContext.canvas.nativeCanvas.concat(Matrix().apply { setValues(warp.toFloats()) })
                    drawContent()
                    drawContext.canvas.restore()
                }
            }
            .graphicsLayer {
                val p = progress.floatValue
                val unit = unitOf(size)
                val to = transform.inPixels(unit)
                if (p >= 1f) {
                    translationX = to.offsetX
                    translationY = to.offsetY
                    scaleX = to.effectiveScaleX()
                    scaleY = to.effectiveScaleY()
                    rotationZ = to.rotationDeg
                } else {
                    // Lerping the effective (signed) scale makes a flip squash through zero and open the other way.
                    val f = tracker.from.inPixels(unit)
                    translationX = lerp(f.offsetX, to.offsetX, p)
                    translationY = lerp(f.offsetY, to.offsetY, p)
                    scaleX = lerp(f.effectiveScaleX(), to.effectiveScaleX(), p)
                    scaleY = lerp(f.effectiveScaleY(), to.effectiveScaleY(), p)
                    rotationZ = f.rotationDeg + normalizeDegrees(to.rotationDeg - f.rotationDeg) * p
                }
                alpha = opacity.coerceIn(0f, 1f)
            }
            .drawWithContent {
                val p = progress.floatValue
                val warp = if (p >= 1f) transform.warp else CornerWarp.lerp(tracker.from.warp, transform.warp, p)
                val rect = if (warp.isNone) null else fittedRect(size, imageSize.value)
                if (rect == null) {
                    drawContent()
                } else {
                    drawContext.canvas.save()
                    drawContext.canvas.nativeCanvas.concat(warpMatrix(rect, warp))
                    drawContent()
                    drawContext.canvas.restore()
                }
            }
        when (content) {
            is OverlayContent.FileImage -> AsyncImage(
                model = content.file,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = colorFilter,
                onSuccess = { imageSize.value = it.painter.intrinsicSize },
                modifier = drawModifier,
            )
            is OverlayContent.Pixels -> Image(
                bitmap = content.bitmap.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Fit,
                colorFilter = colorFilter,
                modifier = drawModifier,
            )
        }
        if (editingCorners) {
            fittedRect(boxSize, imageSize.value)?.let { rect ->
                CornerHandles(transform = transform.inPixels(unitOf(boxSize)), rect = rect, box = boxSize, warp = anchorWarp(), onCornerDrag = onCornerDrag)
            }
        } else if (!locked) {
            Icon(
                Icons.Default.OpenInFull,
                contentDescription = stringResource(R.string.overlay_unlocked_hint),
                tint = PicassoPaper.copy(alpha = 0.8f),
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .size(24.dp),
            )
        }
    }
}
