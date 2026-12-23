package app.picasso.tracer.ui.home

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.picasso.tracer.R
import app.picasso.tracer.domain.model.Project
import app.picasso.tracer.ui.common.PicassoPill
import app.picasso.tracer.ui.common.PicassoSectionHeader
import app.picasso.tracer.ui.common.shareImage
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    onOpenProject: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val context = LocalContext.current
    // Strings come from LocalResources so they follow configuration changes (e.g. language).
    val resources = LocalResources.current
    val loadedProjects by viewModel.loadedProjects.collectAsState()
    val loaded = loadedProjects != null
    val projects = loadedProjects.orEmpty()
    val library by viewModel.library.collectAsState()
    val samples by viewModel.samples.collectAsState()
    val creating by viewModel.creating.collectAsState()
    val errorRes by viewModel.errorRes.collectAsState()
    val query by viewModel.query.collectAsState()
    val sort by viewModel.sort.collectAsState()
    val favoritesOnly by viewModel.favoritesOnly.collectAsState()
    val tags by viewModel.tags.collectAsState()
    val selectedTag by viewModel.selectedTag.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    val haptics = LocalHapticFeedback.current
    val showAds by viewModel.showAds.collectAsState()
    val activity = context as? Activity
    LaunchedEffect(Unit) { activity?.let { viewModel.ads.ensureConsent(it) } }
    val untitled = stringResource(R.string.project_untitled)
    val undoLabel = stringResource(R.string.undo)
    val scope = rememberCoroutineScope()

    // Deleting is immediate and undoable: the card disappears, a snackbar offers Undo for a few seconds.
    val deleteProject: (Project) -> Unit = { project ->
        viewModel.deleteProject(project)
        scope.launch {
            snackbar.currentSnackbarData?.dismiss()
            val closer = launch {
                delay(HomeViewModel.UNDO_WINDOW_MS)
                snackbar.currentSnackbarData?.dismiss()
            }
            val result = snackbar.showSnackbar(
                message = resources.getString(R.string.project_deleted, project.name.ifBlank { untitled }),
                actionLabel = undoLabel,
                duration = SnackbarDuration.Indefinite,
            )
            closer.cancel()
            if (result == SnackbarResult.ActionPerformed) viewModel.undoDelete(project.id)
        }
    }

    // Leaving the screen finishes a pending delete (no stale Undo), so nothing is lost if the app is closed.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                snackbar.currentSnackbarData?.dismiss()
                viewModel.commitPendingDelete()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var renaming by remember { mutableStateOf<Project?>(null) }
    var editingTags by remember { mutableStateOf<Project?>(null) }

    val pickImage = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri: Uri? ->
        if (uri != null) viewModel.createProject(uri, untitled, onOpenProject)
    }
    var photoUri by remember { mutableStateOf<Uri?>(null) }
    val takePhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { saved: Boolean ->
        val uri = photoUri
        if (saved && uri != null) viewModel.createProject(uri, untitled, onOpenProject)
    }

    val errorMessage = errorRes?.let { stringResource(it) }
    LaunchedEffect(errorMessage) {
        if (errorMessage != null) {
            snackbar.showSnackbar(errorMessage)
            viewModel.clearError()
        }
    }

    // Resume only makes sense outside search/favorites filtering.
    val browsing = query.isBlank() && !favoritesOnly && selectedTag == null
    val resume = if (browsing) projects.firstOrNull() else null

    Scaffold(
        // Transparent so the ambient motion drawn behind shows through; content colour set explicitly
        // because it would otherwise be derived from the transparent container.
        modifier = Modifier.background(MaterialTheme.colorScheme.background).ambientMotion(),
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (showAds) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center,
                ) {
                    AdBanner(
                        visible = true,
                        adRequest = viewModel.ads::adRequest,
                    )
                }
            }
        },
    ) { padding ->
        BoxWithConstraints(
            modifier = Modifier.fillMaxSize().padding(padding),
            contentAlignment = Alignment.TopCenter,
        ) {
            val columns = homeGridColumns(minOf(maxWidth, HomeMaxContentWidth).value)
            val wide = isWideHome(columns)
            val newTracing: @Composable () -> Unit = {
                NewTracingRow(
                    creating = creating,
                    onPick = {
                        pickImage.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    onCapture = {
                        val file = File(
                            File(context.cacheDir, "images").apply { mkdirs() },
                            "capture-${System.currentTimeMillis()}.jpg",
                        )
                        val uri = FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            file,
                        )
                        photoUri = uri
                        takePhoto.launch(uri)
                    },
                )
            }
            // First thing to try in an empty app; below the library once there are tracings.
            val sampleSection: LazyGridScope.() -> Unit = {
                if (samples.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        PicassoSectionHeader(
                            title = stringResource(R.string.try_sample),
                            prominent = true,
                            modifier = Modifier.padding(top = 12.dp).entrance(2),
                        )
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            contentPadding = PaddingValues(horizontal = HomeSidePadding),
                            modifier = Modifier.bleed(HomeSidePadding).entrance(3),
                        ) {
                            itemsIndexed(samples) { index, item ->
                                SampleCard(
                                    item = item,
                                    tint = SampleTints[index % SampleTints.size],
                                    enabled = !creating,
                                    onSelect = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.createSample(
                                            item.sample,
                                            resources.getString(item.sample.nameRes),
                                            onOpenProject,
                                        )
                                    },
                                )
                            }
                        }
                    }
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Fixed(columns),
                contentPadding = PaddingValues(start = HomeSidePadding, end = HomeSidePadding, top = 4.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .widthIn(max = HomeMaxContentWidth)
                    .fillMaxSize(),
            ) {
                item(span = { GridItemSpan(maxLineSpan) }) {
                    HomeHeader(onOpenSettings = onOpenSettings, height = homeHeaderHeightDp(maxHeight.value).dp)
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().entrance(0)) {
                        if (wide) {
                            // Big screens: start a tracing and pick up the last one side by side.
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(Modifier.weight(1f)) { newTracing() }
                                resume?.let { project ->
                                    Box(Modifier.weight(1f)) {
                                        ResumeCard(project = project, onOpen = { onOpenProject(project.id) })
                                    }
                                }
                            }
                        } else {
                            newTracing()
                        }
                    }
                }
                if (creating) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator()
                        }
                    }
                }
                resume?.takeIf { !wide }?.let { project ->
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        ResumeCard(project = project, onOpen = { onOpenProject(project.id) }, modifier = Modifier.entrance(1))
                    }
                }
                if (loaded && projects.isEmpty()) sampleSection()
                item(span = { GridItemSpan(maxLineSpan) }) {
                    PicassoSectionHeader(
                        title = stringResource(R.string.library),
                        prominent = true,
                        count = library.size.takeIf { library.isNotEmpty() },
                        modifier = Modifier.padding(top = 12.dp).entrance(4),
                    )
                }
                if (projects.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.entrance(5),
                        ) {
                            OutlinedTextField(
                                value = query,
                                onValueChange = viewModel::setQuery,
                                placeholder = { Text(stringResource(R.string.search_projects)) },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                trailingIcon = {
                                    if (query.isNotEmpty()) {
                                        IconButton(onClick = { viewModel.setQuery("") }) {
                                            Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.clear_search))
                                        }
                                    }
                                },
                                singleLine = true,
                                shape = CircleShape,
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                                ),
                                modifier = Modifier.weight(1f),
                            )
                            SortMenu(sort = sort, onSort = viewModel::setSort)
                        }
                    }
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState()).entrance(6),
                        ) {
                            PicassoPill(
                                label = stringResource(R.string.filter_all),
                                selected = !favoritesOnly && selectedTag == null,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.showAll()
                                },
                                horizontalPadding = 18.dp,
                                verticalPadding = 8.dp,
                            )
                            PicassoPill(
                                label = stringResource(R.string.filter_favorites),
                                selected = favoritesOnly,
                                onClick = {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.setFavoritesOnly(true)
                                },
                                horizontalPadding = 18.dp,
                                verticalPadding = 8.dp,
                            )
                            tags.forEach { tag ->
                                PicassoPill(
                                    label = tag,
                                    selected = selectedTag.equals(tag, ignoreCase = true),
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        viewModel.setTag(tag)
                                    },
                                    horizontalPadding = 18.dp,
                                    verticalPadding = 8.dp,
                                )
                            }
                        }
                    }
                }
                itemsIndexed(library, key = { _, p -> p.id }) { index, project ->
                    ProjectCard(
                        // Cards glide to their new slot on delete, sort and filter. Fade-in is off because entrance() does it.
                        modifier = Modifier.animateItem(fadeInSpec = null).entrance(7 + index),
                        project = project,
                        onOpen = { onOpenProject(project.id) },
                        onToggleFavorite = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            viewModel.toggleFavorite(project)
                        },
                        onShare = {
                            if (!shareImage(context, File(project.imagePath))) {
                                scope.launch { snackbar.showSnackbar(resources.getString(R.string.share_failed)) }
                            }
                        },
                        onTags = { editingTags = project },
                        onRename = { renaming = project },
                        onDelete = { deleteProject(project) },
                    )
                }
                if (loaded && library.isEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        when {
                            projects.isEmpty() -> EmptyProjects()
                            favoritesOnly -> EmptyHint(stringResource(R.string.no_favorites))
                            else -> EmptyHint(stringResource(R.string.no_matches))
                        }
                    }
                }
                if (projects.isNotEmpty()) sampleSection()
            }
        }
    }

    editingTags?.let { project ->
        TagsDialog(
            project = project,
            allTags = tags,
            onDismiss = { editingTags = null },
            onSave = { chosen ->
                editingTags = null
                viewModel.setProjectTags(project, chosen)
            },
        )
    }

    renaming?.let { project ->
        RenameDialog(
            project = project,
            onDismiss = { renaming = null },
            onConfirm = { name ->
                renaming = null
                viewModel.renameProject(project, name)
            },
        )
    }
}

private val HomeSidePadding = 20.dp

/** Widens a row by [side] on both edges so it scrolls under the grid's padding to the screen edge. */
private fun Modifier.bleed(side: Dp): Modifier = layout { measurable, constraints ->
    val extra = side.roundToPx() * 2
    val placeable = measurable.measure(
        constraints.copy(minWidth = constraints.maxWidth + extra, maxWidth = constraints.maxWidth + extra),
    )
    layout(constraints.maxWidth, placeable.height) { placeable.place(-extra / 2, 0) }
}

/** Big in-page header from the new design: large title, tagline and a round settings button. */
@Composable
private fun HomeHeader(onOpenSettings: () -> Unit, height: Dp = 128.dp, modifier: Modifier = Modifier) {
    Box(modifier = modifier.fillMaxWidth().height(height)) {
        BrushStroke(Modifier.align(Alignment.BottomEnd).size(width = 120.dp, height = 84.dp))
        Column(modifier = Modifier.align(Alignment.CenterStart)) {
            Text(
                stringResource(R.string.home_title),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Medium,
            )
            Text(
                stringResource(R.string.tagline),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FilledTonalIconButton(
            onClick = onOpenSettings,
            colors = IconButtonDefaults.filledTonalIconButtonColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
            ),
            modifier = Modifier.align(Alignment.TopEnd).size(44.dp),
        ) {
            Icon(Icons.Default.Settings, contentDescription = stringResource(R.string.settings))
        }
    }
}

@Composable
private fun NewTracingRow(
    creating: Boolean,
    onPick: () -> Unit,
    onCapture: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Button(
            onClick = onPick,
            modifier = Modifier.weight(1f).height(52.dp),
            enabled = !creating,
        ) {
            Icon(Icons.Default.PhotoLibrary, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.pick_image))
        }
        FilledTonalButton(
            onClick = onCapture,
            modifier = Modifier.weight(1f).height(52.dp),
            enabled = !creating,
        ) {
            Icon(Icons.Default.AddAPhoto, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.take_photo))
        }
    }
}

@Composable
private fun SortMenu(
    sort: LibrarySort,
    onSort: (LibrarySort) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = stringResource(R.string.sort))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            SortOption(
                label = stringResource(R.string.sort_newest),
                selected = sort == LibrarySort.NEWEST,
                onClick = { expanded = false; onSort(LibrarySort.NEWEST) },
            )
            SortOption(
                label = stringResource(R.string.sort_oldest),
                selected = sort == LibrarySort.OLDEST,
                onClick = { expanded = false; onSort(LibrarySort.OLDEST) },
            )
            SortOption(
                label = stringResource(R.string.sort_name),
                selected = sort == LibrarySort.NAME,
                onClick = { expanded = false; onSort(LibrarySort.NAME) },
            )
        }
    }
}

@Composable
private fun SortOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = if (selected) {
            { Icon(Icons.Default.Check, contentDescription = null) }
        } else null,
        onClick = onClick,
    )
}

@Composable
private fun RenameDialog(
    project: Project,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(project.id) { mutableStateOf(project.name) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.rename_project)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                placeholder = { Text(stringResource(R.string.rename_hint)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name) }, enabled = name.trim().isNotEmpty()) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        },
    )
}
