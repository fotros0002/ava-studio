package com.ava.studio.feature.recordings

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ava.studio.core.common.TimeUtils
import com.ava.studio.core.designsystem.ConfirmDialog
import com.ava.studio.core.designsystem.EmptyState
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.TextInputDialog
import com.ava.studio.core.designsystem.avaColors
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.RecordingFilter
import com.ava.studio.domain.model.RecordingSort

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun RecordingsScreen(
    viewModel: RecordingsViewModel = hiltViewModel(),
    onOpenPlayer: (String) -> Unit,
    onOpenEditor: (String) -> Unit,
    onTranscribe: (String) -> Unit = {}
) {
    val colors = avaColors()
    val context = LocalContext.current
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val items by viewModel.filtered.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val transcriptByRecording by viewModel.transcriptByRecording.collectAsStateWithLifecycle()

    var showSearch by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Recording?>(null) }
    var descTarget by remember { mutableStateOf<Recording?>(null) }
    var deleteTarget by remember { mutableStateOf<Recording?>(null) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(viewModel::import) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri -> uri?.let(viewModel::exportOne) }

    val exportAllLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> uri?.let(viewModel::exportAll) }

    LaunchedEffect(Unit) {
        viewModel.shareIntent.collect { intent ->
            runCatching {
                context.startActivity(Intent.createChooser(intent, "اشتراک‌گذاری فایل صوتی"))
            }
        }
    }

    LaunchedEffect(message) {
        message?.let {
            Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
            viewModel.consumeMessage()
        }
    }

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Header row
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("فایل‌های من", style = MaterialTheme.typography.headlineSmall, color = colors.text)
                Text(
                    "${items.size} فایل در این نمایش • آرشیو محلی و آفلاین",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
            }
            IconButton(onClick = { showSearch = !showSearch }) {
                Icon(if (showSearch) Icons.Rounded.Close else Icons.Rounded.Search,
                    contentDescription = "جست‌وجو", tint = colors.text)
            }
            IconButton(onClick = { viewModel.toggleGrid() }) {
                Icon(
                    if (libraryState.gridMode) Icons.Rounded.ViewList else Icons.Rounded.GridView,
                    contentDescription = "حالت نمایش", tint = colors.text
                )
            }
            IconButton(onClick = { importLauncher.launch(arrayOf("audio/*")) }) {
                Icon(Icons.Rounded.UploadFile, contentDescription = "واردکردن فایل", tint = colors.text)
            }
            Box {
                IconButton(onClick = { showSortMenu = true }) {
                    Icon(Icons.Rounded.Sort, contentDescription = "مرتب‌سازی", tint = colors.text)
                }
                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                    RecordingSort.entries.forEach { sort ->
                        DropdownMenuItem(
                            text = { Text(sort.displayName, color = colors.text) },
                            trailingIcon = {
                                // Selected state via a real icon (icon system consistency — no text glyphs)
                                if (libraryState.sort == sort) {
                                    Icon(
                                        Icons.Rounded.Check,
                                        contentDescription = null,
                                        tint = colors.blue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            },
                            onClick = {
                                viewModel.setSort(sort)
                                showSortMenu = false
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("خروجی گروهی به پوشه…", color = colors.text) },
                        leadingIcon = { Icon(Icons.Rounded.FolderZip, null, tint = colors.muted) },
                        onClick = {
                            showSortMenu = false
                            exportAllLauncher.launch(null)
                        }
                    )
                }
            }
        }

        if (showSearch) {
            OutlinedTextField(
                value = libraryState.query,
                onValueChange = viewModel::setQuery,
                label = { Text("جست‌وجو در نام و توضیحات") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Filter chips
        Row(
            Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            RecordingFilter.entries.forEach { filter ->
                FilterChip(
                    selected = libraryState.filter == filter,
                    onClick = { viewModel.setFilter(filter) },
                    label = { Text(filter.displayName) },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = colors.blue.copy(alpha = 0.2f),
                        selectedLabelColor = colors.blue
                    )
                )
            }
        }

        // Selection action bar
        if (selection.isNotEmpty()) {
            PanelCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${selection.size} فایل انتخاب‌شده",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.text,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { exportAllLauncher.launch(null) }) {
                        Icon(Icons.Rounded.FolderZip, contentDescription = "خروجی گروهی", tint = colors.blue)
                    }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(Icons.Rounded.Delete, contentDescription = "حذف گروهی", tint = colors.red)
                    }
                    IconButton(onClick = viewModel::clearSelection) {
                        Icon(Icons.Rounded.Close, contentDescription = "لغو انتخاب", tint = colors.muted)
                    }
                }
            }
        }

        if (busy) {
            LinearProgressIndicator(
                Modifier.fillMaxWidth(),
                color = colors.blue,
                trackColor = colors.panel2
            )
        }

        // Content
        if (items.isEmpty()) {
            EmptyState(
                icon = Icons.Rounded.Label,
                title = "موردی در این نمایش نیست",
                subtitle = "ضبط جدید بسازید یا فایل صوتی وارد کنید"
            )
        } else if (libraryState.gridMode) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 160.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(items, key = { it.id }) { rec ->
                    GridRecordingCard(
                        rec = rec,
                        selected = rec.id in selection,
                        selecting = selection.isNotEmpty(),
                        viewModel = viewModel,
                        hasTranscript = transcriptByRecording.containsKey(rec.id),
                        onOpen = { onOpenPlayer(rec.id) },
                        onEdit = { onOpenEditor(rec.id) },
                        onRename = { renameTarget = rec },
                        onDesc = { descTarget = rec },
                        onDelete = { deleteTarget = rec },
                        onExport = { viewModel.requestExport(rec) },
                        onTranscribe = { onTranscribe(rec.id) }
                    )
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(items, key = { it.id }) { rec ->
                    ListRecordingCard(
                        rec = rec,
                        selected = rec.id in selection,
                        selecting = selection.isNotEmpty(),
                        viewModel = viewModel,
                        hasTranscript = transcriptByRecording.containsKey(rec.id),
                        onOpen = { onOpenPlayer(rec.id) },
                        onEdit = { onOpenEditor(rec.id) },
                        onRename = { renameTarget = rec },
                        onDesc = { descTarget = rec },
                        onDelete = { deleteTarget = rec },
                        onExport = { viewModel.requestExport(rec) },
                        onTranscribe = { onTranscribe(rec.id) }
                    )
                }
            }
        }
    }

    // Dialogs
    if (showDeleteConfirm) {
        ConfirmDialog(
            title = "حذف گروهی",
            message = "${selection.size} فایل به‌همراه متن‌های مرتبط و نشانک‌هایشان حذف می‌شوند. ادامه می‌دهید؟",
            confirmLabel = "حذف",
            destructive = true,
            onConfirm = {
                showDeleteConfirm = false
                viewModel.deleteSelected()
            },
            onDismiss = { showDeleteConfirm = false }
        )
    }

    deleteTarget?.let { rec ->
        ConfirmDialog(
            title = "حذف فایل",
            message = "«${rec.title}» به‌همراه فایل صوتی و متن مرتبط آن برای همیشه حذف می‌شود.",
            confirmLabel = "حذف",
            destructive = true,
            onConfirm = {
                viewModel.deleteOne(rec.id)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null }
        )
    }

    renameTarget?.let { rec ->
        TextInputDialog(
            title = "تغییر نام",
            label = "نام جدید",
            initial = rec.title,
            onConfirm = { value ->
                viewModel.rename(rec.id, value)
                renameTarget = null
            },
            onDismiss = { renameTarget = null }
        )
    }

    descTarget?.let { rec ->
        TextInputDialog(
            title = "توضیحات",
            label = "توضیح فایل",
            initial = rec.description,
            onConfirm = { value ->
                viewModel.updateDescription(rec.id, value)
                descTarget = null
            },
            onDismiss = { descTarget = null }
        )
    }
}

private enum class RecMenu { TRANSCRIBE, PLAY, EDIT, RENAME, DESC, FAVORITE, SHARE, EXPORT, DELETE }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecordingMenu(
    rec: Recording,
    isFavorite: Boolean,
    hasTranscript: Boolean,
    viewModel: RecordingsViewModel,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onDesc: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
    onTranscribe: () -> Unit
) {
    val colors = avaColors()
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) {
            Icon(Icons.Rounded.MoreVert, contentDescription = "بیشتر", tint = colors.muted)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            RecMenu.entries.forEach { action ->
                DropdownMenuItem(
                    text = {
                        Text(
                            when (action) {
                                RecMenu.TRANSCRIBE -> if (hasTranscript) "مشاهده متن" else "تبدیل به متن"
                                RecMenu.PLAY -> "پخش"
                                RecMenu.EDIT -> "ویرایش صوت"
                                RecMenu.RENAME -> "تغییر نام"
                                RecMenu.DESC -> "توضیحات"
                                RecMenu.FAVORITE -> if (isFavorite) "حذف از علاقه‌مندی" else "افزودن به علاقه‌مندی"
                                RecMenu.SHARE -> "اشتراک‌گذاری"
                                RecMenu.EXPORT -> "خروجی گرفتن"
                                RecMenu.DELETE -> "حذف"
                            },
                            color = if (action == RecMenu.DELETE) colors.red else colors.text
                        )
                    },
                    leadingIcon = {
                        Icon(
                            when (action) {
                                RecMenu.TRANSCRIBE -> if (hasTranscript) Icons.Rounded.Description else Icons.Rounded.GraphicEq
                                RecMenu.PLAY -> Icons.Rounded.PlayArrow
                                RecMenu.EDIT -> Icons.Rounded.ContentCut
                                RecMenu.RENAME -> Icons.Rounded.DriveFileRenameOutline
                                RecMenu.DESC -> Icons.Rounded.Description
                                RecMenu.FAVORITE -> if (isFavorite) Icons.Rounded.StarBorder else Icons.Rounded.Star
                                RecMenu.SHARE -> Icons.Rounded.Share
                                RecMenu.EXPORT -> Icons.Rounded.FileDownload
                                RecMenu.DELETE -> Icons.Rounded.Delete
                            },
                            contentDescription = null,
                            tint = if (action == RecMenu.DELETE) colors.red else colors.muted
                        )
                    },
                    onClick = {
                        expanded = false
                        when (action) {
                            RecMenu.TRANSCRIBE -> onTranscribe()
                            RecMenu.PLAY -> onOpen()
                            RecMenu.EDIT -> onEdit()
                            RecMenu.RENAME -> onRename()
                            RecMenu.DESC -> onDesc()
                            RecMenu.FAVORITE -> viewModel.toggleFavorite(rec.id)
                            RecMenu.SHARE -> viewModel.share(rec)
                            RecMenu.EXPORT -> onExport()
                            RecMenu.DELETE -> onDelete()
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun FavoriteToggle(viewModel: RecordingsViewModel, rec: Recording) {
    val colors = avaColors()
    IconButton(onClick = { viewModel.toggleFavorite(rec.id) }) {
        Icon(
            if (rec.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            contentDescription = "علاقه‌مندی",
            tint = if (rec.isFavorite) colors.gold else colors.muted
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ListRecordingCard(
    rec: Recording,
    selected: Boolean,
    selecting: Boolean,
    viewModel: RecordingsViewModel,
    hasTranscript: Boolean,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onDesc: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
    onTranscribe: () -> Unit
) {
    val colors = avaColors()
    PanelCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
        Row(
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { if (selecting) viewModel.toggleSelect(rec.id) else onOpen() },
                    onLongClick = { viewModel.toggleSelect(rec.id) }
                ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (selecting) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { viewModel.toggleSelect(rec.id) },
                    colors = CheckboxDefaults.colors(checkedColor = colors.blue)
                )
            } else {
                FavoriteToggle(viewModel, rec)
            }
            com.ava.studio.core.designsystem.StaticWaveform(
                peaks = rec.peaks,
                barCount = 40,
                modifier = Modifier.weight(1f).height(46.dp)
            )
            Column(Modifier.width(120.dp)) {
                Text(
                    rec.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.text,
                    maxLines = 1
                )
                Text(
                    "${TimeUtils.formatDuration(rec.durationMs)} • ${TimeUtils.formatBytes(rec.fileSize)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
                Text(
                    "${TimeUtils.formatDate(rec.createdAt)} • ${rec.format.displayName} • ${rec.sourceType.displayName}" +
                        if (rec.bookmarks.isNotEmpty()) " • ${rec.bookmarks.size} نشانک" else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    maxLines = 2
                )
            }
            IconButton(onClick = onOpen) {
                Icon(Icons.Rounded.PlayArrow, contentDescription = "پخش", tint = colors.blue)
            }
            // CTA پیدای تبدیل به متن/مشاهده متن در هر ردیف (بخش 4 Issue)
            IconButton(onClick = onTranscribe) {
                Icon(
                    if (hasTranscript) Icons.Rounded.Description else Icons.Rounded.GraphicEq,
                    contentDescription = if (hasTranscript) "مشاهده متن" else "تبدیل به متن",
                    tint = colors.cyan
                )
            }
            RecordingMenu(
                rec = rec,
                isFavorite = rec.isFavorite,
                hasTranscript = hasTranscript,
                viewModel = viewModel,
                onOpen = onOpen,
                onEdit = onEdit,
                onRename = onRename,
                onDesc = onDesc,
                onDelete = onDelete,
                onExport = onExport,
                onTranscribe = onTranscribe
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun GridRecordingCard(
    rec: Recording,
    selected: Boolean,
    selecting: Boolean,
    viewModel: RecordingsViewModel,
    hasTranscript: Boolean,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onDesc: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit,
    onTranscribe: () -> Unit
) {
    val colors = avaColors()
    PanelCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(10.dp)) {
        Column(
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    onClick = { if (selecting) viewModel.toggleSelect(rec.id) else onOpen() },
                    onLongClick = { viewModel.toggleSelect(rec.id) }
                ),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (selecting) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = { viewModel.toggleSelect(rec.id) },
                        colors = CheckboxDefaults.colors(checkedColor = colors.blue)
                    )
                } else {
                    FavoriteToggle(viewModel, rec)
                }
                Spacer(Modifier.weight(1f))
                RecordingMenu(
                    rec = rec,
                    isFavorite = rec.isFavorite,
                    hasTranscript = hasTranscript,
                    viewModel = viewModel,
                    onOpen = onOpen,
                    onEdit = onEdit,
                    onRename = onRename,
                    onDesc = onDesc,
                    onDelete = onDelete,
                    onExport = onExport,
                    onTranscribe = onTranscribe
                )
            }
            com.ava.studio.core.designsystem.StaticWaveform(
                peaks = rec.peaks,
                barCount = 44,
                modifier = Modifier.fillMaxWidth().height(56.dp)
            )
            Text(
                rec.title,
                style = MaterialTheme.typography.titleSmall,
                color = colors.text,
                maxLines = 1
            )
            Text(
                "${TimeUtils.formatDuration(rec.durationMs)} • ${TimeUtils.formatBytes(rec.fileSize)} • ${rec.format.displayName}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                maxLines = 1
            )
            // Same visible CTAs as the list card (consistency between display modes)
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onOpen) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "پخش", tint = colors.blue)
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = onTranscribe) {
                    Icon(
                        if (hasTranscript) Icons.Rounded.Description else Icons.Rounded.GraphicEq,
                        contentDescription = if (hasTranscript) "مشاهده متن" else "تبدیل به متن",
                        tint = colors.cyan
                    )
                }
            }
        }
    }
}
