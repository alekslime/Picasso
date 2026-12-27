package app.picasso.tracer.ui.trace

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.CenterFocusWeak
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.picasso.tracer.R
import app.picasso.tracer.ui.theme.PicassoBlack
import app.picasso.tracer.ui.theme.PicassoInk
import app.picasso.tracer.ui.theme.PicassoOchre
import app.picasso.tracer.ui.theme.PicassoPaper
import java.util.Locale

/** Zoom as people read it on a camera: 1x, 1.5x. */
internal fun zoomLabel(ratio: Float): String =
    String.format(Locale.US, "%.1f", ratio).removeSuffix(".0") + "x"

/**
 * Small buttons down the side of the camera for what is needed while drawing: zoom, focus lock, fix
 * perspective and compare flash. [zoom] is null when the camera can't zoom or be held (AR).
 */
@Composable
fun CameraRail(
    zoom: Float?,
    zoomOpen: Boolean,
    focusLocked: Boolean?,
    comparing: Boolean,
    onZoom: () -> Unit,
    onFocusLock: () -> Unit,
    onPerspective: () -> Unit,
    onCompare: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = modifier) {
        if (zoom != null) {
            RailButton(stringResource(R.string.camera_zoom), zoomOpen, onZoom) {
                Text(zoomLabel(zoom), style = MaterialTheme.typography.labelMedium)
            }
        }
        if (focusLocked != null) {
            RailButton(
                stringResource(if (focusLocked) R.string.focus_unlock else R.string.focus_lock),
                focusLocked,
                onFocusLock,
            ) {
                RailIcon(if (focusLocked) Icons.Default.CenterFocusStrong else Icons.Default.CenterFocusWeak)
            }
        }
        RailButton(stringResource(R.string.perspective_fix), false, onPerspective) {
            RailIcon(Icons.Default.Transform)
        }
        RailButton(stringResource(R.string.strobe), comparing, onCompare) {
            RailIcon(Icons.Default.Compare)
        }
    }
}

@Composable
private fun RailIcon(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    // The button around it carries the description.
    Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
}

/** 48dp to touch, 40dp to look at. */
@Composable
private fun RailButton(description: String, active: Boolean, onClick: () -> Unit, content: @Composable () -> Unit) {
    val container by animateColorAsState(
        if (active) PicassoOchre else PicassoBlack.copy(alpha = 0.55f), tween(160), label = "railBg",
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = description
                selected = active
            },
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(40.dp).background(container, CircleShape)) {
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.material3.LocalContentColor provides if (active) PicassoInk else PicassoPaper,
                content = content,
            )
        }
    }
}

/** Camera zoom slider, shown over the camera while the rail's zoom button is on. */
@Composable
fun ZoomPill(zoom: Float, min: Float, max: Float, onZoom: (Float) -> Unit, modifier: Modifier = Modifier) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.widthIn(max = 420.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 16.dp, end = 4.dp)) {
            PicassoSlider(
                value = zoom.coerceIn(min, max),
                onValueChange = onZoom,
                valueRange = min..max,
                bubbleLabel = ::zoomLabel,
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { onZoom(1f) }, enabled = zoom != 1f) { Text(stringResource(R.string.reset)) }
        }
    }
}
