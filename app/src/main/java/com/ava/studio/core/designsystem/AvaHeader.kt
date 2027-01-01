package com.ava.studio.core.designsystem

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.unit.dp
import com.ava.studio.R

/** Brand header: AVA waveform logo + studio name (matching the concept). */
@Composable
fun AvaHeader(modifier: Modifier = Modifier, compact: Boolean = false) {
    val colors = avaColors()
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Image(
            painter = androidx.compose.ui.res.painterResource(id = R.drawable.ic_launcher_foreground),
            contentDescription = "AVA",
            colorFilter = ColorFilter.tint(colors.cyan),
            modifier = Modifier
                .size(if (compact) 44.dp else 52.dp)
                .background(colors.panel2, RoundedCornerShape(14.dp))
                .padding(6.dp)
        )
        Column {
            Text(
                "AVA Studio",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.text
            )
            Text(
                "ضبط صدای شخصی",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted
            )
        }
        Spacer(Modifier.height(0.dp))
    }
}
