package com.ava.studio.feature.dashboard

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ava.studio.core.common.TimeUtils
import com.ava.studio.core.designsystem.AvaHeader
import com.ava.studio.core.designsystem.ConfirmDialog
import com.ava.studio.core.designsystem.DecorativeWave
import com.ava.studio.core.designsystem.EmptyState
import com.ava.studio.core.designsystem.InfoRow
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.RecorderControls
import com.ava.studio.core.designsystem.RecordingOrb
import com.ava.studio.core.designsystem.SpectrumBars
import com.ava.studio.core.designsystem.StaticWaveform
import com.ava.studio.core.designsystem.StatusDot
import com.ava.studio.core.designsystem.VerticalLevelMeter
import com.ava.studio.core.designsystem.avaColors
import com.ava.studio.domain.model.Recording
import com.ava.studio.domain.model.RecordingState
import com.ava.studio.domain.model.StoppedRecording
import kotlin.math.roundToInt

/**
 * ضبط — the main studio screen, rebuilt 2026-12-14 to match the reference art
 * exactly (both states):
 *
 *  Ready      : badge «آماده ضبط» + blue mic orb + side cards (input level /
 *               format) + 00:00:00 timer + decorative wave + labeled controls
 *               (نشانک / ضبط / تنظیمات) + Recent Recordings (3 items + See All).
 *  Recording  : badge «در حال ضبط» + radial live rings around the orb + big
 *               white timer + reactive bar visualizer + labeled controls
 *               (نشانک / مکث / توقف) + last-recording card.
 *
 * Bug #1 contract: the big blue center (orb or transport button) STARTS the
 * recording with one tap; the yellow center button PAUSES; the dedicated توقف
 * button STOPS & SAVES. The bottom-nav record entry is no longer the only way
 * to start.
 */
@Composable
fun RecordScreen(
    viewModel: DashboardViewModel = hiltViewModel(),
    onOpenPlayer: (String) -> Unit,
    onOpenEditor: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenFiles: () -> Unit,
    onOpenMore: () -> Unit
) {
    val colors = avaColors()
    val context = androidx.compose.ui.platform.LocalContext.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val level by viewModel.level.collectAsStateWithLifecycle()
    val bands by viewModel.bands.collectAsStateWithLifecycle()
    val bookmarks by viewModel.liveBookmarks.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val stopped by viewModel.lastStopped.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val inlineId by viewModel.inlinePlayingId.collectAsStateWithLifecycle()
    val inlinePlaying by viewModel.inlineIsPlaying.collectAsStateWithLifecycle()

    var showCancelConfirm by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<Recording?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        if (grants[Manifest.permission.RECORD_AUDIO] == true) {
            viewModel.startRecording()
        } else {
            // A silent denial must never leave the user tapping a dead button.
            android.widget.Toast.makeText(
                context,
                "برای ضبط صدا، اجازهٔ دسترسی به میکروفون لازم است",
                android.widget.Toast.LENGTH_LONG
            ).show()
        }
    }

    val startWithPermission = {
        val wants = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) wants.add(Manifest.permission.POST_NOTIFICATIONS)
        permissionLauncher.launch(wants.toTypedArray())
        Unit
    }

    val recording = state is RecordingState.Recording
    val paused = state is RecordingState.Paused
    val busy = state is RecordingState.Preparing || state is RecordingState.Stopping
    val active = recording || paused

    val elapsed = when (state) {
        is RecordingState.Recording -> (state as RecordingState.Recording).elapsedMs
        is RecordingState.Paused -> (state as RecordingState.Paused).elapsedMs
        is RecordingState.Stopping -> (state as RecordingState.Stopping).elapsedMs
        else -> 0L
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ---- header: menu · logo · theme + language ----
        AvaHeader(
            themeMode = themeMode,
            onToggleTheme = viewModel::cycleTheme,
            onMenuClick = onOpenMore
        )

        // ---- status badge ----
        StatusBadge(
            recording = recording,
            paused = paused,
            busy = busy,
            state = state,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )

        // ---- side cards + central mic orb (radial live waveform) ----
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            SideCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.Mic,
                primary = "${(level.coerceIn(0f, 1f) * 100).roundToInt()}%",
                secondary = null,
                meter = { VerticalLevelMeter(level = level) }
            )
            RecordingOrb(
                state = state,
                level = level,
                size = 208.dp,
                modifier = Modifier
            ) {
                // Bug #1: the big blue mic IS the primary control —
                // idle tap = start, recording tap = pause, paused tap = resume.
                if (busy) return@RecordingOrb
                when {
                    recording -> viewModel.pauseRecording()
                    paused -> viewModel.resumeRecording()
                    else -> startWithPermission()
                }
            }
            SideCard(
                modifier = Modifier.weight(1f),
                icon = Icons.Rounded.GraphicEq,
                primary = settings.format.displayName,
                secondary = settings.bitrate.displayName
            )
        }

        // ---- timer ----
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

        // ---- hint / caption ----
        Text(
            text = when {
                recording -> "ضبط صدا با کیفیت بالا و حجم کم"
                paused -> "ضبط متوقف است؛ ادامه بدهید یا با «توقف» پایان دهید"
                state is RecordingState.Preparing -> "در حال آماده‌سازی میکروفون…"
                state is RecordingState.Stopping -> "در حال نهایی‌کردن فایل صوتی…"
                else -> "برای شروع ضبط لمس کنید"
            },
            style = MaterialTheme.typography.bodySmall,
            color = colors.muted,
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center
        )

        // ---- visualizer: reactive bars while recording, decorative wave when idle ----
        if (active || busy) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = colors.panel2,
                modifier = Modifier.fillMaxWidth()
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    SpectrumBars(
                        bands = bands,
                        active = recording,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .height(64.dp)
                    )
                }
            }
        } else {
            DecorativeWave(
                modifier = Modifier.fillMaxWidth().height(84.dp),
                dark = colors.isDark
            )
        }

        // ---- transport controls (reference layout) ----
        RecorderControls(
            state = state,
            hasBookmarks = bookmarks.isNotEmpty(),
            onStart = { startWithPermission() },
            onPause = viewModel::pauseRecording,
            onResume = viewModel::resumeRecording,
            onStop = viewModel::stopRecording,
            onBookmark = viewModel::addBookmark,
            onOpenSettings = onOpenSettings
        )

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

        AnimatedVisibility(visible = busy) {
            Row(
                Modifier.align(Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                androidx.compose.material3.CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = colors.gold
                )
                Text(
                    if (state is RecordingState.Preparing) "در حال آماده‌سازی ضبط…"
                    else "در حال نهایی‌کردن فایل، چند لحظه صبر کنید…",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.muted
                )
            }
        }

        // ---- Recent Recordings (max 3 + See All — bug #3) ----
        PanelCard {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "آخرین ضبط‌ها",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.text,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onOpenFiles) {
                    Text("مشاهده همه ←", color = colors.blue,
                        style = MaterialTheme.typography.labelLarge)
                }
            }
            Spacer(Modifier.height(4.dp))
            if (recordings.isEmpty()) {
                EmptyState(
                    icon = Icons.Rounded.MusicNote,
                    title = "هنوز فایلی ضبط نشده است",
                    subtitle = "اولین ضبط خود را با دکمه ضبط ثبت کنید"
                )
            } else {
                recordings.take(3).forEach { rec ->
                    RecentRecordingRow(
                        recording = rec,
                        inlineActive = inlineId == rec.id,
                        inlinePlaying = inlinePlaying,
                        onToggleInline = { viewModel.toggleInline(rec) },
                        onOpenPlayer = {
                            // Inline preview must yield before the detail page takes over.
                            viewModel.stopInline()
                            onOpenPlayer(rec.id)
                        },
                        onOpenEditor = { onOpenEditor(rec.id) },
                        onDelete = { deleteTarget = rec }
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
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

    deleteTarget?.let { rec ->
        ConfirmDialog(
            title = "حذف فایل",
            message = "«${rec.title}» برای همیشه حذف می‌شود.",
            confirmLabel = "حذف",
            destructive = true,
            onConfirm = {
                viewModel.deleteRecording(rec.id)
                deleteTarget = null
            },
            onDismiss = { deleteTarget = null }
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

/** Status pill above the microphone (green ready / red recording / gold paused). */
@Composable
private fun StatusBadge(
    recording: Boolean,
    paused: Boolean,
    busy: Boolean,
    state: RecordingState,
    modifier: Modifier = Modifier
) {
    val colors = avaColors()
    val (dot, label, tint) = when {
        recording -> Triple(false, "در حال ضبط", colors.red)
        paused -> Triple(false, "ضبط متوقف شده", colors.gold)
        state is RecordingState.Preparing -> Triple(false, "در حال آماده‌سازی…", colors.gold)
        state is RecordingState.Stopping -> Triple(false, "در حال پایان ضبط…", colors.gold)
        else -> Triple(false, "آماده ضبط", colors.green)
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = colors.panel,
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.outline)
    ) {
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatusDot(color = tint, blink = recording)
            Text(label, style = MaterialTheme.typography.labelLarge, color = colors.text)
        }
    }
}

/** Side card flanking the orb: input level (with meter) or format/bitrate. */
@Composable
private fun SideCard(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    primary: String,
    secondary: String?,
    meter: (@Composable () -> Unit)? = null
) {
    val colors = avaColors()
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = colors.panel,
        border = androidx.compose.foundation.BorderStroke(1.dp, colors.outline)
    ) {
        Column(
            Modifier.padding(vertical = 12.dp).fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(icon, contentDescription = null, tint = colors.blue, modifier = Modifier.size(22.dp))
            Text(
                primary,
                style = MaterialTheme.typography.titleMedium,
                color = colors.text,
                maxLines = 1
            )
            if (secondary != null) {
                Text(secondary, style = MaterialTheme.typography.labelSmall, color = colors.muted)
            }
            if (meter != null) meter()
        }
    }
}

/**
 * One row of "آخرین ضبط‌ها" — bug #4 contract:
 *  · Play circle  -> inline play/pause in place (no navigation);
 *  · title/waveform -> player detail page, which auto-plays (no second tap);
 *  · three-dot menu -> پخش / صفحه پخش / ویرایش صوت / حذف.
 */
@Composable
private fun RecentRecordingRow(
    recording: Recording,
    inlineActive: Boolean,
    inlinePlaying: Boolean,
    onToggleInline: () -> Unit,
    onOpenPlayer: () -> Unit,
    onOpenEditor: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = avaColors()
    var menuOpen by remember { mutableStateOf(false) }
    val openDetail = { onOpenPlayer() }

    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Note icon in tinted circle
        Box(
            Modifier
                .size(44.dp)
                .background(colors.panel2, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = colors.blue,
                modifier = Modifier.size(24.dp)
            )
        }

        // Title + meta — tap opens the detail page (auto-play there)
        Column(
            Modifier
                .weight(1f)
                .clickable(onClick = openDetail)
        ) {
            Text(
                recording.title,
                style = MaterialTheme.typography.titleSmall,
                color = colors.text,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                "${TimeUtils.relativeDayLabel(recording.createdAt)} • " +
                    "${TimeUtils.formatBytes(recording.fileSize)} • " +
                    TimeUtils.formatDuration(recording.durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                maxLines = 1
            )
        }

        // Inline play/pause (bug #4: play in place)
        IconButton(
            onClick = onToggleInline,
            modifier = Modifier
                .size(40.dp)
                .background(
                    if (inlineActive) colors.blue else colors.panel2,
                    CircleShape
                )
        ) {
            Icon(
                if (inlineActive && inlinePlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                contentDescription = if (inlineActive && inlinePlaying) "مکث پخش" else "پخش همان‌جا",
                tint = if (inlineActive) Color.White else colors.blue,
                modifier = Modifier.size(22.dp)
            )
        }

        // Three-dot menu
        Box {
            IconButton(onClick = { menuOpen = true }) {
                Icon(Icons.Rounded.MoreVert, contentDescription = "گزینه‌های بیشتر",
                    tint = colors.muted)
            }
            DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                DropdownMenuItem(
                    text = { Text("پخش", color = colors.text) },
                    onClick = { menuOpen = false; onToggleInline() }
                )
                DropdownMenuItem(
                    text = { Text("صفحه پخش", color = colors.text) },
                    onClick = { menuOpen = false; openDetail() }
                )
                DropdownMenuItem(
                    text = { Text("ویرایش صوت", color = colors.text) },
                    leadingIcon = { Icon(Icons.Rounded.ContentCut, null, tint = colors.muted,
                        modifier = Modifier.size(18.dp)) },
                    onClick = { menuOpen = false; onOpenEditor() }
                )
                DropdownMenuItem(
                    text = { Text("حذف", color = colors.red) },
                    leadingIcon = { Icon(Icons.Rounded.Delete, null, tint = colors.red,
                        modifier = Modifier.size(18.dp)) },
                    onClick = { menuOpen = false; onDelete() }
                )
            }
        }
    }
}

/** Post-stop preview: play the real encoded file, name it, then save or discard. */
@Composable
private fun SavePreviewDialog(viewModel: DashboardViewModel, stopped: StoppedRecording) {
    val colors = avaColors()
    var title by remember { mutableStateOf(stopped.suggestedTitle) }

    AlertDialog(
        onDismissRequest = { },
        containerColor = colors.panel,
        titleContentColor = colors.text,
        textContentColor = colors.muted,
        title = { Text("پیش‌نمایش و ذخیره") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { viewModel.playPreview(stopped.tempPath) },
                        colors = ButtonDefaults.buttonColors(containerColor = colors.blue)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null,
                            modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("پخش")
                    }
                    OutlinedButton(onClick = { viewModel.stopPreview() }) {
                        Text("توقف پخش")
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    viewModel.stopPreview()
                    viewModel.saveRecording(title)
                },
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.green, contentColor = Color.White
                )
            ) {
                Icon(Icons.Rounded.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("ذخیره در آرشیو")
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    viewModel.stopPreview()
                    viewModel.discardRecording()
                    viewModel.startRecording()
                }) {
                    Text("ضبط مجدد")
                }
                TextButton(onClick = {
                    viewModel.stopPreview()
                    viewModel.discardRecording()
                }) {
                    Text("حذف", color = colors.red)
                }
            }
        }
    )
}
