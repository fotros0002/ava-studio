package com.ava.studio.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ava.studio.core.designsystem.AvaHeader
import com.ava.studio.core.designsystem.AvaSwitchRow
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.avaColors
import com.ava.studio.domain.model.RecordingState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text

/** ضبط — focused full studio view: recorder + real-time dictation panel. */
@Composable
fun RecordScreen(
    viewModel: DashboardViewModel = hiltViewModel()
) {
    val colors = avaColors()
    val recordingState by viewModel.state.collectAsStateWithLifecycle()
    val liveEnabled by viewModel.liveEnabled.collectAsStateWithLifecycle()
    val liveState by viewModel.liveState.collectAsStateWithLifecycle()

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AvaHeader(compact = true)
        RecorderPanel(viewModel, large = true)

        // گفتار زنده به متن — real TinyASR streaming over the recorder PCM tap
        PanelCard {
            AvaSwitchRow(
                label = "تبدیل زنده گفتار به متن",
                subtitle = "حین ضبط، متن به‌صورت زنده و روی همین دستگاه ساخته می‌شود",
                checked = liveEnabled,
                onChange = viewModel::setLiveTranscription
            )
            if (liveEnabled) {
                val status = when {
                    liveState.error != null -> liveState.error!!
                    !liveState.active -> "در انتظار شروع تبدیل…"
                    !liveState.listening -> "در حال آماده‌سازی مدل…"
                    recordingState is RecordingState.Recording -> "در حال گوش‌دادن…"
                    recordingState is RecordingState.Paused -> "مکث"
                    else -> "برای شروع، ضبط را آغاز کنید"
                }
                Text(
                    status,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (liveState.error != null) MaterialTheme.colorScheme.error else colors.cyan,
                    modifier = Modifier.padding(top = 6.dp)
                )
                if (liveState.partialText.isNotBlank()) {
                    Text(
                        liveState.partialText,
                        style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Rtl),
                        color = colors.text,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                }
                if (liveState.segmentCount > 0) {
                    Text(
                        "${liveState.segmentCount} قطعه دریافت شد",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        }
    }
}
