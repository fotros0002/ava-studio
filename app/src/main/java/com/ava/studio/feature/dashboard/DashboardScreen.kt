package com.ava.studio.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ava.studio.core.common.TimeUtils
import com.ava.studio.core.designsystem.AvaHeader
import com.ava.studio.core.designsystem.EmptyState
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.SectionHeader
import com.ava.studio.core.designsystem.StatTile
import com.ava.studio.core.designsystem.StaticWaveform
import com.ava.studio.core.designsystem.avaColors

/** خانه — dashboard with system status, recorder studio and recent recordings. */
@Composable
fun DashboardScreen(
    viewModel: DashboardViewModel = hiltViewModel(),
    onOpenPlayer: (String) -> Unit,
    onOpenEditor: (String) -> Unit
) {
    val colors = avaColors()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    val bookmarksCount = recordings.sumOf { it.bookmarks.size }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        AvaHeader()

        RecorderPanel(viewModel)

        // Storage & archive stats
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("فایل‌های آرشیو", "${storage.totalFiles}", Modifier.weight(1f))
            StatTile("حجم مصرفی", TimeUtils.formatBytes(storage.usedBytes), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("فضای آزاد", TimeUtils.formatBytes(storage.freeBytes), Modifier.weight(1f))
            StatTile("نشانک‌ها", "$bookmarksCount", Modifier.weight(1f), accent = colors.cyan)
        }

        // Recent recordings
        PanelCard {
            SectionHeader(
                title = "آخرین ضبط‌ها",
                trailing = {
                    Text(
                        "${recordings.size} فایل",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted
                    )
                }
            )
            Spacer(Modifier.height(8.dp))
            if (recordings.isEmpty()) {
                EmptyState(
                    icon = Icons.Rounded.AudioFile,
                    title = "هنوز فایلی ضبط نشده است",
                    subtitle = "اولین ضبط خود را با استودیوی AVA ثبت کنید"
                )
            } else {
                recordings.take(3).forEach { rec ->
                    RecentRecordingRow(rec, onOpenPlayer, onOpenEditor)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun RecentRecordingRow(
    recording: com.ava.studio.domain.model.Recording,
    onOpenPlayer: (String) -> Unit,
    onOpenEditor: (String) -> Unit
) {
    val colors = avaColors()
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        StaticWaveform(
            peaks = recording.peaks,
            barCount = 36,
            modifier = Modifier.weight(1f).height(44.dp)
        )
        Column(Modifier.width(150.dp)) {
            Text(
                recording.title,
                style = MaterialTheme.typography.titleSmall,
                color = colors.text,
                maxLines = 1
            )
            Text(
                "${TimeUtils.formatDuration(recording.durationMs)} • ${TimeUtils.formatBytes(recording.fileSize)} • ${recording.format.displayName}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                maxLines = 1
            )
        }
        IconButton(onClick = { onOpenPlayer(recording.id) }) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = "پخش",
                tint = colors.blue)
        }
        IconButton(onClick = { onOpenEditor(recording.id) }) {
            Icon(Icons.Rounded.ContentCut, contentDescription = "ویرایش",
                tint = colors.muted)
        }
    }
}
