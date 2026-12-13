package com.ava.studio.feature.settings

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ava.studio.core.designsystem.AvaSwitchRow
import com.ava.studio.core.designsystem.ConfirmDialog
import com.ava.studio.core.designsystem.InfoRow
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.SectionHeader
import com.ava.studio.core.designsystem.avaColors
import com.ava.studio.domain.model.AudioFormat
import com.ava.studio.domain.model.BitrateOption
import com.ava.studio.domain.model.MicSource
import com.ava.studio.domain.model.SampleRateOption
import com.ava.studio.domain.model.ThemeMode
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel(),
    onBack: () -> Unit,
    showBack: Boolean = true
) {
    val colors = avaColors()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val fontScale by viewModel.fontScale.collectAsStateWithLifecycle()
    val storage by viewModel.storage.collectAsStateWithLifecycle()
    val micGranted by viewModel.micGranted.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()

    var confirmCleanupAll by remember { mutableStateOf(false) }
    var confirmCleanupAll2 by remember { mutableStateOf(false) }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.refreshMicStatus() }

    val archiveExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> uri?.let(viewModel::exportArchive) }

    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(message) {
        // QA fix: messages were consumed without ever being displayed.
        message?.let {
            android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
            viewModel.consumeMessage()
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showBack) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "بازگشت", tint = colors.text)
                }
            } else {
                Spacer(Modifier.size(48.dp))
            }
            Text("تنظیمات", style = MaterialTheme.typography.headlineSmall, color = colors.text)
        }

        // ---- General ----
        PanelCard {
            SectionHeader("عمومی و نمایش")
            Spacer(Modifier.height(10.dp))
            Text("حالت نمایش", style = MaterialTheme.typography.titleSmall, color = colors.text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    FilterChip(
                        selected = themeMode == mode,
                        onClick = { viewModel.setTheme(mode) },
                        label = { Text(mode.displayName) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.blue.copy(alpha = 0.2f),
                            selectedLabelColor = colors.blue
                        )
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "اندازه رابط: ${(fontScale * 100).roundToInt()}%",
                style = MaterialTheme.typography.titleSmall,
                color = colors.text
            )
            Slider(
                value = fontScale,
                onValueChange = viewModel::setFontScale,
                valueRange = 0.85f..1.3f,
                colors = SliderDefaults.colors(activeTrackColor = colors.blue, thumbColor = colors.blue)
            )
        }

        // ---- Recording ----
        PanelCard {
            SectionHeader("ضبط صدا")
            Spacer(Modifier.height(10.dp))
            Text("فرمت خروجی", style = MaterialTheme.typography.titleSmall, color = colors.text)
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AudioFormat.entries.forEach { format ->
                    FilterChip(
                        selected = settings.format == format,
                        onClick = { viewModel.setFormat(format) },
                        label = { Text(format.displayName) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.blue.copy(alpha = 0.2f),
                            selectedLabelColor = colors.blue
                        )
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("کیفیت (Bitrate)", style = MaterialTheme.typography.titleSmall, color = colors.text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BitrateOption.entries.forEach { b ->
                    FilterChip(
                        selected = settings.bitrate == b,
                        onClick = { viewModel.setBitrate(b.kbps) },
                        label = { Text(b.displayName) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.blue.copy(alpha = 0.2f),
                            selectedLabelColor = colors.blue
                        )
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("نرخ نمونه‌برداری", style = MaterialTheme.typography.titleSmall, color = colors.text)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SampleRateOption.entries.forEach { sr ->
                    FilterChip(
                        selected = settings.sampleRate == sr,
                        onClick = { viewModel.setSampleRate(sr.hz) },
                        label = { Text(sr.displayName) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.blue.copy(alpha = 0.2f),
                            selectedLabelColor = colors.blue
                        )
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("ورودی صدا", style = MaterialTheme.typography.titleSmall, color = colors.text)
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MicSource.entries.take(3).forEach { src ->
                    FilterChip(
                        selected = settings.micSource == src,
                        onClick = { viewModel.setMicSource(src.ordinal) },
                        label = { Text(src.displayName) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = colors.blue.copy(alpha = 0.2f),
                            selectedLabelColor = colors.blue
                        )
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            AvaSwitchRow(
                label = "کاهش نویز",
                subtitle = if (android.media.audiofx.NoiseSuppressor.isAvailable())
                    "فعال‌سازی فیلتر نویز سیستم در حین ضبط"
                else "در این دستگاه پشتیبانی نمی‌شود",
                checked = settings.noiseReduction,
                enabled = android.media.audiofx.NoiseSuppressor.isAvailable(),
                onChange = viewModel::setNoiseReduction
            )
            AvaSwitchRow(
                label = "ضبط استریو",
                subtitle = "ضبط دوکاناله (پیش‌فرض: مونو با حجم کمتر)",
                checked = settings.stereo,
                onChange = viewModel::setStereo
            )
        }

        // ---- Storage ----
        PanelCard {
            SectionHeader("ذخیره‌سازی و آرشیو")
            Spacer(Modifier.height(8.dp))
            InfoRow("تعداد فایل‌ها", "${storage.totalFiles}")
            InfoRow("حجم مصرف‌شده", com.ava.studio.core.common.TimeUtils.formatBytes(storage.usedBytes))
            InfoRow("فضای آزاد دستگاه", com.ava.studio.core.common.TimeUtils.formatBytes(storage.freeBytes))
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = viewModel::cleanupTemp) {
                    Text("پاک‌سازی فایل‌های موقت")
                }
                OutlinedButton(onClick = { archiveExportLauncher.launch(null) }) {
                    Text("خروجی از آرشیو")
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "فایل‌های صوتی به‌صورت پایدار در حافظه داخلی برنامه ذخیره می‌شوند و پس از Restart دستگاه در دسترس باقی می‌مانند.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted
            )
        }

        // ---- Privacy ----
        PanelCard {
            SectionHeader("حریم خصوصی")
            Spacer(Modifier.height(8.dp))
            InfoRow(
                "دسترسی میکروفون",
                if (micGranted) "داده شده ✓" else "داده نشده ✗",
            )
            if (!micGranted) {
                TextButton(onClick = { micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }) {
                    Text("درخواست دسترسی میکروفون", color = colors.blue)
                }
            }
            Text(
                "AVA کاملاً آفلاین کار می‌کند؛ تمام ضبط‌ها فقط روی حافظه دستگاه شما ذخیره می‌شوند و هیچ داده‌ای به اینترنت ارسال نمی‌شود.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted
            )
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = { confirmCleanupAll = true }) {
                Text("حذف کامل اطلاعات برنامه", color = colors.red)
            }
        }
        Spacer(Modifier.height(6.dp))
    }

    // two-step wipe
    if (confirmCleanupAll) {
        ConfirmDialog(
            title = "حذف کامل داده‌ها — مرحله ۱ از ۲",
            message = "${storage.totalFiles} فایل صوتی، نشانک‌ها و تنظیمات حذف خواهند شد.",
            confirmLabel = "ادامه",
            destructive = true,
            onConfirm = {
                confirmCleanupAll = false
                confirmCleanupAll2 = true
            },
            onDismiss = { confirmCleanupAll = false }
        )
    }
    if (confirmCleanupAll2) {
        ConfirmDialog(
            title = "حذف کامل داده‌ها — تأیید نهایی",
            message = "این عمل غیرقابل بازگشت است و همه آرشیو شما پاک می‌شود.",
            confirmLabel = "حذف برای همیشه",
            destructive = true,
            onConfirm = {
                confirmCleanupAll2 = false
                viewModel.deleteEverything()
            },
            onDismiss = { confirmCleanupAll2 = false }
        )
    }
}
