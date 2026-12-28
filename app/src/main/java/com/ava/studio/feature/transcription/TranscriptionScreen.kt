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
 * تبدیل فایل صوتی به متن — the file-transcription path (mockup: home tab
 * «تبدیل فایل»). Real SAF import, real decode + TinyASR inference, result
 * archived with its audio. The on-device processing note matches the
 * mockup badge «پردازش روی دستگاه انجام می‌شود».
 */
@Composable
fun TranscriptionScreen(
    viewModel: TranscriptionViewModel = hiltViewModel(),
    onBack: () -> Unit,
    onOpenTranscript: (String) -> Unit,
    onOpenExport: (String) -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = avaColors()
    val clipboard = LocalClipboardManager.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(viewModel::transcribe)
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        AvaHeader()
        TextButton(onClick = onBack) { Text("بازگشت") }
        Text("تبدیل فایل صوتی به متن", style = MaterialTheme.typography.headlineSmall, color = colors.text)
        Text(
            "تشخیص گفتار فارسی با موتور TinyASR؛ فایل صوتی پس از انتخاب روی همین دستگاه پردازش می‌شود.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )

        PanelCard {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.Mic, contentDescription = null, tint = colors.cyan)
                Column(Modifier.weight(1f)) {
                    Text("مدل فارسی آفلاین", color = colors.text, style = MaterialTheme.typography.titleMedium)
                    Text("دانلود اولیه حدود ۳۶ مگابایت به‌علاوه مدل تشخیص سکوت؛ پس از دریافت، تبدیل بدون اینترنت انجام می‌شود.", color = colors.muted)
                }
            }
            Button(
                onClick = { picker.launch(arrayOf("audio/*")) },
                enabled = !state.busy,
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
            ) {
                Icon(Icons.Rounded.FileOpen, contentDescription = null)
                Text("انتخاب فایل صوتی")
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
                            (state.rtf?.let { " • نسبت زمان واقعی (RTF): %.2f".format(it) } ?: ""),
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                if (state.segments.isNotEmpty()) {
                    Text(
                        "برچسب‌های زمانی واقعی موتور: ${state.segments.size} قطعه",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted
                    )
                }
                if (state.savedTranscriptId != null) {
                    Text(
                        "پرونده صوت و متن در آرشیو ذخیره شد.",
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

        Text(
            "پردازش روی دستگاه انجام می‌شود",
            style = MaterialTheme.typography.labelSmall,
            color = colors.cyan,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}
