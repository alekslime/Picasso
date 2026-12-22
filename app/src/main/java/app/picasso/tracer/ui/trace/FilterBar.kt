package app.picasso.tracer.ui.trace

import app.picasso.tracer.ui.theme.PicassoPaper
import app.picasso.tracer.ui.theme.PicassoOchre
import app.picasso.tracer.ui.theme.PicassoBlack
import app.picasso.tracer.ui.common.labelRes
import app.picasso.tracer.filters.GpuFilters
import app.picasso.tracer.domain.model.LineColor
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.remember
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.picasso.tracer.R
import app.picasso.tracer.domain.model.TraceFilter
import app.picasso.tracer.ui.common.picassoAccentText

/** Filter picker: each option previews the image being traced. Outline also offers a line color. */
@Composable
fun FilterBar(
    selected: TraceFilter,
    thumbs: FilterThumbs?,
    lineColor: LineColor,
    onSelect: (TraceFilter) -> Unit,
    onLineColor: (LineColor) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        PicassoSectionLabel(stringResource(R.string.filters).uppercase())
        Row(
            modifier = Modifier
                .padding(top = 8.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TraceFilter.entries.forEach { filter ->
                FilterTile(
                    filter = filter,
                    thumbs = thumbs,
                    lineColor = lineColor,
                    selected = selected == filter,
                    onClick = { onSelect(filter) },
                )
            }
        }
        AnimatedVisibility(visible = selected == TraceFilter.EDGES) {
            LineColorRow(lineColor, onLineColor, Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun FilterTile(
    filter: TraceFilter,
    thumbs: FilterThumbs?,
    lineColor: LineColor,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    val outline = filter == TraceFilter.EDGES
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .width(84.dp)
            .clip(shape)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(bottom = 4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(84.dp)
                .clip(shape)
                .background(
                    when {
                        thumbs == null -> MaterialTheme.colorScheme.surfaceContainerHigh
                        outline && lineColor != LineColor.DARK -> PicassoBlack
                        else -> PicassoPaper
                    },
                )
                .border(
                    width = if (selected) 3.dp else 1.dp,
                    color = if (selected) PicassoOchre else MaterialTheme.colorScheme.outlineVariant,
                    shape = shape,
                ),
        ) {
            if (thumbs != null) {
                val bitmap = when (filter) {
                    TraceFilter.EDGES -> thumbs.edges
                    TraceFilter.POSTERIZE -> thumbs.posterized
                    else -> thumbs.source
                }
                Image(
                    bitmap = remember(bitmap) { bitmap.asImageBitmap() },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    colorFilter = remember(filter, lineColor) {
                        GpuFilters.colorFilterFor(filter, lineColor = if (outline) lineColor else LineColor.DARK)
                    },
                    modifier = Modifier.fillMaxSize().padding(if (selected) 3.dp else 1.dp).clip(RoundedCornerShape(11.dp)),
                )
            }
        }
        Text(
            stringResource(filter.labelRes()),
            style = MaterialTheme.typography.bodySmall,
            color = if (selected) picassoAccentText() else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Color swatches for outline drawings: light lines show up on dark surfaces. */
@Composable
fun LineColorRow(
    selected: LineColor,
    onSelect: (LineColor) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.line_color),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f),
        )
        LineColor.entries.forEach { color ->
            val name = stringResource(color.labelRes())
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .selectable(selected = color == selected, role = Role.RadioButton) { onSelect(color) }
                    .semantics { contentDescription = name },
            ) {
                if (color == selected) {
                    Box(Modifier.size(36.dp).border(2.dp, PicassoOchre, CircleShape))
                }
                Box(
                    Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color(color.argb))
                        .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                )
            }
        }
    }
}

private fun LineColor.labelRes(): Int = when (this) {
    LineColor.DARK -> R.string.line_color_dark
    LineColor.WHITE -> R.string.line_color_white
    LineColor.ORANGE -> R.string.line_color_orange
    LineColor.BLUE -> R.string.line_color_blue
}

@Composable
fun GridBar(
    visible: Boolean,
    type: app.picasso.tracer.domain.model.GuideType,
    rows: Int,
    columns: Int,
    onToggle: () -> Unit,
    onType: (app.picasso.tracer.domain.model.GuideType) -> Unit,
    onRows: (Int) -> Unit,
    onColumns: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier = modifier) {
        PicassoSectionLabel(stringResource(R.string.guides).uppercase())
        Row(
            modifier = Modifier
                .padding(top = 8.dp)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            PicassoFilterChip(
                selected = !visible,
                onClick = { if (visible) onToggle() },
                label = stringResource(R.string.guide_off),
            )
            GuideChip(app.picasso.tracer.domain.model.GuideType.GRID, R.string.guide_grid, visible, type, onType)
            GuideChip(app.picasso.tracer.domain.model.GuideType.THIRDS, R.string.guide_thirds, visible, type, onType)
            GuideChip(app.picasso.tracer.domain.model.GuideType.GOLDEN, R.string.guide_golden, visible, type, onType)
            GuideChip(app.picasso.tracer.domain.model.GuideType.DIAGONAL, R.string.guide_diagonal, visible, type, onType)
        }
        if (visible && type == app.picasso.tracer.domain.model.GuideType.GRID) {
            Column(modifier = Modifier.padding(top = 4.dp)) {
                Stepper(
                    label = stringResource(R.string.grid_rows),
                    value = rows,
                    onValue = onRows,
                )
                Stepper(
                    label = stringResource(R.string.grid_columns),
                    value = columns,
                    onValue = onColumns,
                )
            }
        }
    }
}

@Composable
private fun GuideChip(
    guide: app.picasso.tracer.domain.model.GuideType,
    labelRes: Int,
    visible: Boolean,
    selected: app.picasso.tracer.domain.model.GuideType,
    onType: (app.picasso.tracer.domain.model.GuideType) -> Unit,
) {
    PicassoFilterChip(
        selected = visible && selected == guide,
        onClick = { onType(guide) },
        label = stringResource(labelRes),
    )
}

@Composable
private fun Stepper(
    label: String,
    value: Int,
    onValue: (Int) -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { onValue(value - 1) }) {
            Icon(Icons.Default.Remove, contentDescription = stringResource(R.string.decrease, label), tint = MaterialTheme.colorScheme.onSurface)
        }
        Text(
            "$value",
            style = MaterialTheme.typography.labelMedium,
            color = picassoAccentText(),
            modifier = Modifier.widthIn(min = 20.dp),
        )
        IconButton(onClick = { onValue(value + 1) }) {
            Icon(Icons.Default.Add, contentDescription = stringResource(R.string.increase, label), tint = MaterialTheme.colorScheme.onSurface)
        }
    }
}
