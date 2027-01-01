package com.ava.studio.feature.transcription

import android.os.StatFs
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
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ava.studio.core.common.TimeUtils
import com.ava.studio.core.designsystem.AvaHeader
import com.ava.studio.core.designsystem.InfoRow
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.SectionHeader
import com.ava.studio.core.designsystem.avaColors
import java.io.File

/**
 * تبدیل فایل صوتی به متن — مسیر مشترک تبدیل (Issue #7 §5).
 * کار تبدیل در TranscriptionOrchestrator (سرویس پس‌زمینه) اجرا می‌شود؛
 * بستن این صفحه پردازش را متوقف نمی‌کند و وضعیت پس از بازگشت بازیابی می‌شود.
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
    val task by viewModel.task.collectAsStateWithLifecycle()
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
        if (recordingId != null && ready && !viewModel.busy && task.transcriptId == null) {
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
            // کارت ادامهٔ پردازش نیمه‌کاره (بازیابی پس از خروج/Restart)
            if (task.canResume && !viewModel.busy) {
                PanelCard {
                    SectionHeader("پردازش نیمه‌کاره")
                    Text(
                        task.statusText,
                        color = colors.muted,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    Button(
                        onClick = viewModel::resumeInterrupted,
                        modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Text("ادامه پردازش")
                    }
                }
            }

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
                        enabled = !viewModel.busy,
                        modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
                    ) {
                        Icon(Icons.Rounded.FileOpen, contentDescription = null)
                        Text("انتخاب فایل صوتی")
                    }
                }
            }

            // محدودیت‌های واقعی (از معماری اندازه‌گیری‌شده، نه حدس)
            LimitsCard()

            if (viewModel.busy || task.phase == TranscriptionOrchestrator.Phase.TRANSCRIBING) {
                PanelCard {
                    Text(task.statusText, color = colors.text)
                    // انیمیشن متصل به وضعیت واقعی پردازش
                    TranscriptionSvgAnimation(
                        phase = task.phase,
                        progress = task.progress,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                    Text(
                        "${(task.progress * 100).toInt()}٪ • پوشش زمانی: ${(task.stats.coverage * 100).toInt()}٪" +
                            if (task.stats.piecesDone > 0) " • ${task.stats.piecesDone} قطعه پردازش‌شده" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.muted
                    )
                    OutlinedButton(onClick = viewModel::cancel, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                        Text("لغو پردازش")
                    }
                    Text(
                        "پردازش در پس‌زمینه ادامه می‌یابد؛ بستن این صفحه آن را متوقف نمی‌کند.",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.cyan,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    if (task.transcriptPreview.isNotBlank()) {
                        Text(
                            task.transcriptPreview,
                            style = MaterialTheme.typography.bodySmall.copy(textDirection = TextDirection.Rtl),
                            color = colors.muted,
                            modifier = Modifier.padding(top = 8.dp)
                        )
                    }
                }
            }

            task.error?.let {
                PanelCard { Text(it, color = MaterialTheme.colorScheme.error) }
            }

            if (task.phase == TranscriptionOrchestrator.Phase.COMPLETED) {
                ReportPanel(
                    task = task,
                    onCopy = { clipboard.setText(androidx.compose.ui.text.AnnotatedString(task.transcriptPreview)) },
                    onOpenTranscript = { task.transcriptId?.let(onOpenTranscript) },
                    onOpenExport = { task.transcriptId?.let(onOpenExport) }
                )
            }

            if (!viewModel.busy && task.phase != TranscriptionOrchestrator.Phase.COMPLETED && task.transcriptPreview.isNotBlank()) {
                // متن حفظ‌شدهٔ یک پردازش متوقف‌شده/لغوشده
                PanelCard {
                    SectionHeader("متن بخش‌های تکمیل‌شده")
                    OutlinedTextField(
                        value = task.transcriptPreview,
                        onValueChange = { },
                        readOnly = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                        minLines = 4,
                        maxLines = 12
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                        OutlinedButton(onClick = {
                            clipboard.setText(androidx.compose.ui.text.AnnotatedString(task.transcriptPreview))
                        }) {
                            Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                            Text("کپی")
                        }
                        task.transcriptId?.let { tid ->
                            OutlinedButton(onClick = { onOpenTranscript(tid) }) {
                                Icon(Icons.Rounded.Edit, contentDescription = null)
                                Text("مشاهده و ویرایش")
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
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * محدودیت‌های واقعی برنامه — همهٔ اعداد از معماری واقعی اندازه‌گیری شده‌اند:
 *  - فرمت‌های ورود: MP3 / M4A / WAV / OGG (Opus) — از MediaExtractor/MediaCodec
 *  - نرخ نمونه‌برداری ورودی: ۱۶ تا ۱۹۲ کیلوهرتز (میixed به مونو ۱۶kHz برای موتور)
 *  - هر قطعهٔ پردازش ≤ ۲۰ ثانیه — پس هیچ سقف مدت مصنوعی وجود ندارد؛ فایل بلند
 *    به قطعات پیوسته تقسیم و کل مدت پردازش می‌شود
 *  - مرز واقعی = فضای ذخیره‌سازی: PCM موقت ≈ ۱٫۹ مگابایت بر دقیقه + فایل آرشیو
 */
@Composable
private fun LimitsCard() {
    val colors = avaColors()
    val dir: File? = androidx.compose.ui.platform.LocalContext.current.let { ctx ->
        runCatching { ctx.filesDir }.getOrNull()
    }
    val freeGb: Double? = dir?.let {
        runCatching {
            val stat = StatFs(it.absolutePath)
            stat.availableBytes / (1024.0 * 1024.0 * 1024.0)
        }.getOrNull()
    }
    PanelCard {
        SectionHeader("محدودیت‌ها و فضای لازم")
        InfoRow("فرمت‌های پشتیبانی‌شده", "MP3 ، M4A ، WAV ، OGG (Opus)")
        InfoRow("نرخ نمونه‌برداری", "۱۶ تا ۱۹۲ کیلوهرتز (تک‌کاناله یا استریو)")
        InfoRow("مدت فایل", "بدون سقف مصنوعی — فایل بلند به قطعات پیوسته تقسیم می‌شود")
        InfoRow("پردازش", "کاملاً آفلاین روی همین دستگاه")
        Text(
            "فضای آزاد پیشنهادی: حدود ۲ مگابایت برای هر دقیقه صوت" +
                (freeGb?.let { " — فضای آزاد این دستگاه: %.1f گیگابایت".format(it) } ?: ""),
            style = MaterialTheme.typography.labelSmall,
            color = if ((freeGb ?: 99.0) < 1.0) MaterialTheme.colorScheme.error else colors.muted,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

/**
 * گزارش کامل پس از تبدیل — همهٔ مقادیر از دادهٔ واقعی پردازش می‌آیند
 * (mission §4)؛ اگر پردازش ناقص مانده باشد، وضعیت موفق نشان داده نمی‌شود.
 */
@Composable
private fun ReportPanel(
    task: TranscriptionOrchestrator.TaskState,
    onCopy: () -> Unit,
    onOpenTranscript: () -> Unit,
    onOpenExport: () -> Unit
) {
    val colors = avaColors()
    val complete = task.stats.piecesFailed == 0 && task.stats.coverage >= 0.99f
    PanelCard {
        SectionHeader("گزارش تبدیل صوت به متن")
        InfoRow("نام فایل", task.fileName ?: "—")
        InfoRow("مدت صوت", TimeUtils.formatDuration(task.durationMs))
        InfoRow("حجم فایل", TimeUtils.formatBytes(task.fileSizeBytes))
        InfoRow("فرمت", task.format?.displayName ?: "—")
        InfoRow("زبان", "فارسی (تشخیص آفلاین)")
        InfoRow("زمان شروع", TimeUtils.formatDateTime(task.startedAtMs))
        InfoRow("زمان پایان", TimeUtils.formatDateTime(task.completedAtMs))
        InfoRow("مدت واقعی تبدیل", "${task.inferenceMs / 1000f} ثانیه")
        InfoRow("تعداد واژه‌ها", "${task.stats.wordCount}")
        InfoRow("تعداد کاراکترها", "${task.stats.charCount}")
        InfoRow("قطعات پردازش‌شده", "${task.stats.piecesDone}")
        InfoRow("قطعات ناموفق", "${task.stats.piecesFailed}")
        InfoRow("پوشش زمانی صوت", "${(task.stats.coverage * 100).toInt()}٪")
        InfoRow(
            "وضعیت",
            if (complete) "تکمیل موفق" else "تکمیل نشده (${task.stats.piecesFailed} قطعه ناموفق، پوشش ${(task.stats.coverage * 100).toInt()}٪)"
        )
        if (task.transcriptPreview.isNotBlank()) {
            OutlinedTextField(
                value = task.transcriptPreview,
                onValueChange = { },
                readOnly = true,
                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                minLines = 4,
                maxLines = 10
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 10.dp)) {
            OutlinedButton(onClick = onCopy) {
                Icon(Icons.Rounded.ContentCopy, contentDescription = null)
                Text("کپی")
            }
            OutlinedButton(onClick = onOpenTranscript) {
                Icon(Icons.Rounded.Edit, contentDescription = null)
                Text("مشاهده و ویرایش")
            }
            OutlinedButton(onClick = onOpenExport) {
                Icon(Icons.Rounded.IosShare, contentDescription = null)
                Text("خروجی")
            }
        }
    }
}
