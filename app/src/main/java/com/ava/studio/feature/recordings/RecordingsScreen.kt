package com.ava.studio.feature.recordings

import android.content.Intent
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Sort
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.ViewList
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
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
import com.ava.studio.audio.processing.SplitMath
import com.ava.studio.core.common.TimeUtils
import com.ava.studio.core.designsystem.ConfirmDialog
import com.ava.studio.core.designsystem.EmptyState
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.TextInputDialog
import com.ava.studio.core.designsystem.avaColors
import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.RecordingFilter
import com.ava.studio.domain.model.RecordingSort

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun RecordingsScreen(
    viewModel: RecordingsViewModel = hiltViewModel(),
    onOpenPlayer: (String) -> Unit,
    onOpenEditor: (String) -> Unit
) {
    val colors = avaColors()
    val context = LocalContext.current
    val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()
    val items by viewModel.filtered.collectAsStateWithLifecycle()
    val selection by viewModel.selection.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val pendingExport by viewModel.pendingExport.collectAsStateWithLifecycle()
    val pendingShare by viewModel.pendingShare.collectAsStateWithLifecycle()
    val splitParts by viewModel.splitParts.collectAsStateWithLifecycle()
    val splitProgress by viewModel.splitProgress.collectAsStateWithLifecycle()
    val previewPath by viewModel.previewPath.collectAsStateWithLifecycle()
    val inlineId by viewModel.inlinePlayingId.collectAsStateWithLifecycle()
    val inlinePlaying by viewModel.inlineIsPlaying.collectAsStateWithLifecycle()

    var showSearch by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<Recording?>(null) }
    var descTarget by remember { mutableStateOf<Recording?>(null) }
    var deleteTarget by remember { mutableStateOf<Recording?>(null) }
    var splitMinutes by remember { mutableStateOf("5") }
    var splitFormat by remember { mutableStateOf(AudioFormat.OGG) }
    var splitKbps by remember { mutableStateOf(128) }
    var showSplitPicker by remember { mutableStateOf(false) }
    var selectedSplitPaths by remember { mutableStateOf<Set<String>>(emptySet()) }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let(viewModel::import) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri -> uri?.let(viewModel::exportOne) }

    val exportAllLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> uri?.let(viewModel::exportAll) }

    // Opening the single-file export picker when a recording is queued for export.
    // Previously this launcher was never launched: the "خروجی گرفتن" action did nothing.
    // The nonce is keyed so repeated taps on the same recording re-open the picker.
    val exportNonce by viewModel.exportNonce.collectAsStateWithLifecycle()
    LaunchedEffect(exportNonce) {
        if (exportNonce > 0) {
            pendingExport?.let { rec ->
                exportLauncher.launch("${rec.title}.${rec.format.extension}")
            }
        }
    }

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
    LaunchedEffect(splitParts) {
        if (splitParts.isNotEmpty()) {
            selectedSplitPaths = splitParts.map { it.file.absolutePath }.toSet()
            showSplitPicker = true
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
                            text = {
                                Text(
                                    sort.displayName + if (libraryState.sort == sort) " ✓" else "",
                                    color = colors.text
                                )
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

        // Live split progress (long files must show processing state, not a frozen UI)
        splitProgress?.let { p ->
            PanelCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "در حال تقطیع فایل به قطعات…",
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.text
                    )
                    LinearProgressIndicator(
                        progress = { p },
                        Modifier.fillMaxWidth(),
                        color = colors.blue,
                        trackColor = colors.panel2
                    )
                }
            }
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
                        inlineActive = inlineId == rec.id,
                        inlinePlaying = inlinePlaying,
                        viewModel = viewModel,
                        onOpen = {
                            viewModel.stopInline()
                            onOpenPlayer(rec.id)
                        },
                        onEdit = { onOpenEditor(rec.id) },
                        onRename = { renameTarget = rec },
                        onDesc = { descTarget = rec },
                        onDelete = { deleteTarget = rec },
                        onExport = { viewModel.requestExport(rec) }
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
                        inlineActive = inlineId == rec.id,
                        inlinePlaying = inlinePlaying,
                        viewModel = viewModel,
                        onOpen = {
                            viewModel.stopInline()
                            onOpenPlayer(rec.id)
                        },
                        onEdit = { onOpenEditor(rec.id) },
                        onRename = { renameTarget = rec },
                        onDesc = { descTarget = rec },
                        onDelete = { deleteTarget = rec },
                        onExport = { viewModel.requestExport(rec) }
                    )
                }
            }
        }
    }

    // Dialogs
    if (showDeleteConfirm) {
        ConfirmDialog(
            title = "حذف گروهی",
            message = "${selection.size} فایل به‌همراه نشانک‌هایشان حذف می‌شوند. ادامه می‌دهید؟",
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
            message = "«${rec.title}» برای همیشه حذف می‌شود.",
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
    pendingShare?.let { rec ->
        val minutes = splitMinutes.toIntOrNull()?.coerceIn(1, 60) ?: 5
        val segmentMs = minutes * 60_000L
        val partCount = SplitMath.partCount(rec.durationMs, segmentMs)
        val partDurations = SplitMath.partDurationsMs(rec.durationMs, segmentMs)
        AlertDialog(
            onDismissRequest = viewModel::consumePendingShare,
            title = { Text("اشتراک‌گذاری فایل صوتی") },
            text = {
                // Scrollable body: with all presets present the content can
                // exceed the dialog height on small screens — nothing must
                // become unreachable for the user.
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text("روش ارسال را انتخاب کنید: ارسال فایل اصلی یا تقسیم آن به قطعات مستقل.")
                    Text("فرمت خروجی", style = MaterialTheme.typography.labelMedium, color = colors.muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = splitFormat == AudioFormat.OGG,
                            onClick = { splitFormat = AudioFormat.OGG },
                            label = { Text("OGG/Vorbis (پیش‌فرض)") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.blue.copy(alpha = 0.2f),
                                selectedLabelColor = colors.blue
                            )
                        )
                        FilterChip(
                            selected = splitFormat == AudioFormat.MP3,
                            onClick = { splitFormat = AudioFormat.MP3 },
                            label = { Text("MP3") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = colors.blue.copy(alpha = 0.2f),
                                selectedLabelColor = colors.blue
                            )
                        )
                    }
                    Text("کیفیت", style = MaterialTheme.typography.labelMedium, color = colors.muted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            96 to "اقتصادی",
                            128 to "استاندارد",
                            160 to "بالا",
                            192 to "بسیار بالا"
                        ).forEach { (kbps, tag) ->
                            FilterChip(
                                selected = splitKbps == kbps,
                                onClick = { splitKbps = kbps },
                                label = { Text("$kbps $tag") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.blue.copy(alpha = 0.2f),
                                    selectedLabelColor = colors.blue
                                )
                            )
                        }
                    }
                    Text("مدت هر قطعه", style = MaterialTheme.typography.labelMedium, color = colors.muted)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(1, 2, 5, 10, 15, 30).forEach { m ->
                            FilterChip(
                                selected = splitMinutes == m.toString(),
                                onClick = { splitMinutes = m.toString() },
                                label = { Text("$m دقیقه") },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = colors.blue.copy(alpha = 0.2f),
                                    selectedLabelColor = colors.blue
                                )
                            )
                        }
                    }
                    OutlinedTextField(
                        value = splitMinutes,
                        onValueChange = { value ->
                            splitMinutes = value.filter(Char::isDigit).take(2)
                        },
                        label = { Text("مقدار دلخواه (۱ تا ۶۰ دقیقه)") },
                        singleLine = true
                    )
                    if (partCount > 0 && partDurations.isNotEmpty()) {
                        val tail = partDurations.last()
                        Text(
                            "پیش‌نمایش: این فایل به $partCount قطعه ${splitFormat.displayName} تقسیم می‌شود" +
                                (if (partDurations.size > 1) "؛ قطعه آخر ${TimeUtils.formatHms(tail)}" else ""),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.text
                        )
                    }
                    Text(
                        "خروجی واقعی ${splitFormat.displayName} با کدک اصلی است؛ هر قطعه فایلی مستقل و قابل پخش و فایل اصلی دست‌نخورده می‌ماند. مدت قطعات با تلورانس چند صد میلی‌ثانیه‌ای کدک اندازه‌گیری شود.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    viewModel.consumePendingShare()
                    viewModel.share(rec)
                }) { Text("ارسال کامل") }
            },
            dismissButton = {
                Row {
                    TextButton(
                        enabled = !busy && splitProgress == null &&
                            (splitMinutes.toIntOrNull()?.let { it in 1..60 } == true),
                        onClick = {
                            viewModel.consumePendingShare()
                            viewModel.splitForShare(rec, minutes, splitFormat, splitKbps)
                        }
                    ) { Text("تقطیع و انتخاب قطعات") }
                    TextButton(onClick = viewModel::consumePendingShare) { Text("انصراف") }
                }
            }
        )
    }

    if (showSplitPicker && splitParts.isNotEmpty()) {
        val selected = splitParts.filter { it.file.absolutePath in selectedSplitPaths }
        AlertDialog(
            onDismissRequest = {
                showSplitPicker = false
                viewModel.stopPartPreview()
            },
            title = { Text("انتخاب قطعات برای ارسال") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("ترتیب قطعات بر اساس شماره حفظ می‌شود؛ هر قطعه فایلی مستقل و قابل پخش است.")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            selectedSplitPaths = splitParts.map { it.file.absolutePath }.toSet()
                        }) { Text("انتخاب همه") }
                        TextButton(onClick = { selectedSplitPaths = emptySet() }) {
                            Text("لغو انتخاب همه")
                        }
                    }
                    Column(
                        Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        splitParts.forEach { part ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(
                                    checked = part.file.absolutePath in selectedSplitPaths,
                                    onCheckedChange = { checked ->
                                        selectedSplitPaths = if (checked) {
                                            selectedSplitPaths + part.file.absolutePath
                                        } else {
                                            selectedSplitPaths - part.file.absolutePath
                                        }
                                    }
                                )
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        part.file.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.text
                                    )
                                    Text(
                                        "${TimeUtils.formatHms(part.durationMs)} • ${TimeUtils.formatBytes(part.sizeBytes)} • ${part.format.displayName} ${part.bitrateKbps} kbps",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.muted
                                    )
                                }
                                IconButton(onClick = { viewModel.togglePartPreview(part.file) }) {
                                    Icon(
                                        if (previewPath == part.file.absolutePath) Icons.Rounded.Pause
                                        else Icons.Rounded.PlayArrow,
                                        contentDescription = "پخش قطعه",
                                        tint = colors.blue
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = selected.isNotEmpty(),
                    onClick = {
                        viewModel.stopPartPreview()
                        viewModel.shareSplitFiles(selected.map { it.file })
                        showSplitPicker = false
                    }
                ) { Text("اشتراک‌گذاری ${selected.size} قطعه") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showSplitPicker = false
                    viewModel.stopPartPreview()
                }) { Text("بستن") }
            }
        )
    }
}

private enum class RecMenu { PLAY, EDIT, RENAME, DESC, FAVORITE, SHARE, EXPORT, DELETE }

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun RecordingMenu(
    rec: Recording,
    isFavorite: Boolean,
    viewModel: RecordingsViewModel,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onDesc: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit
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
                            RecMenu.PLAY -> onOpen()
                            RecMenu.EDIT -> onEdit()
                            RecMenu.RENAME -> onRename()
                            RecMenu.DESC -> onDesc()
                            RecMenu.FAVORITE -> viewModel.toggleFavorite(rec.id)
                            RecMenu.SHARE -> viewModel.requestShare(rec)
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
    inlineActive: Boolean,
    inlinePlaying: Boolean,
    viewModel: RecordingsViewModel,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onDesc: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit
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
            // Bug #4 redesign: Play plays/pauses in place — no navigation.
            IconButton(onClick = { viewModel.toggleInline(rec) }) {
                Icon(
                    if (inlineActive && inlinePlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (inlineActive && inlinePlaying) "مکث پخش" else "پخش همان‌جا",
                    tint = if (inlineActive) colors.cyan else colors.blue
                )
            }
            RecordingMenu(
                rec = rec,
                isFavorite = rec.isFavorite,
                viewModel = viewModel,
                onOpen = onOpen,
                onEdit = onEdit,
                onRename = onRename,
                onDesc = onDesc,
                onDelete = onDelete,
                onExport = onExport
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
    inlineActive: Boolean,
    inlinePlaying: Boolean,
    viewModel: RecordingsViewModel,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onDesc: () -> Unit,
    onDelete: () -> Unit,
    onExport: () -> Unit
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
                    viewModel = viewModel,
                    onOpen = onOpen,
                    onEdit = onEdit,
                    onRename = onRename,
                    onDesc = onDesc,
                    onDelete = onDelete,
                    onExport = onExport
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
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "${TimeUtils.formatDuration(rec.durationMs)} • ${TimeUtils.formatBytes(rec.fileSize)} • ${rec.format.displayName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                // Bug #4 redesign: inline play in the grid card too.
                IconButton(onClick = { viewModel.toggleInline(rec) }) {
                    Icon(
                        if (inlineActive && inlinePlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (inlineActive && inlinePlaying) "مکث پخش" else "پخش همان‌جا",
                        tint = if (inlineActive) colors.cyan else colors.blue
                    )
                }
            }
        }
    }
}
