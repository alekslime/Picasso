package app.picasso.tracer.ui.trace

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.picasso.tracer.R
import app.picasso.tracer.camera.RecordingSpeed
import app.picasso.tracer.ui.theme.PicassoInk
import app.picasso.tracer.ui.theme.PicassoOchre

/** Whole seconds shown for a video of [ms]; a saved video is never "0 sec". */
internal fun shownSeconds(ms: Long): Long = ((ms + 500) / 1_000).coerceAtLeast(1)

/** A video length in words: "23 sec", "2 min", "1 min 53 sec". */
internal fun videoLength(resources: android.content.res.Resources, ms: Long): String {
    val total = shownSeconds(ms)
    val minutes = total / 60
    val seconds = total % 60
    return when {
        minutes == 0L -> resources.getString(R.string.length_sec, seconds)
        seconds == 0L -> resources.getString(R.string.length_min, minutes)
        else -> resources.getString(R.string.length_min_sec, minutes, seconds)
    }
}

/**
 * Shown when a timelapse recording stops: how long the drawing took, and how long the video gets at
 * each speed. Swiping the sheet away saves at the selected speed, so a recording is never lost by
 * accident; only Discard, tapped twice, throws it away.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TimelapseSheet(
    recordedMs: Long,
    speed: RecordingSpeed,
    onSpeed: (RecordingSpeed) -> Unit,
    onSave: () -> Unit,
    onDiscard: () -> Unit,
) {
    val resources = LocalResources.current
    var confirmDiscard by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onSave,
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
            Text(stringResource(R.string.timelapse_ready), style = MaterialTheme.typography.titleMedium)
            Text(
                videoLength(resources, speed.outputDurationMs(recordedMs)),
                style = MaterialTheme.typography.displaySmall,
            )
            Text(
                stringResource(R.string.timelapse_drew_for, videoLength(resources, recordedMs)),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                RecordingSpeed.TIMELAPSE.forEach { option ->
                    PicassoFilterChip(
                        selected = option == speed,
                        onClick = { onSpeed(option) },
                        label = "${option.label} · ${videoLength(resources, option.outputDurationMs(recordedMs))}",
                    )
                }
            }
            Button(
                onClick = onSave,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = PicassoOchre, contentColor = PicassoInk),
                modifier = Modifier.fillMaxWidth().height(52.dp),
            ) {
                Text(stringResource(R.string.timelapse_save))
            }
            TextButton(onClick = { if (confirmDiscard) onDiscard() else confirmDiscard = true }) {
                Text(
                    stringResource(if (confirmDiscard) R.string.timelapse_discard_confirm else R.string.timelapse_discard),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}
