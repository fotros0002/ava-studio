package com.ava.studio.feature.transcripts

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Notes
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ava.studio.core.designsystem.ConfirmDialog
import com.ava.studio.core.designsystem.EmptyState
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.avaColors
import com.ava.studio.core.common.TimeUtils
import com.ava.studio.domain.model.TranscriptSort
import com.ava.studio.domain.model.TranscriptStatus

/**
 * آرشیو متون — transcript archive (mockup screen «آرشیو مت‌ها»): search over
 * title and full text (raw + edited), sort, open editor, export, multi-select
 * delete with separate confirmation from audio deletion.
 */
@Composable
fun TranscriptsScreen(
    viewModel: TranscriptsViewModel = hiltViewModel(),
    onOpenEditor: (String) -> Unit,
    onOpenExport: (String) -> Unit,
    onBack: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = avaColors()
    var confirmDelete by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<com.ava.studio.domain.model.Transcript?>(null) }

    Column(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "آرشیو متون",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.text,
                modifier = Modifier.weight(1f)
            )
            if (state.selectionMode) {
                TextButton(onClick = viewModel::clearSelection) { Text("انصراف") }
            }
        }

        OutlinedTextField(
            value = state.query,
            onValueChange = viewModel::setQuery,
            placeholder = { Text("جست‌وجو در متون…") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.muted) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TranscriptSort.entries.forEach { sort ->
                FilterChip(
                    selected = state.sort == sort,
                    onClick = { viewModel.setSort(sort) },
                    label = { Text(sort.displayName) }
                )
            }
        }

        if (state.selectionMode) {
            Button(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Delete, contentDescription = null)
                Text("حذف ${state.selection.size} پرونده متنی")
            }
        }

        when {
            state.loading -> CircularProgressIndicator(Modifier.padding(24.dp))
            state.items.isEmpty() -> EmptyState(
                icon = Icons.Rounded.Notes,
                title = "هنوز متنی ثبت نشده است",
                subtitle = "پس از اولین تبدیل صوت به متن، پرونده‌ها این‌جا نمایش داده می‌شوند"
            )
            else -> LazyColumn(Modifier.fillMaxWidth().weight(1f)) {
                items(state.items, key = { it.id }) { transcript ->
                    TranscriptRow(
                        transcript = transcript,
                        selectionMode = state.selectionMode,
                        selected = transcript.id in state.selection,
                        onToggleSelect = { viewModel.toggleSelection(transcript.id) },
                        onOpen = { onOpenEditor(transcript.id) },
                        onExport = { onOpenExport(transcript.id) },
                        onDelete = { deleteTarget = transcript }
                    )
                }
            }
        }

        state.message?.let { Text(it, color = colors.cyan, style = MaterialTheme.typography.bodySmall) }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "حذف پرونده‌های متنی؟",
            message = "تنها نسخه‌های متنی از آرشیو متون حذف می‌شوند. فایل‌های صوتی اصلی حذف نمی‌شوند؛ " +
                "حذف صوت فقط از آرشیو صوت (فایل‌ها) و با تأیید جداگانه انجام می‌شود.",
            confirmLabel = "حذف متن‌ها",
            destructive = true,
            onConfirm = {
                confirmDelete = false
                viewModel.deleteSelected()
            },
            onDismiss = {
                confirmDelete = false
                viewModel.clearSelection()
            }
        )
    }

    // حذف تکی متن با تأیید جداگانه — حذف متن هرگز فایل صوتی را حذف نمی‌کند
    deleteTarget?.let { transcript ->
        ConfirmDialog(
            title = "حذف این متن؟",
            message = "«${transcript.title}» از آرشیو متون حذف می‌شود. فایل صوتی اصلی حذف نمی‌شود.",
            confirmLabel = "حذف متن",
            destructive = true,
            onConfirm = {
                deleteTarget = null
                viewModel.deleteOne(transcript.id)
            },
            onDismiss = { deleteTarget = null }
        )
    }
}

@Composable
private fun TranscriptRow(
    transcript: com.ava.studio.domain.model.Transcript,
    selectionMode: Boolean,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onOpen: () -> Unit,
    onExport: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = avaColors()
    PanelCard {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (selectionMode) {
                Checkbox(checked = selected, onCheckedChange = { onToggleSelect() })
            } else {
                Icon(
                    if (transcript.status == TranscriptStatus.READY) Icons.Rounded.CheckCircle
                    else Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = if (transcript.status == TranscriptStatus.READY) colors.cyan else colors.gold
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    transcript.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.text,
                    maxLines = 1
                )
                Text(
                    "${TimeUtils.formatDateTime(transcript.createdAt)} • " +
                        "${TimeUtils.formatDuration(transcript.audioDurationMs)} • " +
                        "${transcript.language} • ${transcript.engine}" +
                        (if (transcript.editedText.isNotBlank()) " • ویرایش‌شده" else ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                    maxLines = 1
                )
                Text(
                    transcript.displayText,
                    style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Rtl),
                    color = colors.muted,
                    maxLines = 2
                )
            }
            if (!selectionMode) {
                IconButton(onClick = onOpen) {
                    Icon(Icons.Rounded.Edit, contentDescription = "ویرایش", tint = colors.blue)
                }
                IconButton(onClick = onExport) {
                    Icon(Icons.Rounded.IosShare, contentDescription = "خروجی", tint = colors.muted)
                }
                IconButton(onClick = onDelete) {
                    Icon(Icons.Rounded.Delete, contentDescription = "حذف متن", tint = colors.muted)
                }
            }
        }
    }
}
