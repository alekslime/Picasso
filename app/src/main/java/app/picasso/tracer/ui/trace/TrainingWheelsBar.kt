package app.picasso.tracer.ui.trace

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.picasso.tracer.R
import app.picasso.tracer.domain.model.HelpLevel
import app.picasso.tracer.domain.model.LineColor
import app.picasso.tracer.ui.common.picassoAccentText
import kotlin.math.roundToInt

/**
 * Training wheels: one slider that fades the reference from the full image down to nothing.
 * [level] null means off.
 */
@Composable
fun TrainingWheelsBar(
    level: HelpLevel?,
    lineColor: LineColor,
    onSelect: (HelpLevel?) -> Unit,
    onLineColor: (LineColor) -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(R.string.training_wheels)
    Column(modifier = modifier) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .toggleable(value = level != null, role = Role.Switch) { on ->
                    onSelect(if (on) HelpLevel.FULL else null)
                },
        ) {
            PicassoSectionLabel(title.uppercase(), Modifier.weight(1f))
            Switch(checked = level != null, onCheckedChange = null)
        }
        AnimatedVisibility(visible = level != null) {
            val shown = level ?: HelpLevel.FULL
            Column {
                val levelName = stringResource(labelFor(shown))
                BoxWithConstraints(Modifier.fillMaxWidth()) {
                    // Each stop sits over the middle of its label; the track itself insets half a thumb.
                    val inset = (maxWidth / HelpLevel.entries.size / 2 - THUMB_INSET).coerceAtLeast(0.dp)
                    PicassoSlider(
                        value = shown.ordinal.toFloat(),
                        onValueChange = { value ->
                            val next = HelpLevel.entries[value.roundToInt()]
                            if (next != level) onSelect(next)
                        },
                        valueRange = 0f..HelpLevel.entries.lastIndex.toFloat(),
                        steps = HelpLevel.entries.size - 2,
                        modifier = Modifier
                            .padding(horizontal = inset)
                            .semantics {
                                contentDescription = title
                                stateDescription = levelName
                            },
                    )
                }
                Row(Modifier.fillMaxWidth()) {
                    HelpLevel.entries.forEach { entry ->
                        Text(
                            stringResource(labelFor(entry)),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (entry == shown) picassoAccentText() else MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onSelect(entry) }
                                .padding(vertical = 8.dp),
                        )
                    }
                }
                AnimatedContent(
                    targetState = shown,
                    transitionSpec = { fadeIn(tween(200, delayMillis = 60)) togetherWith fadeOut(tween(100)) },
                    label = "trainingHint",
                ) { current ->
                    Text(
                        stringResource(hintFor(current)),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
                AnimatedVisibility(visible = shown == HelpLevel.OUTLINE) {
                    LineColorRow(lineColor, onLineColor, Modifier.padding(top = 8.dp))
                }
            }
        }
    }
}

private val THUMB_INSET = 2.dp

private fun labelFor(level: HelpLevel): Int = when (level) {
    HelpLevel.FULL -> R.string.training_full
    HelpLevel.VALUES -> R.string.training_values
    HelpLevel.OUTLINE -> R.string.training_outline
    HelpLevel.GUIDES -> R.string.training_guides
    HelpLevel.NONE -> R.string.training_none
}

private fun hintFor(level: HelpLevel): Int = when (level) {
    HelpLevel.FULL -> R.string.training_hint_full
    HelpLevel.VALUES -> R.string.training_hint_values
    HelpLevel.OUTLINE -> R.string.training_hint_outline
    HelpLevel.GUIDES -> R.string.training_hint_guides
    HelpLevel.NONE -> R.string.training_hint_none
}
