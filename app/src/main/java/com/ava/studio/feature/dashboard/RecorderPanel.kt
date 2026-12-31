package com.ava.studio.feature.dashboard

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ava.studio.core.common.TimeUtils
import com.ava.studio.core.designsystem.CircleIconButton
import com.ava.studio.core.designsystem.ConfirmDialog
import com.ava.studio.core.designsystem.InfoRow
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.RecordingOrb
import com.ava.studio.core.designsystem.SectionHeader
import com.ava.studio.core.designsystem.SpectrumBars
import com.ava.studio.core.designsystem.LiveWaveform
import com.ava.studio.core.designsystem.StaticWaveform
import com.ava.studio.core.designsystem.StatusDot
import com.ava.studio.core.designsystem.avaColors
import com.ava.studio.domain.model.RecordingState
import com.ava.studio.domain.model.StoppedRecording

/** The full recording studio panel: orb, spectrum, waveform, timer, controls. */
@Composable
fun RecorderPanel(
    viewModel: DashboardViewModel,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    /** وقتی کلید تبدیل زنده روشن است اما بستهها آماده نیستند، شروع ضبط پشت مرحلهٔ آمادهسازی است. */
    liveBlocked: Boolean = false
) {
    val colors = avaColors()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val level by viewModel.level.collectAsStateWithLifecycle()
    val bands by viewModel.bands.collectAsStateWithLifecycle()
    val livePeaks by viewModel.livePeaks.collectAsStateWithLifecycle()
    val liveSize by viewModel.liveSizeBytes.collectAsStateWithLifecycle()
    val bookmarks by viewModel.liveBookmarks.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val micName by viewModel.micName.collectAsStateWithLifecycle()
    val stopped by viewModel.lastStopped.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()

    var showCancelConfirm by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.RECORD_AUDIO] == true) {
            viewModel.startRecording()
        }
    }

    val recording = state is RecordingState.Recording
    val paused = state is RecordingState.Paused
    val active = recording || paused

    val startWithPermission = {
        val wants = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) wants.add(Manifest.permission.POST_NOTIFICATIONS)
        permissionLauncher.launch(wants.toTypedArray())
        Unit
    }

    Column(modifier = modifier.fillMaxWidth()) {
        // Status pill
        Row(
            Modifier.align(Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusDot(
                color = when {
                    recording -> colors.red
                    paused -> colors.gold
                    else -> colors.green
                },
                blink = recording
            )
            Text(
                text = when {
                    recording -> "در حال ضبط"
                    paused -> "ضبط متوقف شده"
                    else -> "آماده ضبط"
                },
                style = MaterialTheme.typography.titleSmall,
                color = colors.text
            )
        }

        Spacer(Modifier.height(if (large) 10.dp else 6.dp))

        RecordingOrb(
            state = state,
            level = level,
            size = if (large) 300.dp else 256.dp,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        ) {
            when {
                recording -> viewModel.pauseRecording()
                paused -> viewModel.resumeRecording()
                liveBlocked -> Unit // پشت مرحلهٔ آمادهسازی — پیام زیر گوی است
                else -> startWithPermission()
            }
        }

        Spacer(Modifier.height(10.dp))

        // Timer (HH:MM:SS)
        val elapsed = when (state) {
            is RecordingState.Recording -> (state as RecordingState.Recording).elapsedMs
            is RecordingState.Paused -> (state as RecordingState.Paused).elapsedMs
            else -> 0L
        }
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Text(
                text = TimeUtils.formatHms(elapsed),
                style = MaterialTheme.typography.displayMedium.copy(
                    textDirection = TextDirection.Ltr
                ),
                color = colors.text,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Text(
            text = when {
                recording -> "صدا در حال ضبط است"
                paused -> "ضبط موقتاً متوقف شده است"
                liveBlocked -> "برای ضبط با تبدیل زنده، ابتدا بستهٔ گفتار آماده شود (کارت زیر)"
                else -> "برای شروع ضبط لمس کنید"
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (liveBlocked && !active) colors.gold else colors.muted,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )

        Spacer(Modifier.height(18.dp))

        // Live spectrum panel
        PanelCard {
            SectionHeader(
                title = "نمای زنده صدا",
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusDot(if (recording) colors.red else colors.green, blink = recording)
                        Text("LIVE", style = MaterialTheme.typography.labelSmall,
                            color = if (recording) colors.red else colors.green)
                    }
                }
            )
            Spacer(Modifier.height(12.dp))
            SpectrumBars(
                bands = bands,
                active = recording,
                modifier = Modifier.fillMaxWidth().height(96.dp)
            )
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    listOf("60 Hz", "250 Hz", "1 kHz", "4 kHz", "16 kHz").forEach {
                        Text(it, style = MaterialTheme.typography.labelSmall, color = colors.muted)
                    }
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Live waveform panel
        PanelCard {
            SectionHeader(title = "نمای موج صدا")
            Spacer(Modifier.height(12.dp))
            LiveWaveform(
                peaks = livePeaks,
                active = recording,
                modifier = Modifier.fillMaxWidth().height(84.dp)
            )
        }

        Spacer(Modifier.height(16.dp))

        // Controls
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            CircleIconButton(
                icon = Icons.Rounded.Flag,
                contentDescription = "ثبت نشانک",
                enabled = active,
                tint = if (bookmarks.isNotEmpty()) colors.cyan else colors.text
            ) { viewModel.addBookmark() }

            Spacer(Modifier.width(20.dp))

            val primaryColor = when {
                recording -> colors.gold
                paused -> colors.blue
                else -> colors.blue
            }
            Box(
                Modifier
                    .size(76.dp)
                    .background(
                        color = if (active) primaryColor else colors.panel2,
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                IconButton(onClick = {
                    when {
                        recording -> viewModel.pauseRecording()
                        paused -> viewModel.resumeRecording()
                        liveBlocked -> Unit
                        else -> startWithPermission()
                    }
                }) {
                    Icon(
                        imageVector = when {
                            recording -> Icons.Rounded.Pause
                            paused -> Icons.Rounded.PlayArrow
                            else -> Icons.Rounded.Mic
                        },
                        contentDescription = when {
                            recording -> "مکث"
                            paused -> "ادامه"
                            else -> "شروع ضبط"
                        },
                        tint = if (active) Color.White else colors.cyan,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }

            Spacer(Modifier.width(20.dp))

            CircleIconButton(
                icon = Icons.Rounded.Stop,
                contentDescription = "توقف و ذخیره",
                enabled = active,
                tint = if (active) colors.red else colors.muted
            ) { viewModel.stopRecording() }
        }

        AnimatedVisibility(visible = active) {
            TextButton(
                onClick = { showCancelConfirm = true },
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Icon(Icons.Rounded.Close, contentDescription = null,
                    tint = colors.muted, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("لغو ضبط", color = colors.muted,
                    style = MaterialTheme.typography.labelLarge)
            }
        }

        Spacer(Modifier.height(10.dp))

        // Session meta
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
        ) {
            MetaChip("${settings.format.displayName} • ${settings.bitrate.displayName}")
            MetaChip(micName)
            if (active) MetaChip("حجم: ${TimeUtils.formatBytes(liveSize)}")
            if (bookmarks.isNotEmpty()) MetaChip("نشانک: ${bookmarks.size}")
        }
    }

    if (showCancelConfirm) {
        ConfirmDialog(
            title = "لغو ضبط؟",
            message = "کل ضبط فعلی حذف می‌شود و قابل بازیابی نیست.",
            confirmLabel = "لغو و حذف",
            destructive = true,
            onConfirm = {
                showCancelConfirm = false
                viewModel.cancelRecording()
            },
            onDismiss = { showCancelConfirm = false }
        )
    }

    stopped?.let { SavePreviewDialog(viewModel, it) }

    error?.let { message ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissError() },
            containerColor = colors.panel,
            title = { Text("خطا", color = colors.text) },
            text = { Text(message, color = colors.muted) },
            confirmButton = {
                TextButton(onClick = { viewModel.dismissError() }) {
                    Text("متوجه شدم", color = colors.blue)
                }
            }
        )
    }
}

@Composable
fun MetaChip(text: String) {
    val colors = avaColors()
    Box(
        Modifier
            .background(colors.panel2, MaterialTheme.shapes.small)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(text, style = MaterialTheme.typography.labelMedium, color = colors.muted)
    }
}

/** Post-stop preview: play the real encoded file, name it, then save or discard.
 *
 *  P0-C of Issue #7: the previous layout put two full buttons in the
 *  `confirmButton` slot and two more in the `dismissButton` slot — Material3
 *  renders both slots on ONE horizontal row, so the actions collided and
 *  overlapped on real devices. All actions now live in the content column as
 *  full-width stacked buttons with a clear hierarchy:
 *    1. پخش preview controls
 *    2. «ذخیره در آرشیو» — primary
 *    3. «تبدیل به متن» — secondary
 *    4. «ضبط مجدد» / «حذف» — equal-weight destructive pair
 *  The content scrolls so the dialog stays usable with large font scales and
 *  on small screens; no button can overlap another at any width.
 */
@Composable
private fun SavePreviewDialog(viewModel: DashboardViewModel, stopped: StoppedRecording) {
    SavePreviewDialogShell(
        stopped = stopped,
        onPlay = { viewModel.playPreview(stopped.tempPath) },
        onStopPlay = viewModel::stopPreview,
        onSave = {
            viewModel.stopPreview()
            viewModel.saveRecording(it)
        },
        onTranscribe = {
            viewModel.stopPreview()
            viewModel.saveAndTranscribe(it)
        },
        onRedo = {
            viewModel.stopPreview()
            viewModel.discardRecording()
            viewModel.startRecording()
        },
        onDelete = {
            viewModel.stopPreview()
            viewModel.discardRecording()
        }
    )
}

/** Stateless preview-save dialog; testable without a ViewModel (P0-C regression test). */
@Composable
internal fun SavePreviewDialogShell(
    stopped: StoppedRecording,
    onPlay: () -> Unit,
    onStopPlay: () -> Unit,
    onSave: (String) -> Unit,
    onTranscribe: (String) -> Unit,
    onRedo: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = avaColors()
    var title by remember { mutableStateOf(stopped.suggestedTitle) }

    AlertDialog(
        onDismissRequest = { },
        containerColor = colors.panel,
        titleContentColor = colors.text,
        textContentColor = colors.muted,
        title = { Text("پیش‌نمایش و ذخیره") },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                StaticWaveform(
                    peaks = stopped.peaks,
                    modifier = Modifier.fillMaxWidth().height(56.dp)
                )
                InfoRow("مدت زمان", TimeUtils.formatHms(stopped.durationMs))
                InfoRow("حجم", TimeUtils.formatBytes(stopped.fileSize))
                InfoRow(
                    "فرمت",
                    "${stopped.format.displayName} • ${stopped.bitrateKbps} kbps • ${stopped.sampleRateHz / 1000.0} kHz"
                )
                if (stopped.bookmarks.isNotEmpty()) {
                    InfoRow("نشانک‌ها", "${stopped.bookmarks.size} عدد")
                }
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("نام فایل") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                // Preview playback row
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onPlay,
                        colors = ButtonDefaults.buttonColors(containerColor = colors.blue)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null,
                            modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("پخش")
                    }
                    OutlinedButton(onClick = onStopPlay) {
                        Text("توقف پخش")
                    }
                }
                // Primary action — full width, on its own line
                Button(
                    onClick = { onSave(title.trim().ifBlank { stopped.suggestedTitle }) },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.green, contentColor = Color.White
                    ),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("ذخیره در آرشیو")
                }
                // Secondary action — full width
                OutlinedButton(
                    onClick = { onTranscribe(title.trim().ifBlank { stopped.suggestedTitle }) },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = colors.blue),
                    modifier = Modifier.fillMaxWidth().height(48.dp)
                ) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("تبدیل به متن")
                }
                // Destructive pair — equal weights can never overlap
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onRedo,
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Text("ضبط مجدد", color = colors.text, maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onDelete,
                        modifier = Modifier.weight(1f).height(44.dp)
                    ) {
                        Icon(Icons.Rounded.Delete, contentDescription = null,
                            tint = colors.red, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("حذف", color = colors.red, maxLines = 1)
                    }
                }
            }
        },
        confirmButton = { }
    )
}
