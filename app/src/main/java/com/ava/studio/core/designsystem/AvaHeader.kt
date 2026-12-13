package com.ava.studio.core.designsystem

import androidx.compose.foundation.Image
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.dp
import com.ava.studio.R
import com.ava.studio.domain.model.ThemeMode

/**
 * Redesign 2026-12-14 — header exactly per the reference art:
 * hamburger menu (start) · AVA Studio / Voice Recorder logo (center) ·
 * theme toggle + language pill (end).
 *
 * [themeMode]/[onToggleTheme]/[onMenuClick] are optional so the secondary
 * screens (More hub) keep using the plain logo-only header.
 *
 * Language: the app ships Persian-first; the pill shows the active language.
 * English is listed but disabled this round (hardcoded Persian strings — full
 * i18n is out of scope; tracked in the redesign report).
 */
@Composable
fun AvaHeader(
    modifier: Modifier = Modifier,
    compact: Boolean = false,
    themeMode: ThemeMode? = null,
    onToggleTheme: (() -> Unit)? = null,
    onMenuClick: (() -> Unit)? = null
) {
    val colors = avaColors()
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // START — hamburger menu
        if (onMenuClick != null) {
            IconButton(onClick = onMenuClick) {
                Icon(Icons.Rounded.Menu, contentDescription = "منو", tint = colors.text)
            }
        } else {
            Spacer(Modifier.size(6.dp))
        }

        // CENTER — logo + titles (weight keeps it visually centered)
        Row(
            Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Image(
                painter = androidx.compose.ui.res.painterResource(id = R.drawable.ic_launcher_foreground),
                contentDescription = "AVA",
                colorFilter = ColorFilter.tint(colors.cyan),
                modifier = Modifier
                    .size(if (compact) 40.dp else 46.dp)
                    .background(colors.panel2, RoundedCornerShape(14.dp))
                    .padding(5.dp)
            )
            Spacer(Modifier.size(8.dp))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "AVA Studio",
                    style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                    color = colors.text
                )
                Text(
                    "Voice Recorder",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted
                )
            }
        }

        // END — theme toggle + language pill
        if (themeMode != null && onToggleTheme != null) {
            IconButton(onClick = onToggleTheme) {
                Icon(
                    imageVector = when (themeMode) {
                        ThemeMode.DARK -> Icons.Rounded.LightMode
                        else -> Icons.Rounded.DarkMode
                    },
                    contentDescription = when (themeMode) {
                        ThemeMode.DARK -> "حالت روشن"
                        else -> "حالت تاریک"
                    },
                    tint = colors.gold,
                    modifier = Modifier.size(24.dp)
                )
            }
            LanguagePill()
        } else {
            Spacer(Modifier.size(6.dp))
        }
    }
}

/** Language selector pill (globe + FA). Persian active; English placeholder. */
@Composable
private fun LanguagePill() {
    val colors = avaColors()
    var expanded by remember { mutableStateOf(false) }
    Box {
        androidx.compose.material3.Surface(
            onClick = { expanded = true },
            shape = RoundedCornerShape(18.dp),
            color = colors.panel2,
            contentColor = colors.text
        ) {
            Row(
                Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    Icons.Rounded.Language,
                    contentDescription = "زبان",
                    tint = colors.blue,
                    modifier = Modifier.size(18.dp)
                )
                Text("FA", style = MaterialTheme.typography.labelLarge, color = colors.text)
            }
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("فارسی — فعال", color = colors.text) },
                onClick = { expanded = false }
            )
            DropdownMenuItem(
                text = { Text("English — به‌زودی", color = colors.muted) },
                enabled = false,
                onClick = {}
            )
        }
    }
}
