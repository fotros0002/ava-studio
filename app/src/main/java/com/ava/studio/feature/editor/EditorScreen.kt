package com.ava.studio.feature.editor

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Redo
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Splitscreen
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material.icons.rounded.VerticalAlignTop
import androidx.compose.material.icons.rounded.VerticalAlignBottom
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RangeSlider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ava.studio.core.common.TimeUtils
import com.ava.studio.core.designsystem.CircleIconButton
import com.ava.studio.core.designsystem.ConfirmDialog
import com.ava.studio.core.designsystem.EmptyState
import com.ava.studio.core.designsystem.InfoRow
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.SectionHeader
import com.ava.studio.core.designsystem.avaColors
import com.ava.studio.domain.model.Bookmark
import com.ava.studio.domain.model.Recording

/** ویرایشگر صوت — real PCM editing with selection, trim, cut, split, bookmarks. */
@Composable
fun EditorScreen(
    viewModel: EditorViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onOpenPlayer: (String) -> Unit
) {
    val colors = avaColors()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val editorSettings by viewModel.settings.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "بازگشت", tint = colors.text)
            }
            Column {
                Text("ویرایشگر صوت", style = MaterialTheme.typography.headlineSmall, color = colors.text)
                ui.data?.let {
                    Text(
                        "${it.original.title} • ${TimeUtils.formatDuration(it.sourceDurationMs)}",
                        style = MaterialTheme.typography.labelSmall, color = colors.muted
                    )
                }
            }
        }

        when {
            ui.loading -> {
                PanelCard {
                    Text("در حال رمزگشایی واقعی فایل صوتی…", color = colors.muted,
                        style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(10.dp))
                    LinearProgressIndicator(
                        progress = { ui.progress },
                        modifier = Modifier.fillMaxWidth(),
                        color = colors.blue,
                        trackColor = colors.panel2
                    )
                }
            }

            ui.data == null -> RecordingChooser(viewModel)

            else -> {
                val data = ui.data!!

                // ---- waveform editor ----
                PanelCard {
                    var viewportStart by remember(ui.data?.original?.id) {
                        mutableFloatStateOf(0f)
                    }
                    var viewportSpanFraction by remember(ui.data?.original?.id) {
                        mutableFloatStateOf(1f)
                    }
                    val totalMs = data.sourceDurationMs

                    // Zoomed waveform canvas (source timeline)
                    val viewportStartMs = viewportStart * totalMs
                    val viewportSpanMs = viewportSpanFraction * totalMs

                    Canvas(
                        Modifier
                            .fillMaxWidth()
                            .height(150.dp)
                            .pointerInput(data.original.id, viewportStart, viewportSpanFraction) {
                                detectTapGestures { offset ->
                                    val fraction = (offset.x / size.width).toFloat()
                                    val ms = viewportStartMs + (fraction * viewportSpanMs).toLong()
                                    viewModel.setPlayhead(ms.toLong())
                                }
                            }
                    ) {
                        val w = size.width
                        val h = size.height
                        val mid = h / 2f
                        // background
                        drawRect(colors.panel2)
                        // selection highlight
                        val selA = ((ui.selectionStartMs - viewportStartMs).toFloat() / viewportSpanMs)
                        val selB = ((ui.selectionEndMs - viewportStartMs).toFloat() / viewportSpanMs)
                        if (selB > 0 && selA < 1) {
                            drawRect(
                                color = colors.blue.copy(alpha = 0.18f),
                                topLeft = androidx.compose.ui.geometry.Offset(
                                    (selA.coerceIn(0f, 1f)) * w, 0f
                                ),
                                size = androidx.compose.ui.geometry.Size(
                                    ((selB.coerceIn(0f, 1f)) - selA.coerceIn(0f, 1f)) * w, h
                                )
                            )
                        }
                        // waveform bars within viewport
                        val peaks = data.peaks
                        if (peaks.isNotEmpty()) {
                            val bucketMs = totalMs / peaks.size
                            val barCount = 140
                            val stepPx = w / barCount
                            val barW = (stepPx * 0.6f).coerceAtLeast(1.5f)
                            for (i in 0 until barCount) {
                                val ms = viewportStartMs + (i.toFloat() / barCount) * viewportSpanMs
                                val idx = (ms / bucketMs).toInt().coerceIn(0, peaks.size - 1)
                                val inSegment = data.segments.any {
                                    ms >= it.startSample * 1000 / data.sampleRate &&
                                        ms <= it.endSample * 1000 / data.sampleRate
                                }
                                val v = peaks[idx].coerceIn(0.03f, 1f)
                                val barH = (0.1f + v * 0.9f) * mid
                                drawRoundRect(
                                    color = if (inSegment) colors.cyan else colors.outline,
                                    topLeft = androidx.compose.ui.geometry.Offset(i * stepPx, mid - barH),
                                    size = androidx.compose.ui.geometry.Size(barW, barH * 2),
                                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW, barW)
                                )
                            }
                        }
                        // playhead
                        val phX = ((ui.playheadMs - viewportStartMs).toFloat() / viewportSpanMs) * w
                        if (phX >= 0 && phX <= w) {
                            drawLine(
                                color = colors.gold,
                                start = androidx.compose.ui.geometry.Offset(phX, 0f),
                                end = androidx.compose.ui.geometry.Offset(phX, h),
                                strokeWidth = 2.5f
                            )
                        }
                        // selection handles
                        listOf(selA, selB).forEach { f ->
                            if (f >= 0 && f <= 1) {
                                drawCircle(
                                    color = colors.blue,
                                    radius = 7f,
                                    center = androidx.compose.ui.geometry.Offset(f * w, mid)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Range selection slider
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        RangeSlider(
                            value = ui.selectionStartMs.toFloat()..ui.selectionEndMs.toFloat(),
                            onValueChange = { range ->
                                viewModel.setSelection(range.start.toLong(), range.endInclusive.toLong())
                            },
                            valueRange = 0f..totalMs.toFloat().coerceAtLeast(1f),
                            colors = SliderDefaults.colors(
                                thumbColor = colors.blue,
                                activeTrackColor = colors.blue
                            )
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(
                                TimeUtils.formatDuration(ui.selectionStartMs),
                                style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
                                color = colors.muted
                            )
                            Text(
                                TimeUtils.formatDuration(ui.selectionEndMs),
                                style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
                                color = colors.muted
                            )
                        }
                    }

                    Spacer(Modifier.height(8.dp))

                    // Zoom + pan
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = {
                            viewportStart = (viewportStart - viewportSpanFraction * 0.1f).coerceIn(0f, 1f - viewportSpanFraction)
                        }) { Icon(Icons.Rounded.ChevronRight, contentDescription = "حرکت راست", tint = colors.muted) }
                        Slider(
                            value = viewportSpanFraction,
                            onValueChange = { span ->
                                viewportSpanFraction = span.coerceIn(0.02f, 1f)
                                if (viewportStart > 1f - span) viewportStart = 1f - span
                            },
                            colors = SliderDefaults.colors(activeTrackColor = colors.violet, thumbColor = colors.violet),
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = {
                            viewportStart = (viewportStart + viewportSpanFraction * 0.1f).coerceIn(0f, 1f - viewportSpanFraction)
                        }) { Icon(Icons.Rounded.ChevronLeft, contentDescription = "حرکت چپ", tint = colors.muted) }
                    }
                    Text(
                        "زوم: ${(1f / viewportSpanFraction).toInt()}x — کشیدن اسلایدر به چپ = بزرگ‌نمایی",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted
                    )
                }

                // ---- toolbar ----
                PanelCard {
                    SectionHeader("عملیات ویرایش")
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolButton("برش ابتدا", Icons.Rounded.VerticalAlignBottom) { viewModel.trimStart() }
                        ToolButton("برش انتها", Icons.Rounded.VerticalAlignTop) { viewModel.trimEnd() }
                        ToolButton("حذف انتخاب", Icons.Rounded.Delete) { viewModel.deleteSelection() }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ToolButton("تقسیم", Icons.Rounded.Splitscreen) { viewModel.splitAtPlayhead() }
                        ToolButton("بازگردانی", Icons.Rounded.Undo, enabled = ui.canUndo) { viewModel.undo() }
                        ToolButton("انجام مجدد", Icons.Rounded.Redo, enabled = ui.canRedo) { viewModel.redo() }
                    }
                    Spacer(Modifier.height(10.dp))
                    InfoRow("طول نسخه خروجی", TimeUtils.formatDuration(data.segments.sumOf { it.endSample - it.startSample } * 1000L / data.sampleRate))
                    InfoRow("تعداد قطعات", "${data.segments.size}")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = viewModel::playSelection) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null,
                                modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("پخش انتخاب")
                        }
                        OutlinedButton(onClick = viewModel::stopPreview) {
                            Icon(Icons.Rounded.Stop, contentDescription = null,
                                modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("توقف")
                        }
                    }
                }

                // ---- bookmarks ----
                PanelCard {
                    SectionHeader(
                        title = "نشانک‌ها",
                        trailing = {
                            IconButton(onClick = viewModel::addBookmarkAtPlayhead) {
                                Icon(Icons.Rounded.Add, contentDescription = "نشانک جدید", tint = colors.cyan)
                            }
                        }
                    )
                    if (data.bookmarks.isEmpty()) {
                        Text("با دکمه + نشانکی در محل Playhead بسازید",
                            style = MaterialTheme.typography.bodySmall, color = colors.muted)
                    } else {
                        data.bookmarks.forEach { mark ->
                            BookmarkRow(
                                mark = mark,
                                onSeek = { viewModel.playFromBookmark(mark) },
                                onDelete = { viewModel.deleteBookmark(mark) }
                            )
                        }
                    }
                }

                // ---- save bar ----
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    androidx.compose.material3.Button(
                        onClick = viewModel::exportNewVersion,
                        modifier = Modifier.weight(1f),
                        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                            containerColor = colors.green, contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("ذخیره نسخه جدید (${editorSettings.format.displayName} • ${editorSettings.bitrate.displayName})")
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
    }

    // save dialog
    ui.pendingExport?.let { pending ->
        var title by remember(pending.tempPath) { mutableStateOf(pending.suggestedTitle) }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = viewModel::discardPendingExport,
            containerColor = colors.panel,
            titleContentColor = colors.text,
            textContentColor = colors.muted,
            title = { Text("ذخیره نسخه ویرایش‌شده") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    InfoRow("مدت", TimeUtils.formatHms(pending.durationMs))
                    InfoRow("حجم", TimeUtils.formatBytes(pending.fileSize))
                    InfoRow("فرمت", "${pending.format.displayName} • ${pending.bitrateKbps} kbps")
                    androidx.compose.material3.OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("نام فایل جدید") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("فایل اصلی حفظ می‌شود.", style = MaterialTheme.typography.bodySmall, color = colors.muted)
                }
            },
            confirmButton = {
                androidx.compose.material3.Button(onClick = { viewModel.confirmSaveAsNew(title, "") }) {
                    Text("ذخیره")
                }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = viewModel::discardPendingExport) {
                    Text("انصراف", color = colors.muted)
                }
            }
        )
    }

    ui.message?.let { msg ->
        ConfirmDialog(
            title = "پیام",
            message = msg,
            confirmLabel = "متوجه شدم",
            cancelLabel = "بستن",
            onConfirm = viewModel::consumeMessage,
            onDismiss = viewModel::consumeMessage
        )
    }
}

@Composable
private fun ToolButton(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val colors = avaColors()
    OutlinedButton(onClick = onClick, enabled = enabled) {
        Icon(icon, contentDescription = null, tint = if (enabled) colors.cyan else colors.muted,
            modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelMedium,
            color = if (enabled) colors.text else colors.muted)
    }
}

@Composable
private fun BookmarkRow(mark: Bookmark, onSeek: () -> Unit, onDelete: () -> Unit) {
    val colors = avaColors()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Flag, contentDescription = null,
            tint = Color(mark.colorArgb), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(mark.title, style = MaterialTheme.typography.titleSmall, color = colors.text,
            modifier = Modifier.weight(1f))
        Text(
            TimeUtils.formatDuration(mark.timeMs),
            style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
            color = colors.muted
        )
        androidx.compose.material3.TextButton(onClick = onSeek) {
            Text("برو", color = colors.blue, style = MaterialTheme.typography.labelLarge)
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Rounded.Delete, contentDescription = "حذف", tint = colors.muted,
                modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun RecordingChooser(viewModel: EditorViewModel) {
    val colors = avaColors()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    if (recordings.isEmpty()) {
        EmptyState(
            icon = Icons.Rounded.AudioFile,
            title = "فایلی برای ویرایش نیست",
            subtitle = "ابتدا یک ضبط جدید بسازید یا فایل وارد کنید"
        )
    } else {
        Text("یک فایل برای ویرایش انتخاب کنید", style = MaterialTheme.typography.titleMedium, color = colors.text)
        Spacer(Modifier.height(8.dp))
        // Redesign 2026-12-14 (editor-crash hardening): this LazyColumn lives
        // inside a verticalScroll Column — unbounded max height here is the
        // crash pattern reported for the ویرایش destination. Give the list a
        // bounded height so it never has to measure with infinite constraints.
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.heightIn(max = 420.dp)
        ) {
            items(recordings, key = { it.id }) { rec ->
                PanelCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        com.ava.studio.core.designsystem.StaticWaveform(
                            peaks = rec.peaks, barCount = 36,
                            modifier = Modifier.weight(1f).height(44.dp)
                        )
                        Column(Modifier.width(120.dp)) {
                            Text(rec.title, style = MaterialTheme.typography.titleSmall,
                                color = colors.text, maxLines = 1)
                            Text(
                                "${TimeUtils.formatDuration(rec.durationMs)} • ${rec.format.displayName}",
                                style = MaterialTheme.typography.labelSmall, color = colors.muted
                            )
                        }
                        androidx.compose.material3.Button(onClick = { viewModel.chooseRecording(rec.id) }) {
                            Icon(Icons.Rounded.ContentCut, contentDescription = null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("ویرایش")
                        }
                    }
                }
            }
        }
    }
}
