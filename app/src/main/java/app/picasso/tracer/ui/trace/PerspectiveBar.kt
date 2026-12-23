package app.picasso.tracer.ui.trace

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.picasso.tracer.R
import app.picasso.tracer.ui.theme.PicassoBlack
import app.picasso.tracer.ui.theme.PicassoOchre
import app.picasso.tracer.ui.theme.PicassoPaper
import app.picasso.tracer.ui.theme.PicassoPaperMuted

/** Tools sheet entry for perspective correction: opens the corner handles over the camera. */
@Composable
fun PerspectiveBar(onFix: () -> Unit, modifier: Modifier = Modifier) {
    PicassoFilterChip(
        selected = false,
        onClick = onFix,
        label = stringResource(R.string.perspective_fix),
        leadingIcon = { Icon(Icons.Default.Transform, contentDescription = null) },
        modifier = modifier,
    )
}

/** Floats over the camera while the corner handles are showing: a hint, Reset corners and Done. */
@Composable
fun CornersPill(
    canReset: Boolean,
    onReset: () -> Unit,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = PicassoBlack.copy(alpha = 0.75f),
        contentColor = PicassoPaper,
        modifier = modifier,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 10.dp, bottom = 2.dp),
        ) {
            Text(
                stringResource(R.string.perspective_hint),
                style = MaterialTheme.typography.bodySmall,
                color = PicassoPaperMuted,
                textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 260.dp),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onReset, enabled = canReset) {
                    Text(stringResource(R.string.perspective_reset))
                }
                TextButton(onClick = onDone) {
                    Text(stringResource(R.string.perspective_done), color = PicassoOchre)
                }
            }
        }
    }
}
