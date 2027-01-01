package com.ava.studio.feature.transcription

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import com.ava.studio.core.common.TimeUtils
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.avaColors

/**
 * کارت آمادهسازی بستههای گفتار (Issue #7 §1): نام نمایشی ساده، حجم کل و
 * دریافتشده، درصد واقعی، سرعت واقعی، ETA فقط وقتی قابل‌اتکا، مراحل تفکیکشدهٔ
 * دریافت/بررسی/نصب، و دکمههای واقعی توقف/ادامه/لغو/تلاش مجدد.
 */
@Composable
fun ModelPrepCard(
    prep: PrepState,
    start: () -> Unit,
    pause: () -> Unit,
    resume: () -> Unit,
    cancel: () -> Unit,
    retry: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "آماده‌سازی تبدیل گفتار به متن",
    headline: String = "برای تبدیل گفتار فارسی، ابتدا بسته‌های زیر دریافت و نصب می‌شوند. پس از آن همهٔ پردازش‌ها آفلاین و روی همین دستگاه انجام می‌شود."
) {
    val colors = avaColors()
    val totalCompressed = prep.artifacts.sumOf { it.totalBytes }
    val receivedTotal = prep.artifacts.sumOf { it.bytesReceived }

    PanelCard(modifier = modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = colors.text)
        Text(
            headline,
            style = MaterialTheme.typography.bodySmall,
            color = colors.muted,
            modifier = Modifier.padding(top = 4.dp)
        )

        if (totalCompressed > 0L && receivedTotal > 0L) {
            Text(
                "مجموع: ${TimeUtils.formatBytes(receivedTotal)} از ${TimeUtils.formatBytes(totalCompressed)}",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        prep.artifacts.forEach { artifact ->
            Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        artifact.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.text,
                        modifier = Modifier.weight(1f)
                    )
                    when (artifact.phase) {
                        ArtifactPhase.DONE -> {
                            Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = colors.cyan)
                            Text(" آماده شد", color = colors.cyan, style = MaterialTheme.typography.labelMedium)
                        }
                        ArtifactPhase.VERIFYING ->
                            Text("در حال بررسی صحت…", color = colors.gold, style = MaterialTheme.typography.labelMedium)
                        ArtifactPhase.INSTALLING ->
                            Text("در حال نصب و آماده‌سازی…", color = colors.gold, style = MaterialTheme.typography.labelMedium)
                        ArtifactPhase.DOWNLOADING -> { /* progress below */ }
                        ArtifactPhase.FAILED ->
                            Text("ناموفق", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.labelMedium)
                        ArtifactPhase.PENDING ->
                            Text("در انتظار دریافت", color = colors.muted, style = MaterialTheme.typography.labelMedium)
                    }
                }
                if (artifact.totalBytes > 0L) {
                    Text(
                        "حجم: ${TimeUtils.formatBytes(artifact.totalBytes)}" +
                            if (artifact.bytesReceived > 0L && artifact.phase == ArtifactPhase.DOWNLOADING) {
                                " • دریافت‌شده: ${TimeUtils.formatBytes(artifact.bytesReceived)}"
                            } else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted
                    )
                }
                if (artifact.phase == ArtifactPhase.DOWNLOADING) {
                    if (artifact.totalBytes > 0L && artifact.bytesReceived > 0L) {
                        val fraction = (artifact.bytesReceived.toFloat() / artifact.totalBytes)
                            .coerceIn(0f, 1f)
                        LinearProgressIndicator(
                            progress = { fraction },
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp)
                        )
                        Text(
                            "در حال دریافت: ${(fraction * 100).toInt()}٪",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    } else {
                        // Server did not report a size: honest bytes-only progress, no fake percent
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 6.dp))
                        Text(
                            "در حال دریافت… ${TimeUtils.formatBytes(artifact.bytesReceived)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    artifact.speedBps?.takeIf { it > 0 }?.let { speed ->
                        Text(
                            "سرعت: ${TimeUtils.formatBytes(speed)} در ثانیه",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted
                        )
                    }
                    Text(
                        text = artifact.etaSeconds?.let { "زمان باقی‌مانده: حدود ${TimeUtils.formatDuration(it * 1000L)}" }
                            ?: "در حال محاسبهٔ زمان باقی‌مانده…",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted
                    )
                }
            }
        }

        // Phase-specific real controls (توقف/ادامه/لغو/تلاش مجدد — همهٔ واقعی)
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(top = 12.dp)
        ) {
            when (prep.phase) {
                PrepPhase.IDLE -> Button(onClick = start) {
                    Icon(Icons.Rounded.Download, contentDescription = null)
                    Text("دریافت و آماده‌سازی")
                }
                PrepPhase.RUNNING -> {
                    OutlinedButton(onClick = pause) {
                        Icon(Icons.Rounded.Pause, contentDescription = null)
                        Text("توقف")
                    }
                    TextButton(onClick = cancel) {
                        Icon(Icons.Rounded.Close, contentDescription = null)
                        Text("لغو")
                    }
                }
                PrepPhase.PAUSED -> {
                    Button(onClick = resume) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Text("ادامه")
                    }
                    TextButton(onClick = cancel) {
                        Icon(Icons.Rounded.Close, contentDescription = null)
                        Text("لغو")
                    }
                }
                PrepPhase.FAILED -> Button(onClick = retry) {
                    Icon(Icons.Rounded.Refresh, contentDescription = null)
                    Text("تلاش مجدد")
                }
                PrepPhase.READY -> Unit
            }
        }

        if (prep.phase == PrepPhase.READY) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = colors.cyan)
                Text(
                    " آماده استفاده؛ می‌توانید ادامه دهید.",
                    color = colors.cyan,
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }

        if (prep.phase == PrepPhase.FAILED && prep.error != null) {
            Text(
                prep.error,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        if (prep.storageNeededBytes > 0L && prep.storageFreeBytes > 0L &&
            prep.storageFreeBytes < prep.storageNeededBytes
        ) {
            Text(
                "فضای آزاد حافظه: ${TimeUtils.formatBytes(prep.storageFreeBytes)} — حداقل لازم: ${TimeUtils.formatBytes(prep.storageNeededBytes)}",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        Text(
            "دریافت اولیه به اینترنت نیاز دارد؛ پس از نصب، تبدیل کاملاً آفلاین است و هیچ صوت یا متنی ارسال نمی‌شود.",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}
