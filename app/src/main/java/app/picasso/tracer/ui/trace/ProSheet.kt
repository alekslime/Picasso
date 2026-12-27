package app.picasso.tracer.ui.trace

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.picasso.tracer.R
import app.picasso.tracer.ui.theme.PicassoBlack
import app.picasso.tracer.ui.theme.PicassoInk
import app.picasso.tracer.ui.theme.PicassoOchre
import app.picasso.tracer.ui.theme.PicassoPaper

/** What Pro adds, shown and priced, before Google's purchase dialog opens. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProSheet(price: String?, onBuy: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            Text(stringResource(R.string.pro), style = MaterialTheme.typography.titleLarge)
            AnchorDemo()
            Text(
                stringResource(R.string.pro_ar_explained),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Text(stringResource(R.string.pro_terms), style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
            Button(
                onClick = onBuy,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = PicassoOchre, contentColor = PicassoInk),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(
                    if (price != null) "${stringResource(R.string.pro_buy)} — $price"
                    else stringResource(R.string.pro_buy),
                )
            }
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.pro_not_now)) }
        }
    }
}

/** Two phones' views of the same moving paper: the drawing left behind, and the drawing anchored. */
@Composable
private fun AnchorDemo() {
    val sway by rememberInfiniteTransition(label = "anchorDemo").animateFloat(
        initialValue = -1f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1_800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "anchorSway",
    )
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
        listOf(false to R.string.anchor_classic, true to R.string.ar_anchor).forEach { (anchored, label) ->
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.weight(1f),
            ) {
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(132.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(PicassoBlack),
                ) {
                    moved(sway) {
                        val paper = Size(size.height * 0.6f, size.height * 0.78f)
                        drawRoundRect(
                            PicassoPaper,
                            topLeft = Offset(center.x - paper.width / 2, center.y - paper.height / 2),
                            size = paper,
                            cornerRadius = CornerRadius(4.dp.toPx()),
                        )
                    }
                    if (anchored) moved(sway) { flower() } else flower()
                }
                Text(stringResource(label), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

private inline fun DrawScope.moved(sway: Float, crossinline block: DrawScope.() -> Unit) {
    translate(left = sway * 14.dp.toPx(), top = sway * 5.dp.toPx()) {
        rotate(degrees = sway * 5f) { block() }
    }
}

private fun DrawScope.flower() {
    val r = size.height * 0.09f
    val line = Stroke(2.dp.toPx())
    val head = Offset(center.x, center.y - r)
    repeat(5) { i ->
        rotate(degrees = i * 72f, pivot = head) {
            drawCircle(PicassoOchre, radius = r, center = Offset(head.x, head.y - r), style = line)
        }
    }
    drawLine(
        PicassoOchre,
        Offset(head.x, head.y + r * 1.6f),
        Offset(head.x, head.y + r * 4.2f),
        strokeWidth = line.width,
    )
}
