package com.ava.studio.feature.player

import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay5
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VolumeMute
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Forward5
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ava.studio.core.common.TimeUtils
import com.ava.studio.core.designsystem.CircleIconButton
import com.ava.studio.core.designsystem.EmptyState
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.SectionHeader
import com.ava.studio.core.designsystem.StaticWaveform
import com.ava.studio.core.designsystem.WaveformSeekBar
import com.ava.studio.core.designsystem.avaColors
import kotlin.math.roundToInt

private val SpeedOptions = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onTranscribe: (String) -> Unit = {}
) {
    val colors = avaColors()
    val ui by viewModel.ui.collectAsStateWithLifecycle()
    val hasTranscript by viewModel.hasTranscript.collectAsStateWithLifecycle()
    var showSpeedSheet by remember { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "بازگشت", tint = colors.text)
            }
            Column(Modifier.weight(1f)) {
                Text(
                    ui.current?.title ?: "پخش‌کننده حرفه‌ای",
                    style = MaterialTheme.typography.headlineSmall,
                    color = colors.text,
                    maxLines = 1
                )
                Text(
                    if (ui.current != null)
                        "${ui.current?.format?.displayName} • ${TimeUtils.formatBytes(ui.current?.fileSize ?: 0)}"
                    else "AVA Studio",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
            }
        }

        if (!ui.ready || ui.items.isEmpty()) {
            EmptyState(
                icon = Icons.Rounded.GraphicEq,
                title = "فایلی برای پخش نیست",
                subtitle = "از آرشیو یک فایل انتخاب کنید"
            )
            return@Column
        }

        // Playback error banner (deleted/corrupt/unsupported file) — recoverable,
        // no crash: the user can retry or dismiss (P0-A of Issue #7).
        ui.error?.let { message ->
            PanelCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        Icons.Rounded.Warning,
                        contentDescription = null,
                        tint = colors.red,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.text,
                        modifier = Modifier.weight(1f)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = viewModel::retry,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.blue)
                    ) {
                        Text("تلاش دوباره")
                    }
                    androidx.compose.material3.OutlinedButton(onClick = viewModel::dismissError) {
                        Text("بستن", color = colors.muted)
                    }
                }
            }
        }

        // CTA پیدای تبدیل به متن (بخش 4 Issue: قابلیت فقط در منوی پنهان نباشد)
        ui.current?.let { current ->
            Button(
                onClick = { onTranscribe(current.id) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.cyan,
                    contentColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    if (hasTranscript) Icons.Rounded.Description else Icons.Rounded.GraphicEq,
                    contentDescription = null
                )
                Spacer(Modifier.width(6.dp))
                Text(if (hasTranscript) "مشاهده متن این ضبط" else "تبدیل این ضبط به متن")
            }
        }

        // Waveform seek
        PanelCard {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                WaveformSeekBar(
                    peaks = ui.current?.peaks ?: emptyList(),
                    progress = if (ui.durationMs > 0) ui.positionMs.toFloat() / ui.durationMs else 0f,
                    modifier = Modifier.fillMaxWidth().height(96.dp),
                    onSeek = viewModel::seekToFraction
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(
                        TimeUtils.formatDuration(ui.positionMs),
                        style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
                        color = colors.muted
                    )
                    Text(
                        TimeUtils.formatDuration(ui.durationMs),
                        style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
                        color = colors.muted
                    )
                }
            }
        }

        // Transport controls
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            CircleIconButton(Icons.Rounded.SkipPrevious, "فایل قبلی",
                enabled = ui.hasPrev) { viewModel.previous() }
            Spacer(Modifier.width(14.dp))
            CircleIconButton(Icons.Rounded.Replay5, "۵ ثانیه عقب") { viewModel.seekBy(-5000) }
            Spacer(Modifier.width(14.dp))

            androidx.compose.foundation.layout.Box(
                Modifier
                    .size(82.dp)
                    .background(
                        color = if (ui.isPlaying) colors.gold else colors.blue,
                        shape = androidx.compose.foundation.shape.CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                IconButton(onClick = viewModel::toggle) {
                    Icon(
                        if (ui.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (ui.isPlaying) "مکث" else "پخش",
                        tint = Color.White,
                        modifier = Modifier.size(38.dp)
                    )
                }
            }

            Spacer(Modifier.width(14.dp))
            CircleIconButton(Icons.Rounded.Forward5, "۵ ثانیه جلو") { viewModel.seekBy(5000) }
            Spacer(Modifier.width(14.dp))
            CircleIconButton(Icons.Rounded.SkipNext, "فایل بعدی",
                enabled = ui.hasNext) { viewModel.next() }
        }

        // Options row
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically
        ) {
            androidx.compose.material3.AssistChip(
                onClick = { showSpeedSheet = true },
                label = {
                    Text(
                        if (ui.speed == ui.speed.roundToInt().toFloat()) "${ui.speed.roundToInt()}x"
                        else "${ui.speed}x"
                    )
                },
                leadingIcon = { Icon(Icons.Rounded.Speed, null, tint = colors.cyan, modifier = Modifier.size(18.dp)) }
            )
            IconButton(onClick = viewModel::toggleRepeat) {
                Icon(
                    if (ui.repeatOne) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    contentDescription = "تکرار",
                    tint = if (ui.repeatOne) colors.violet else colors.muted
                )
            }
            IconButton(onClick = viewModel::toggleMute) {
                Icon(
                    if (ui.muted) Icons.Rounded.VolumeMute else Icons.Rounded.VolumeUp,
                    contentDescription = "صدا",
                    tint = if (ui.muted) colors.red else colors.muted
                )
            }
            IconButton(onClick = viewModel::addBookmarkAtCurrent) {
                Icon(Icons.Rounded.Flag, contentDescription = "نشانک در این نقطه", tint = colors.cyan)
            }
        }

        // Volume slider
        PanelCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.VolumeUp, contentDescription = null, tint = colors.muted)
                Slider(
                    value = ui.volume,
                    onValueChange = viewModel::setVolume,
                    colors = SliderDefaults.colors(
                        thumbColor = colors.blue,
                        activeTrackColor = colors.blue
                    ),
                    modifier = Modifier.weight(1f)
                )
                Text("${(ui.volume * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium, color = colors.muted)
            }
        }

        // Bookmarks
        PanelCard {
            SectionHeader(
                title = "نشانک‌ها",
                trailing = { Text("${ui.bookmarks.size}", style = MaterialTheme.typography.labelSmall, color = colors.muted) }
            )
            if (ui.bookmarks.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "با دکمه پرچم در هر نقطه نشانک بسازید",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted
                )
            } else {
                ui.bookmarks.forEach { mark ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Flag, contentDescription = null,
                            tint = Color(mark.colorArgb), modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(mark.title, style = MaterialTheme.typography.titleSmall,
                            color = colors.text, modifier = Modifier.weight(1f))
                        Text(
                            TimeUtils.formatDuration(mark.timeMs),
                            style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
                            color = colors.muted
                        )
            androidx.compose.material3.TextButton(onClick = { viewModel.seekToMs(mark.timeMs) }) {
                Text("برو", color = colors.blue, style = MaterialTheme.typography.labelLarge)
            }
                        IconButton(onClick = { viewModel.deleteBookmark(mark) }) {
                            Icon(Icons.Rounded.Delete, contentDescription = "حذف نشانک",
                                tint = colors.muted, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        // seek to bookmark via row tap is below (kept simple with the "برو" buttons)
    }

    if (showSpeedSheet) {
        ModalBottomSheet(
            onDismissRequest = { showSpeedSheet = false },
            containerColor = colors.panel
        ) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("سرعت پخش", style = MaterialTheme.typography.titleLarge, color = colors.text)
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SpeedOptions.chunked(4).forEach { chunk ->
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            chunk.forEach { speed ->
                                androidx.compose.material3.FilterChip(
                                    selected = ui.speed == speed,
                                    onClick = {
                                        viewModel.setSpeed(speed)
                                        showSpeedSheet = false
                                    },
                                    label = { Text("${speed}x") }
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }
}
