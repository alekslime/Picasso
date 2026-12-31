package app.picasso.tracer.ui.trace

import android.graphics.Matrix
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isUnspecified
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.picasso.tracer.R
import app.picasso.tracer.domain.model.CornerWarp
import app.picasso.tracer.camera.ScreenWarp
import app.picasso.tracer.domain.model.OverlayTransform
import app.picasso.tracer.ui.theme.PicassoBlack
import app.picasso.tracer.ui.theme.PicassoOchre
import kotlin.math.roundToInt

/**
 * Where an image of [image] size is drawn inside [box] with ContentScale.Fit: centred, as large as
 * fits. Null until both sizes are known.
 */
internal fun fittedRect(box: Size, image: Size): Rect? {
    if (box.isUnspecified || image.isUnspecified) return null
    if (box.width <= 0f || box.height <= 0f || image.width <= 0f || image.height <= 0f) return null
    val scale = minOf(box.width / image.width, box.height / image.height)
    val w = image.width * scale
    val h = image.height * scale
    return Rect(Offset((box.width - w) / 2f, (box.height - h) / 2f), Size(w, h))
}

/** Where corner [index] of [warp] sits inside [rect], in the overlay's own (untransformed) pixels. */
internal fun cornerPoint(rect: Rect, warp: CornerWarp, index: Int): Offset {
    val (u, v) = warp.corner(index)
    return Offset(rect.left + u * rect.width, rect.top + v * rect.height)
}

/** The matrix that bends [rect] so its corners land on [warp]'s corners. */
internal fun warpMatrix(rect: Rect, warp: CornerWarp): Matrix {
    val src = floatArrayOf(
        rect.left, rect.top, rect.right, rect.top, rect.right, rect.bottom, rect.left, rect.bottom,
    )
    val dst = FloatArray(8)
    for (i in 0 until 4) {
        val p = cornerPoint(rect, warp, i)
        dst[i * 2] = p.x
        dst[i * 2 + 1] = p.y
    }
    return Matrix().apply { setPolyToPoly(src, 0, dst, 0, 4) }
}

private val CORNER_LABELS = intArrayOf(
    R.string.perspective_corner_top_left,
    R.string.perspective_corner_top_right,
    R.string.perspective_corner_bottom_right,
    R.string.perspective_corner_bottom_left,
)

/**
 * Four draggable handles on the corners of the warped image, joined by a thin outline. Drags are
 * turned back into the image's own coordinates, so they follow the finger whatever the overlay's
 * rotation, scale or flips. [onCornerDrag] gets the move as fractions of the image box.
 */
@Composable
internal fun CornerHandles(
    transform: OverlayTransform,
    rect: Rect,
    box: Size,
    warp: ScreenWarp,
    onCornerDrag: (index: Int, dx: Float, dy: Float) -> Unit,
) {
    val current by rememberUpdatedState(transform)
    val currentRect by rememberUpdatedState(rect)
    val onDrag by rememberUpdatedState(onCornerDrag)
    val screen = (0 until 4).map { i ->
        val p = cornerPoint(rect, transform.warp, i)
        val (x, y) = transform.localToScreen(p.x, p.y, box.width / 2f, box.height / 2f)
        warp.mapped(Offset(x, y))
    }
    val currentScreen by rememberUpdatedState(screen)
    val currentWarp by rememberUpdatedState(warp)
    val strokePx = with(LocalDensity.current) { 1.5.dp.toPx() }
    Canvas(Modifier.fillMaxSize()) {
        val outline = Path().apply {
            moveTo(screen[0].x, screen[0].y)
            for (i in 1 until 4) lineTo(screen[i].x, screen[i].y)
            close()
        }
        drawPath(outline, PicassoOchre, style = Stroke(width = strokePx))
    }
    val touchPx = with(LocalDensity.current) { HANDLE_TOUCH.toPx() }
    screen.forEachIndexed { i, point ->
        val label = stringResource(CORNER_LABELS[i])
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .offset { IntOffset((point.x - touchPx / 2).roundToInt(), (point.y - touchPx / 2).roundToInt()) }
                .size(HANDLE_TOUCH)
                .semantics { contentDescription = label }
                .pointerInput(i) {
                    detectDragGestures { change, drag ->
                        change.consume()
                        val r = currentRect
                        if (r.width <= 0f || r.height <= 0f) return@detectDragGestures
                        val (lx, ly) = run {
                            val back = currentWarp.inverse()
                            val at = currentScreen[i]
                            val moved = back.mapped(at + drag) - back.mapped(at)
                            current.screenDeltaToLocal(moved.x, moved.y)
                        }
                        onDrag(i, lx / r.width, ly / r.height)
                    }
                },
        ) {
            Box(
                Modifier
                    .size(HANDLE_DOT)
                    .background(PicassoBlack.copy(alpha = 0.55f), CircleShape)
                    .border(2.dp, PicassoOchre, CircleShape),
            )
        }
    }
}

private val HANDLE_TOUCH = 48.dp
private val HANDLE_DOT = 22.dp
