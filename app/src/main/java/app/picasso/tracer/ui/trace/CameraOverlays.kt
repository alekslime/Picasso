package app.picasso.tracer.ui.trace

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.picasso.tracer.R
import app.picasso.tracer.filters.StepLayer
import app.picasso.tracer.ui.theme.PicassoBlack
import app.picasso.tracer.ui.theme.PicassoPaper
import app.picasso.tracer.ui.theme.PicassoPaperMuted

/** Step-by-step controls over the camera, so the drawing stays visible while moving between steps. */
@Composable
fun StepsPill(
    steps: List<StepLayer>,
    stepIndex: Int,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val step = steps.getOrNull(stepIndex) ?: return
    Surface(
        shape = CircleShape,
        color = PicassoBlack.copy(alpha = 0.75f),
        contentColor = PicassoPaper,
        modifier = modifier,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious, enabled = stepIndex > 0) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                    contentDescription = stringResource(R.string.step_previous),
                )
            }
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.widthIn(min = 104.dp, max = 160.dp),
            ) {
                Text(
                    stringResource(R.string.step_of, stepIndex + 1, steps.size),
                    style = MaterialTheme.typography.labelMedium,
                )
                Text(
                    stringResource(step.nameRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = PicassoPaperMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = onNext, enabled = stepIndex < steps.lastIndex) {
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = stringResource(R.string.step_next),
                )
            }
            IconButton(onClick = onClose) {
                Icon(
                    Icons.Default.Close,
                    contentDescription = stringResource(R.string.steps_close),
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

/** After a drawing is saved with training wheels on: offers to take one level of help away. */
@Composable
fun LessHelpCard(
    onLessHelp: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.widthIn(max = 420.dp),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(16.dp),
        ) {
            Text(stringResource(R.string.training_suggest), style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PicassoFilterChip(
                    selected = true,
                    onClick = onLessHelp,
                    label = stringResource(R.string.training_less_help),
                )
                PicassoFilterChip(
                    selected = false,
                    onClick = onDismiss,
                    label = stringResource(R.string.training_not_yet),
                )
            }
        }
    }
}

/** The one control left on screen in focus mode. */
@Composable
fun FocusUnlockButton(onUnlock: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onUnlock,
        shape = CircleShape,
        color = PicassoBlack.copy(alpha = 0.6f),
        contentColor = PicassoPaperMuted,
        border = BorderStroke(1.dp, PicassoPaperMuted.copy(alpha = 0.4f)),
        modifier = modifier.size(48.dp),
    ) {
        Icon(
            Icons.Default.Lock,
            contentDescription = stringResource(R.string.unlock_overlay),
            modifier = Modifier.padding(14.dp),
        )
    }
}
