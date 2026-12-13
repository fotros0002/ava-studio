package com.ava.studio.core.designsystem

import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

/** Signature studio panel used across all screens. */
@Composable
fun PanelCard(
    modifier: Modifier = Modifier,
    contentPadding: androidx.compose.foundation.layout.PaddingValues =
        androidx.compose.foundation.layout.PaddingValues(18.dp),
    content: @Composable () -> Unit
) {
    val colors = avaColors()
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = colors.panel),
        border = BorderStroke(1.dp, colors.outline),
        elevation = CardDefaults.cardElevation(defaultElevation = 6.dp)
    ) {
        Column(Modifier.padding(contentPadding)) { content() }
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = avaColors().text)
        trailing?.invoke()
    }
}

@Composable
fun StatusDot(color: Color, modifier: Modifier = Modifier, blink: Boolean = false) {
    val alpha = if (blink) {
        val transition = androidx.compose.animation.core.rememberInfiniteTransition(label = "dot")
        val v by transition.animateFloat(
            initialValue = 1f, targetValue = 0.3f,
            animationSpec = androidx.compose.animation.core.infiniteRepeatable(
                androidx.compose.animation.core.tween(600)
            ), label = "blink"
        )
        v
    } else 1f
    androidx.compose.foundation.Canvas(modifier.size(10.dp)) {
        drawCircle(color = color.copy(alpha = alpha))
    }
}

@Composable
fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    accent: Color? = null
) {
    val colors = avaColors()
    Card(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.cardColors(containerColor = colors.panel2),
        border = BorderStroke(1.dp, colors.outline)
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(label, style = MaterialTheme.typography.labelMedium, color = colors.muted)
            Spacer(Modifier.height(4.dp))
            Text(
                value,
                style = MaterialTheme.typography.titleLarge,
                color = accent ?: colors.text
            )
        }
    }
}

@Composable
fun InfoRow(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = avaColors()
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        Spacer(Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.titleSmall, color = colors.text)
    }
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier
) {
    val colors = avaColors()
    Column(
        modifier = modifier.fillMaxWidth().padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, contentDescription = null, tint = colors.muted, modifier = Modifier.size(52.dp))
        Spacer(Modifier.height(14.dp))
        Text(title, style = MaterialTheme.typography.titleMedium, color = colors.text,
            textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.muted,
            textAlign = TextAlign.Center)
    }
}

@Composable
fun ConfirmDialog(
    title: String,
    message: String,
    confirmLabel: String = "تأیید",
    cancelLabel: String = "انصراف",
    destructive: Boolean = false,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = avaColors()
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.panel,
        titleContentColor = colors.text,
        textContentColor = colors.muted,
        title = { Text(title) },
        text = { Text(message) },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (destructive) colors.red else colors.blue,
                    contentColor = Color.White
                )
            ) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(cancelLabel, color = colors.muted)
            }
        }
    )
}

@Composable
fun TextInputDialog(
    title: String,
    label: String,
    initial: String,
    confirmLabel: String = "ذخیره",
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = avaColors()
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.panel,
        titleContentColor = colors.text,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            Button(onClick = { onConfirm(value) }) { Text(confirmLabel) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("انصراف", color = colors.muted) }
        }
    )
}

@Composable
fun AvaSwitchRow(
    label: String,
    subtitle: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit
) {
    val colors = avaColors()
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleSmall,
                color = if (enabled) colors.text else colors.muted)
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.muted)
            }
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedTrackColor = colors.blue,
                checkedThumbColor = Color.White
            )
        )
    }
}

@Composable
fun CircleIconButton(
    icon: ImageVector,
    contentDescription: String,
    modifier: Modifier = Modifier,
    tint: Color? = null,
    container: Color? = null,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val colors = avaColors()
    androidx.compose.material3.IconButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier
            .size(54.dp)
            .background(
                color = container ?: colors.panel2,
                shape = CircleShape
            )
    ) {
        Icon(
            icon,
            contentDescription = contentDescription,
            tint = tint ?: colors.text,
            modifier = Modifier.size(24.dp)
        )
    }
}

/**
 * The transport controls of the recorder — stateless and Compose-testable.
 *
 * Redesign 2026-12-14 (reference-UI task, bug #1): the row matches the
 * reference art exactly:
 *
 *   Ready      -> [نشانک] [big blue RECORD — شروع ضبط] [تنظیمات]
 *   Recording  -> [نشانک] [big yellow PAUSE — مکث]    [توقف ضبط و ذخیره]
 *   Paused     -> [نشانک] [big gold PLAY — ادامه ضبط] [توقف ضبط و ذخیره]
 *
 * The center button is the primary control (start/pause/resume); stopping is
 * a dedicated right-side button so it can never be confused with pausing.
 * Everything is locked while the engine is in PREPARING or STOPPING (the
 * machine guarantees no double runs).
 */
@Composable
fun RecorderControls(
    state: com.ava.studio.domain.model.RecordingState,
    hasBookmarks: Boolean,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onBookmark: () -> Unit,
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = avaColors()
    val recording = state is com.ava.studio.domain.model.RecordingState.Recording
    val paused = state is com.ava.studio.domain.model.RecordingState.Paused
    val busy = state is com.ava.studio.domain.model.RecordingState.Preparing ||
        state is com.ava.studio.domain.model.RecordingState.Stopping
    val active = recording || paused

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.Center
    ) {
        // LEFT — bookmark marker
        LabeledCircleControl(
            icon = Icons.Rounded.Flag,
            label = "نشانک",
            contentDescription = "ثبت نشانک",
            enabled = active,
            container = colors.panel2,
            tint = if (hasBookmarks) colors.cyan else colors.text
        ) { onBookmark() }

        Spacer(Modifier.width(20.dp))

        // CENTER — the PRIMARY control: start / pause / resume
        val stopping = state is com.ava.studio.domain.model.RecordingState.Stopping
        val centerContainer = when {
            recording -> Color(0xFFFFB020) // reference: yellow/orange pause
            paused -> colors.gold
            stopping -> colors.gold
            else -> colors.blue
        }
        val centerIcon = when {
            paused -> Icons.Rounded.PlayArrow
            active || stopping -> Icons.Rounded.Pause
            else -> Icons.Rounded.Mic
        }
        val centerDesc = when {
            paused -> "ادامه ضبط"
            active || stopping -> "مکث"
            else -> "شروع ضبط"
        }
        val centerLabel = when {
            paused -> "ادامه"
            active || stopping -> "مکث"
            else -> "ضبط"
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .background(
                        brush = androidx.compose.ui.graphics.Brush.radialGradient(
                            listOf(centerContainer, centerContainer.copy(alpha = 0.82f))
                        ),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.material3.IconButton(
                    onClick = {
                        when {
                            recording -> onPause()
                            paused -> onResume()
                            else -> onStart()
                        }
                    },
                    enabled = !busy
                ) {
                    Icon(
                        imageVector = centerIcon,
                        contentDescription = centerDesc,
                        tint = Color.White,
                        modifier = Modifier.size(40.dp)
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(centerLabel, style = MaterialTheme.typography.labelMedium, color = colors.text)
        }

        Spacer(Modifier.width(20.dp))

        // RIGHT — settings when idle, stop & save while active
        if (active || stopping) {
            LabeledCircleControl(
                icon = Icons.Rounded.Stop,
                label = "توقف",
                contentDescription = "توقف ضبط و ذخیره",
                enabled = !busy,
                container = colors.panel2,
                tint = colors.red
            ) { onStop() }
        } else {
            LabeledCircleControl(
                icon = Icons.Rounded.Settings,
                label = "تنظیمات",
                contentDescription = "تنظیمات",
                enabled = !busy,
                container = colors.panel2,
                tint = colors.text
            ) { onOpenSettings() }
        }
    }
}

/** A circular control with the small label underneath (reference art). */
@Composable
fun LabeledCircleControl(
    icon: ImageVector,
    label: String,
    contentDescription: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    container: Color? = null,
    tint: Color? = null,
    size: androidx.compose.ui.unit.Dp = 54.dp,
    onClick: () -> Unit
) {
    val colors = avaColors()
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        androidx.compose.material3.IconButton(
            onClick = onClick,
            enabled = enabled,
            modifier = modifier
                .size(size)
                .background(
                    color = container ?: colors.panel2,
                    shape = CircleShape
                )
        ) {
            Icon(
                icon,
                contentDescription = contentDescription,
                tint = tint ?: colors.text,
                modifier = Modifier.size(if (size >= 60.dp) 26.dp else 22.dp)
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            label,
            style = MaterialTheme.typography.labelMedium,
            color = if (enabled) colors.text else colors.muted
        )
    }
}
