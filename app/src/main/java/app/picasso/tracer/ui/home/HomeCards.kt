package app.picasso.tracer.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.picasso.tracer.R
import app.picasso.tracer.domain.model.Project
import app.picasso.tracer.domain.model.TraceFilter
import app.picasso.tracer.ui.common.labelRes
import app.picasso.tracer.ui.common.picassoAccentText
import app.picasso.tracer.ui.theme.PicassoBlack
import app.picasso.tracer.ui.theme.PicassoPaper
import coil3.compose.AsyncImage
import java.io.File
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ResumeCard(
    project: Project,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val press = remember { MutableInteractionSource() }
    Card(
        onClick = onOpen,
        interactionSource = press,
        modifier = modifier.pressScale(press),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
        ),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AsyncImage(
                model = File(project.imagePath),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(12.dp)),
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.continue_last).uppercase(),
                    style = MaterialTheme.typography.labelMedium,
                    color = picassoAccentText(),
                )
                Text(
                    project.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    RelativeTime(project.updatedAt),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.75f),
                )
            }
            Spacer(Modifier.width(12.dp))
            PlayRing()
        }
    }
}

/**
 * Play button for the Continue card. It's decorative: the ring draws once, clockwise from the top, when the card
 * appears, and a soft glow behind the button breathes while the card sits idle. It doesn't represent progress.
 */
@Composable
private fun PlayRing(modifier: Modifier = Modifier) {
    val ring = MaterialTheme.colorScheme.primary
    val onCard = MaterialTheme.colorScheme.onPrimaryContainer
    val fill = remember { Animatable(0f) }
    LaunchedEffect(Unit) { fill.animateTo(1f, tween(900, easing = FastOutSlowInEasing)) }
    val glow: State<Float> = if (rememberAnimationsEnabled()) {
        rememberInfiniteTransition(label = "playGlow").animateFloat(
            initialValue = 0.10f,
            targetValue = 0.26f,
            animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "playGlowAlpha",
        )
    } else {
        remember { mutableStateOf(0.16f) }
    }
    Box(modifier = modifier.size(52.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val width = 3.dp.toPx()
            val topLeft = Offset(width / 2, width / 2)
            val arcSize = Size(size.width - width, size.height - width)
            drawCircle(ring.copy(alpha = glow.value), radius = size.minDimension / 2 - width)
            drawArc(ring.copy(alpha = 0.25f), 0f, 360f, false, topLeft, arcSize, style = Stroke(width))
            if (fill.value > 0f) {
                drawArc(
                    color = ring,
                    startAngle = -90f,
                    sweepAngle = 360f * fill.value,
                    useCenter = false,
                    topLeft = topLeft,
                    size = arcSize,
                    style = Stroke(width, cap = StrokeCap.Round),
                )
            }
        }
        Icon(Icons.Default.PlayArrow, contentDescription = null, tint = onCard, modifier = Modifier.size(28.dp))
    }
}

/** Accent per sample: only a faint wash behind the card and a small dot, so the line art stays the hero. */
internal val SampleTints = listOf(Color(0xFFE99A52), Color(0xFFD79A9A), Color(0xFF8FA5C2))

/** Sample card: the line art on a clean 3:2 panel (uncropped), name and a small go-arrow underneath. */
@Composable
internal fun SampleCard(
    item: SampleItem,
    tint: Color,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    val press = remember { MutableInteractionSource() }
    Card(
        onClick = onSelect,
        enabled = enabled,
        interactionSource = press,
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
        modifier = Modifier.width(176.dp).pressScale(press),
    ) {
        Column(
            modifier = Modifier
                .background(Brush.verticalGradient(listOf(tint.copy(alpha = 0.16f), Color.Transparent)))
                .padding(8.dp),
        ) {
            AsyncImage(
                model = item.file,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(3f / 2f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White),
            )
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 4.dp, top = 10.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.size(8.dp).clip(CircleShape).background(tint))
                Spacer(Modifier.width(8.dp))
                Text(
                    stringResource(item.sample.nameRes),
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Icon(
                    Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

@Composable
internal fun ProjectCard(
    project: Project,
    onOpen: () -> Unit,
    onToggleFavorite: () -> Unit,
    onShare: () -> Unit,
    onTags: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val press = remember { MutableInteractionSource() }
    Card(
        onClick = onOpen,
        interactionSource = press,
        modifier = modifier.pressScale(press),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
    ) {
        Column {
            Box {
                AsyncImage(
                    model = File(project.imagePath),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(4f / 3f),
                )
                // Only worth covering the artwork for when it says something.
                if (project.filter != TraceFilter.ORIGINAL) {
                    FilterBadge(
                        project.filter,
                        Modifier.align(Alignment.TopStart).padding(8.dp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        project.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        RelativeTime(project.updatedAt),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (project.tags.isNotEmpty()) {
                        Text(
                            project.tags.joinToString(" · "),
                            style = MaterialTheme.typography.labelSmall,
                            color = picassoAccentText(),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                FavoriteStar(favorite = project.favorite, onClick = onToggleFavorite)
                Box {
                    IconButton(onClick = { menuExpanded = true }) {
                        Icon(Icons.Default.MoreVert, contentDescription = stringResource(R.string.project_options))
                    }
                    DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.share_image)) },
                            onClick = { menuExpanded = false; onShare() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.tags)) },
                            onClick = { menuExpanded = false; onTags() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.rename)) },
                            onClick = { menuExpanded = false; onRename() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringResource(R.string.delete)) },
                            onClick = { menuExpanded = false; onDelete() },
                        )
                    }
                }
            }
        }
    }
}

/** Small frosted label over the card image naming the filter the project was saved with. */
@Composable
private fun FilterBadge(filter: TraceFilter, modifier: Modifier = Modifier) {
    Text(
        stringResource(filter.labelRes()).uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = PicassoPaper,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier
            .clip(CircleShape)
            .background(PicassoBlack.copy(alpha = 0.55f))
            .padding(horizontal = 9.dp, vertical = 4.dp),
    )
}

/** Star that pops when favorited, dips when unfavorited, and fades its colour either way. */
@Composable
private fun FavoriteStar(favorite: Boolean, onClick: () -> Unit) {
    val scale = remember { Animatable(1f) }
    var firstRun by remember { mutableStateOf(true) }
    LaunchedEffect(favorite) {
        if (firstRun) {
            firstRun = false
            return@LaunchedEffect
        }
        if (favorite) {
            scale.snapTo(0.6f)
            scale.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium))
        } else {
            scale.animateTo(0.82f, tween(80))
            scale.animateTo(1f, tween(140))
        }
    }
    val tint by animateColorAsState(
        targetValue = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = tween(200),
        label = "favoriteTint",
    )
    IconButton(onClick = onClick) {
        Icon(
            if (favorite) Icons.Default.Star else Icons.Default.StarBorder,
            contentDescription = stringResource(R.string.toggle_favorite),
            tint = tint,
            modifier = Modifier.graphicsLayer {
                scaleX = scale.value
                scaleY = scale.value
            },
        )
    }
}

/** Library cards show relative times instead of the full timestamp. */
@Composable
private fun RelativeTime(millis: Long): String {
    val seconds = (System.currentTimeMillis() - millis) / 1000
    return when {
        seconds < 60 -> stringResource(R.string.rel_seconds_ago, seconds.coerceAtLeast(0))
        seconds < 3600 -> stringResource(R.string.rel_minutes_ago, seconds / 60)
        seconds < 86_400 -> stringResource(R.string.rel_hours_ago, seconds / 3600)
        else -> {
            val days = seconds / 86_400
            when {
                days < 2 -> stringResource(if (days == 1L) R.string.rel_yesterday else R.string.rel_today)
                days < 30 -> stringResource(R.string.rel_days_ago, days)
                else -> DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                    .format(Date(millis))
            }
        }
    }
}
