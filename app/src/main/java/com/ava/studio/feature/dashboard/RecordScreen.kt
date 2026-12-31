package com.ava.studio.feature.dashboard

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
import com.ava.studio.feature.transcription.ArtifactPhase
import com.ava.studio.feature.transcription.ModelPrepCard
import com.ava.studio.feature.transcription.ModelPrepViewModel
import com.ava.studio.feature.transcription.PrepPhase

/**
 * ضبط — صفحهٔ ضبط با پنل گفتار زندهٔ واقعی (Issue #7 §3):
 * متن جزئی حین صحبت از خروجی واقعی موتور میآید؛ تا آمادهشدن بستهها، شروع
 * ضبط با تبدیل زنده پشت مرحلهٔ آمادهسازی است (ضبط معمولی بدون تبدیل همیشه
 * در دسترس میماند) و خطاها با راهکار روشن نمایش داده میشوند.
 */
@Composable
fun RecordScreen(
    viewModel: DashboardViewModel = hiltViewModel(),
    prepViewModel: ModelPrepViewModel = hiltViewModel(),
    onTranscribeRequested: (String) -> Unit = {}
) {
    val colors = avaColors()
    val recordingState by viewModel.state.collectAsStateWithLifecycle()
    val liveEnabled by viewModel.liveEnabled.collectAsStateWithLifecycle()
    val liveState by viewModel.liveState.collectAsStateWithLifecycle()
    val prep by prepViewModel.prep.collectAsStateWithLifecycle()
    val modelsReady by prepViewModel.isReady.collectAsStateWithLifecycle()
    val pendingTranscribe by viewModel.pendingTranscribeRecordingId.collectAsStateWithLifecycle()
    var showLiveError by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    // CTA «تبدیل به متن» در دیالوگ پس از ضبط: ذخیره انجام شده و ناوبری شروع میشود.
    LaunchedEffect(pendingTranscribe) {
        val rid = pendingTranscribe
        if (rid != null) {
            viewModel.consumePendingTranscribe()
            onTranscribeRequested(rid)
        }
    }

    // خطای گفتار زنده بهصورت دیالوگ روشن نمایش داده میشود، نه سکوت.
    LaunchedEffect(liveState.error) {
        if (liveState.error != null) showLiveError = true
    }

    val liveBlocked = liveEnabled && !modelsReady

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        AvaHeader(compact = true)
        RecorderPanel(viewModel, large = true, liveBlocked = liveBlocked)

        // گیت آمادهسازی برای گفتار زنده
        if (liveEnabled && !modelsReady) {
            ModelPrepCard(
                prep = prep,
                start = prepViewModel::startPreparation,
                pause = prepViewModel::pausePreparation,
                resume = prepViewModel::resumePreparation,
                cancel = prepViewModel::cancelPreparation,
                retry = prepViewModel::retryPreparation,
                headline = "برای ضبط با تبدیل زندهٔ گفتار به متن، ابتدا بستهٔ فارسی دریافت و نصب می‌شود. " +
                    "اگر همین حالا می‌خواهید فقط ضبط کنید، کلید تبدیل زنده را خاموش کنید."
            )
        }

        // گفتار زنده به متن — استریم واقعی PCM ضبط به موتور آفلاین
        PanelCard {
            AvaSwitchRow(
                label = "تبدیل زندهٔ گفتار به متن",
                subtitle = "حین ضبط، متن جمله‌به‌جمله روی همین دستگاه ساخته می‌شود",
                checked = liveEnabled,
                onChange = viewModel::setLiveTranscription
            )
            if (liveEnabled) {
                val status = when {
                    liveState.error != null -> liveState.error!!
                    liveState.prepMessage != null -> liveState.prepMessage!!
                    !liveState.active -> "در انتظار شروع تبدیل…"
                    !liveState.listening -> "در حال آماده‌سازی…"
                    recordingState is RecordingState.Recording ->
                        if (liveState.committedText.isBlank() && liveState.partialText.isBlank())
                            "در حال شنیدن… متن حین صحبت‌کردن ظاهر می‌شود"
                        else "در حال شنیدن…"
                    recordingState is RecordingState.Paused -> "مکث"
                    else -> "برای شروع، ضبط را آغاز کنید"
                }
                Text(
                    status,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (liveState.error != null) MaterialTheme.colorScheme.error else colors.cyan,
                    modifier = Modifier.padding(top = 6.dp)
                )
                // متن قطعی (commit) — نهایی و ذخیره‌شونده
                if (liveState.committedText.isNotBlank()) {
                    Text(
                        liveState.committedText,
                        style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Rtl),
                        color = colors.text,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                }
                // متن موقت (partial) — همچنان در حال تغییر؛ با ظاهر کم‌رنگ مشخص می‌شود
                if (liveState.partialText.isNotBlank()) {
                    Text(
                        "در حال تشخیص: ${liveState.partialText}",
                        style = MaterialTheme.typography.bodyMedium.copy(textDirection = TextDirection.Rtl),
                        color = colors.muted,
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                    )
                }
                if (liveState.segmentCount > 0) {
                    Text(
                        "${liveState.segmentCount} واژه قطعی دریافت شد",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                if (liveState.droppedFrames > 0) {
                    Text(
                        "توجه: ابتدای ضبط (${liveState.droppedFrames / 48000} ثانیه اول) به‌دلیل آماده‌سازی دریافت نشد.",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.gold,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
            }
        }
    }

    if (showLiveError && liveState.error != null) {
        AlertDialog(
            onDismissRequest = {
                showLiveError = false
                viewModel.clearLiveError()
            },
            containerColor = colors.panel,
            titleContentColor = colors.text,
            textContentColor = colors.muted,
            title = { Text("تبدیل زنده فعال نشد") },
            text = { Text(liveState.error ?: "") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLiveError = false
                        viewModel.clearLiveError()
                        // If a recording is running, try activating again.
                        viewModel.setLiveTranscription(true)
                    }
                ) { Text("تلاش مجدد") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showLiveError = false
                    viewModel.clearLiveError()
                }) { Text("بستن") }
            }
        )
    }
}
