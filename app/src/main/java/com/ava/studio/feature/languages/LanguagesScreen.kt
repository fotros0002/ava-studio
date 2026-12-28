package com.ava.studio.feature.languages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ava.studio.core.designsystem.ConfirmDialog
import com.ava.studio.core.designsystem.InfoRow
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.avaColors
import com.ava.studio.core.common.TimeUtils
import com.ava.studio.feature.transcription.TinyAsrModelManager

/**
 * زبان‌ها و موتورهای گفتار (mockup screen «زبان‌ها و موتورهای گفتار»).
 * Only Persian has a real offline engine; the row states (آماده استفاده /
 * دانلود / خراب) come from the real on-disk model manager, never faked.
 */
@Composable
fun LanguagesScreen(
    viewModel: LanguagesViewModel = hiltViewModel(),
    onBack: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = avaColors()
    var confirmDelete by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "بازگشت", tint = colors.text)
            }
            Text("زبان‌ها و موتورهای گفتار", style = MaterialTheme.typography.headlineSmall, color = colors.text)
        }
        Text(
            "موتورهای موردنیاز را دانلود کنید؛ پس از دانلود، تبدیل آفلاین در دسترس است.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )

        // Persian — the real engine
        PanelCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Rounded.Language, contentDescription = null, tint = colors.blue)
                Column(Modifier.weight(1f)) {
                    Text("فارسی — TinyASR", color = colors.text, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "حجم: ${TimeUtils.formatBytes(state.recognizerBytes.takeIf { it > 0 } ?: RECOGNIZER_PINNED_BYTES)} • پشتیبانی: تبدیل فایل و گفتار زنده، آفلاین",
                        color = colors.muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                when (state.modelState) {
                    TinyAsrModelManager.ModelState.READY -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = colors.cyan)
                        Text(" آماده استفاده", color = colors.cyan, style = MaterialTheme.typography.labelMedium)
                    }
                    TinyAsrModelManager.ModelState.CORRUPT -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = colors.gold)
                        Text(" خراب — حذف و دانلود مجدد", color = colors.gold, style = MaterialTheme.typography.labelMedium)
                    }
                    TinyAsrModelManager.ModelState.DOWNLOADING -> CircularProgressIndicator(Modifier.padding(4.dp))
                    else -> OutlinedButton(onClick = viewModel::downloadModels, enabled = !state.downloading) {
                        Icon(Icons.Rounded.Download, contentDescription = null)
                        Text("دانلود")
                    }
                }
            }
            if (state.downloading) {
                Text(
                    "دریافت ${state.downloadLabel}: ${(state.downloadProgress * 100).toInt()}٪",
                    color = colors.muted,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(top = 8.dp)
                )
                androidx.compose.material3.LinearProgressIndicator(
                    progress = { state.downloadProgress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                )
                OutlinedButton(onClick = viewModel::cancelDownload, modifier = Modifier.padding(top = 8.dp)) {
                    Text("لغو دانلود")
                }
            }
        }

        // Silero VAD row (real dependency of the Persian pipeline)
        PanelCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.Language, contentDescription = null, tint = colors.cyan)
                Column(Modifier.weight(1f)) {
                    Text("مدل تشخیص سکوت — Silero VAD", color = colors.text, style = MaterialTheme.typography.titleMedium)
                    Text("حجم: ${TimeUtils.formatBytes(state.vadBytes.takeIf { it > 0 } ?: VAD_PINNED_BYTES)} • همگام با مدل فارسی", color = colors.muted, style = MaterialTheme.typography.labelSmall)
                }
                when (state.modelState) {
                    TinyAsrModelManager.ModelState.READY ->
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = colors.cyan)
                    TinyAsrModelManager.ModelState.CORRUPT ->
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = colors.gold)
                    TinyAsrModelManager.ModelState.DOWNLOADING ->
                        CircularProgressIndicator(Modifier.padding(4.dp))
                    else -> Text("در انتظار دانلود", color = colors.muted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        InfoRow(label = "نسخه موتور", value = "TinyASR @ ۳۹۰۲۱c۵ (پین‌شده)")

        if (state.modelState == TinyAsrModelManager.ModelState.READY ||
            state.modelState == TinyAsrModelManager.ModelState.CORRUPT
        ) {
            OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Delete, contentDescription = null)
                Text("حذف مدل‌ها و آزادسازی فضا")
            }
        }

        if (state.downloading && state.modelState == TinyAsrModelManager.ModelState.CORRUPT) {
            Button(onClick = viewModel::downloadModels, modifier = Modifier.fillMaxWidth()) {
                Text("دانلود مجدد پس از حذف")
            }
        }

        state.message?.let { Text(it, color = colors.cyan, style = MaterialTheme.typography.bodySmall) }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        PanelCard {
            Text(
                "زبان‌های دیگر (انگلیسی، عربی، ترکی و…) هنوز موتور آفلاین ندارند و در این نسخه قابل دانلود نیستند؛ " +
                    "به‌محض افزودن موتور واقعی، در همین صفحه ظاهر می‌شوند.",
                color = colors.muted,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "حذف مدل‌ها؟",
            message = "فایل مدل فارسی و مدل تشخیص سکوت حذف می‌شوند. پرونده‌های آرشیو دست‌نخورده می‌مانند؛ " +
                "برای تبدیل مجدد باید مدل‌ها دوباره دانلود شوند.",
            confirmLabel = "حذف",
            destructive = true,
            onConfirm = {
                confirmDelete = false
                viewModel.deleteModels()
            },
            onDismiss = { confirmDelete = false }
        )
    }
}

private const val RECOGNIZER_PINNED_BYTES = 35_815_700L
private const val VAD_PINNED_BYTES = 1_936_861L
