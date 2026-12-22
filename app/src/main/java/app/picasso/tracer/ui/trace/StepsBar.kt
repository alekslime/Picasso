package app.picasso.tracer.ui.trace

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FormatListNumbered
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.picasso.tracer.R

/** Turns step-by-step drawing on or off; moving between steps happens in [StepsPill] over the camera. */
@Composable
fun StepsBar(
    active: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    PicassoFilterChip(
        selected = active,
        onClick = onToggle,
        label = stringResource(R.string.steps),
        leadingIcon = { Icon(Icons.Default.FormatListNumbered, contentDescription = null) },
        modifier = modifier,
    )
}
