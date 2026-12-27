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
import androidx.compose.material.icons.rounded.FileOpen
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
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ava.studio.core.designsystem.AvaHeader
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.avaColors

@Composable
fun TranscriptionScreen(
    viewModel: TranscriptionViewModel = hiltViewModel(),
    onBack: () -> Unit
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
        Text("تبدیل صوت به متن", style = MaterialTheme.typography.headlineSmall, color = colors.text)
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
                CircularProgressIndicator(progress = { state.progress.coerceIn(0f, 1f) })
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
            }
        }
    }
}
