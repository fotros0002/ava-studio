package com.ava.studio.feature.transcription

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ava.studio.core.common.TimeUtils
import com.ava.studio.core.designsystem.AvaHeader
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.avaColors

/**
 * تبدیل فایل صوتی به متن — مسیر مشترک تبدیل (Issue #7 §5).
 * قبل از نمایش انتخاب فایل، گیت آماده‌سازی بسته‌ها نمایش داده می‌شود؛ تا
 * آماده‌شدن، انتخاب فایل پشت همان مرحله است و پس از نصب، خودکار به جریان
 * اصلی برمی‌گردیم. ورود با شناسهٔ ضبط داخلی (recordingId) همان ضبط را بدون
 * وارد‌کردن مجدد تبدیل می‌کند.
 */
@Composable
fun TranscriptionScreen(
    viewModel: TranscriptionViewModel = hiltViewModel(),
    prepViewModel: ModelPrepViewModel = hiltViewModel(),
    recordingId: String? = null,
    onBack: () -> Unit,
    onOpenTranscript: (String) -> Unit,
    onOpenExport: (String) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val prep by prepViewModel.prep.collectAsStateWithLifecycle()
    val ready by prepViewModel.isReady.collectAsStateWithLifecycle()
    val colors = avaColors()
    val clipboard = LocalClipboardManager.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::transcribe)
    }

    // CTA تبدیل به متن برای ضبط داخلی: ورود با rid، پس از آماده‌شدن بسته‌ها،
    // تبدیل همان ضبط را بدون وارد‌کردن مجدد آغاز می‌کند.
    LaunchedEffect(recordingId, ready) {
        if (recordingId != null && ready && !state.busy && state.savedRecordingId == null) {
            viewModel.transcribeRecording(recordingId)
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AvaHeader()
        TextButton(onClick = onBack) { Text("بازگشت") }
        Text(
            if (recordingId != null) "تبدیل ضبط به متن" else "تبدیل فایل صوتی به متن",
            style = MaterialTheme.typography.headlineSmall,
            color = colors.text
        )
        Text(
            "تشخیص گفتار فارسی روی همین دستگاه انجام می‌شود؛ هیچ صوت یا متنی به جایی ارسال نمی‌شود.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )

        if (!ready) {
            // گیت آماده‌سازی: تا نصب کامل، انتخاب فایل پشت این مرحله است.
            ModelPrepCard(
                prep = prep,
                start = prepViewModel::startPreparation,
                pause = prepViewModel::pausePreparation,
                resume = prepViewModel::resumePreparation,
                cancel = prepViewModel::cancelPreparation,
                retry = prepViewModel::retryPreparation
            )
        } else {
            PanelCard {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Rounded.Mic, contentDescription = null, tint = colors.cyan)
                    Column(Modifier.weight(1f)) {
                        Text("تشخیص گفتار فارسی — آماده", color = colors.text, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "بسته‌ها نصب شده‌اند؛ تبدیل بدون اینترنت انجام می‌شود. حالا می‌توانید فایل صوتی انتخاب کنید.",
                            color = colors.muted
                        )
                    }
                }
                if (recordingId == null) {
                    Button(
                        onClick = { picker.launch(arrayOf("audio/*")) },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                    ) {
                        Icon(Icons.Rounded.FileOpen, contentDescription = null)
                        Text("انتخاب فایل صوتی")
                    }
                }
            }

            if (state.busy) {
                PanelCard {
                    Text(state.status, color = colors.text)
                    CircularProgressIndicator(
                        progress = { state.progress.coerceIn(0f, 1f) },
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                    Text(
                        "${(state.progress * 100).toInt()}٪",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted
                    )
                    OutlinedButton(onClick = viewModel::cancel, modifier = Modifier.fillMaxWidth()) {
                        Text("لغو عملیات")
                    }
                }
            } else {
                Text(state.status, color = colors.muted)
            }

            state.error?.let {
                PanelCard { Text(it, color = MaterialTheme.colorScheme.error) }
            }

            if (state.fileName != null) {
                PanelCard {
                    Text("مشخصات فایل", style = MaterialTheme.typography.titleMedium, color = colors.text)
                    Text(
                        "نام: ${state.fileName}\nحجم: ${TimeUtils.formatBytes(state.fileSizeBytes)}\nمدت: ${TimeUtils.formatDuration(state.durationMs)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted
                    )
                }
            }

            if (state.transcript.isNotBlank()) {
                PanelCard {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("متن تشخیص‌داده‌شده", color = colors.text, style = MaterialTheme.typography.titleMedium)
                        OutlinedButton(onClick = { clipboard.setText(AnnotatedString(state.transcript)) }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                            Text("کپی")
                        }
                    }
                    OutlinedTextField(
                        value = state.transcript,
                        onValueChange = { },
                        readOnly = true,
                        modifier = Modifier.fillMaxWidth(),
                        minLines = 6
                    )
                    // Real engine metrics only — no invented numbers (Issue #7 B/H)
                    if (state.inferenceMs > 0) {
                        Text(
                            "زمان پردازش واقعی: ${(state.inferenceMs / 1000f)} ثانیه" +
                                (state.rtf?.let { " • نسبت به طول فایل: %.2f".format(it) } ?: ""),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    if (state.segments.isNotEmpty()) {
                        Text(
                            "برچسب‌های زمانی واقعی: ${state.segments.size} قطعه",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted
                        )
                    }
                    if (state.savedTranscriptId != null) {
                        Text(
                            "پروندهٔ صوت و متن در آرشیو ذخیره شد.",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.cyan,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 8.dp)) {
                        state.savedTranscriptId?.let { tid ->
                            OutlinedButton(onClick = { onOpenTranscript(tid) }) {
                                Icon(Icons.Rounded.Edit, contentDescription = null)
                                Text("مشاهده و ویرایش")
                            }
                            OutlinedButton(onClick = { onOpenExport(tid) }) {
                                Icon(Icons.Rounded.IosShare, contentDescription = null)
                                Text("خروجی و اشتراک")
                            }
                        }
                    }
                }
            }
        }

        Text(
            "پردازش روی دستگاه انجام می‌شود",
            style = MaterialTheme.typography.labelSmall,
            color = colors.cyan,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
