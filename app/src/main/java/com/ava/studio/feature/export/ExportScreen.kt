package com.ava.studio.feature.export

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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ava.studio.core.designsystem.AvaSwitchRow
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.avaColors
import com.ava.studio.domain.model.TranscriptExportFormat

/**
 * اشتراک‌گذاری و ذخیره — export/share screen (mockup screen «اشتراک‌گذاری
 * و ذخیره»): format chips TXT/MD/DOCX, SAF download, text/file/bundle share.
 */
@Composable
fun ExportScreen(
    transcriptId: String,
    viewModel: ExportViewModel = hiltViewModel(),
    onBack: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val colors = avaColors()
    val context = LocalContext.current

    LaunchedEffect(transcriptId) { viewModel.load(transcriptId) }

    // One launcher per MIME so SAF registers the correct type for each format
    val txtLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri -> uri?.let(viewModel::exportTo) }
    val mdLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/markdown")
    ) { uri -> uri?.let(viewModel::exportTo) }
    val docxLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument(
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
        )
    ) { uri -> uri?.let(viewModel::exportTo) }

    fun launchSave() {
        val transcript = state.transcript ?: return
        val fileName = com.ava.studio.core.export.TextExportBuilder.suggestedFileName(transcript, state.format)
        when (state.format) {
            TranscriptExportFormat.TXT -> txtLauncher.launch(fileName)
            TranscriptExportFormat.MD -> mdLauncher.launch(fileName)
            TranscriptExportFormat.DOCX -> docxLauncher.launch(fileName)
        }
    }

    // One-shot share intent consumption
    val shareIntent by viewModel.shareIntent.collectAsStateWithLifecycle()
    LaunchedEffect(shareIntent) {
        shareIntent?.let {
            runCatching { context.startActivity(android.content.Intent.createChooser(it, "اشتراک‌گذاری")) }
            viewModel.consumeShareIntent()
        }
    }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "بازگشت", tint = colors.text)
            }
            Text(
                "اشتراک‌گذاری و ذخیره",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.text
            )
        }

        when {
            state.loading -> CircularProgressIndicator()
            state.transcript == null -> Text(
                state.error ?: "یافت نشد",
                color = MaterialTheme.colorScheme.error
            )
            else -> {
                val transcript = state.transcript!!

                PanelCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Icon(Icons.Rounded.Description, contentDescription = null, tint = colors.blue)
                        Column {
                            Text(
                                "متن-جلسه.${state.format.extension}",
                                color = colors.text,
                                style = MaterialTheme.typography.titleMedium
                            )
                            Text(
                                "${transcript.displayText.length} کاراکتر • ${transcript.engine} ${transcript.engineVersion} • ${transcript.language}",
                                color = colors.muted,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }

                PanelCard {
                    Text("فرمت خروجی:", color = colors.text, style = MaterialTheme.typography.titleSmall)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 8.dp)
                    ) {
                        TranscriptExportFormat.entries.forEach { format ->
                            FilterChip(
                                selected = state.format == format,
                                onClick = { viewModel.setFormat(format) },
                                label = { Text(format.extension.uppercase()) }
                            )
                        }
                    }
                    Text(
                        when (state.format) {
                            TranscriptExportFormat.TXT -> "متن ساده UTF-8 با ترتیب RTL صحیح"
                            TranscriptExportFormat.MD -> "مارک‌داون معتبر با فراداده اختیاری"
                            TranscriptExportFormat.DOCX -> "سند OOXML با پاراگراف‌بندی RTL، سازگار با Word/LibreOffice"
                        },
                        color = colors.muted,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                    AvaSwitchRow(
                        label = "افزودن فراداده",
                        subtitle = "عنوان، تاریخ، موتور و مدت صوت در ابتدای فایل",
                        checked = state.includeMetadata,
                        onChange = viewModel::setIncludeMetadata
                    )
                }

                Button(
                    onClick = ::launchSave,
                    enabled = !state.busy,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null)
                    Text("دانلود فایل")
                }

                PanelCard {
                    Text("اشتراک‌گذاری:", color = colors.text, style = MaterialTheme.typography.titleSmall)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 8.dp).fillMaxWidth()
                    ) {
                        OutlinedButton(onClick = viewModel::shareText, enabled = !state.busy) {
                            Icon(Icons.Rounded.Share, contentDescription = null)
                            Text("متن")
                        }
                        OutlinedButton(onClick = viewModel::shareFile, enabled = !state.busy) {
                            Icon(Icons.Rounded.IosShare, contentDescription = null)
                            Text("فایل")
                        }
                        OutlinedButton(onClick = viewModel::shareBundle, enabled = !state.busy) {
                            Icon(Icons.Rounded.Description, contentDescription = null)
                            Text("صوت+متن")
                        }
                    }
                }

                state.message?.let {
                    Text(it, color = colors.cyan, style = MaterialTheme.typography.bodySmall)
                }
                state.error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}
