package com.ava.studio.feature.texteditor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Redo
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Undo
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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.avaColors

/**
 * ویرایش متن — RTL transcript editor (mockup screen «ویرایش متن»).
 * Undo/redo, autosave, word/char counters, in-text search, immutable raw
 * view and real timestamp seek when the engine produced timestamps.
 * Formatting buttons (B/I/U) are intentionally absent: transcripts are
 * stored as plain text and fake toggles would violate the honesty rules.
 */
@Composable
fun TextEditorScreen(
    transcriptId: String,
    viewModel: TextEditorViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onOpenExport: (String) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = avaColors()
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(transcriptId) { viewModel.load(transcriptId) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "بازگشت", tint = colors.text)
            }
            Text(
                "ویرایش متن",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.text,
                modifier = Modifier.weight(1f)
            )
            if (state.transcript != null) {
                OutlinedButton(onClick = { onOpenExport(state.transcript!!.id) }) {
                    Text("خروجی و اشتراک")
                }
            }
        }

        when {
            state.loading -> {
                CircularProgressIndicator(Modifier.padding(24.dp))
            }
            state.transcript == null -> {
                Text(state.error ?: "یافت نشد", color = MaterialTheme.colorScheme.error)
            }
            else -> {
                val transcript = state.transcript!!

                // Audio preview with real timestamp seek (only when timestamps exist)
                if (transcript.hasTimestamps && transcript.audioPath != null) {
                    AudioSeekPreview(
                        audioPath = transcript.audioPath,
                        seekRequestMs = state.seekRequestMs,
                        onSeekConsumed = viewModel::consumeSeekRequest,
                        segments = transcript.segments,
                        onSegmentTap = viewModel::requestSeek
                    )
                }

                // Toolbar: undo / redo / copy — all wired to real logic
                PanelCard {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        IconButton(onClick = viewModel::undo) {
                            Icon(Icons.Rounded.Undo, contentDescription = "واگرد", tint = colors.text)
                        }
                        IconButton(onClick = viewModel::redo) {
                            Icon(Icons.Rounded.Redo, contentDescription = "ازنو", tint = colors.text)
                        }
                        IconButton(onClick = { clipboard.setText(AnnotatedString(state.text)) }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = "کپی", tint = colors.text)
                        }
                        Text(
                            "${state.text.length} کاراکتر • ${state.text.trim().split(Regex("\\s+")).count { it.isNotEmpty() }} واژه",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted,
                            modifier = Modifier.weight(1f)
                        )
                        when {
                            state.saving -> Text("در حال ذخیره…", style = MaterialTheme.typography.labelSmall, color = colors.muted)
                            state.dirty -> Text("تغییرات ذخیره‌نشده", style = MaterialTheme.typography.labelSmall, color = colors.gold)
                            state.savedAtMs != null -> Text("ذخیره شد", style = MaterialTheme.typography.labelSmall, color = colors.cyan)
                        }
                    }

                    OutlinedTextField(
                        value = state.text,
                        onValueChange = viewModel::onTextChange,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        minLines = 8,
                        maxLines = 18,
                        textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Rtl)
                    )
                }

                // In-text search
                PanelCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = colors.muted)
                        OutlinedTextField(
                            value = state.searchQuery,
                            onValueChange = viewModel::setSearchQuery,
                            placeholder = { Text("جست‌وجو در متن…") },
                            modifier = Modifier.weight(1f).padding(start = 8.dp),
                            singleLine = true
                        )
                        if (state.searchQuery.isNotBlank()) {
                            Text(
                                "${state.searchMatches} نتیجه",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.muted,
                                modifier = Modifier.padding(horizontal = 8.dp)
                            )
                        }
                    }
                }

                // Immutable raw engine output (Issue #7 E: keep raw separate)
                var showRaw by remember { mutableStateOf(false) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = !showRaw,
                        onClick = { showRaw = false },
                        label = { Text("متن ویرایش‌شده") }
                    )
                    FilterChip(
                        selected = showRaw,
                        onClick = { showRaw = true },
                        label = { Text("خروجی خام موتور") }
                    )
                }
                if (showRaw) {
                    PanelCard {
                        Text(
                            "نسخهٔ خام تغییرناپذیر است و مستقیماً خروجی موتور تشخیص گفتار است.",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted
                        )
                        Text(
                            transcript.rawText,
                            style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Rtl),
                            color = colors.text,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                }

                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }

                OutlinedButton(
                    onClick = viewModel::saveNow,
                    enabled = state.dirty,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("ذخیره تغییرات")
                }
            }
        }
    }
}

/** Compact real-audio preview: play/pause + segment tap → seek to real timestamp. */
@Composable
private fun AudioSeekPreview(
    audioPath: String,
    seekRequestMs: Long?,
    onSeekConsumed: () -> Unit,
    segments: List<com.ava.studio.domain.model.TranscriptSegment>,
    onSegmentTap: (Long) -> Unit
) {
    val colors = avaColors()
    val context = androidx.compose.ui.platform.LocalContext.current
    var playing by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<android.media.MediaPlayer?>(null) }

    fun ensurePlayer(): android.media.MediaPlayer =
        player ?: android.media.MediaPlayer().also { mp ->
            mp.setDataSource(audioPath)
            mp.prepare()
            mp.setOnCompletionListener { playing = false }
            player = mp
        }

    DisposableEffect(audioPath) {
        onDispose {
            player?.release()
            player = null
        }
    }

    LaunchedEffect(seekRequestMs) {
        seekRequestMs?.let { ms ->
            runCatching { ensurePlayer().seekTo(ms.toInt()) }
            onSeekConsumed()
        }
    }

    PanelCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                runCatching {
                    val mp = ensurePlayer()
                    if (mp.isPlaying) { mp.pause(); playing = false } else { mp.start(); playing = true }
                }
            }) {
                Icon(
                    if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (playing) "مکث" else "پخش",
                    tint = colors.blue
                )
            }
            Text(
                "پیش‌نمایش صوت — برای پرش زمانی روی یک قطعه بزنید",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted
            )
        }
        LazyColumn(Modifier.fillMaxWidth().padding(top = 4.dp).heightIn(max = 160.dp)) {
            items(segments, key = { "${it.startMs}-${it.text}" }) { seg ->
                TextButton(onClick = { onSegmentTap(seg.startMs) }) {
                    Text(
                        "${seg.startMs / 1000.0}s — ${seg.text}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.text
                    )
                }
            }
        }
    }
}
