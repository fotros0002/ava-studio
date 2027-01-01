package com.ava.studio.feature.more

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.clickable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.ava.studio.core.designsystem.AvaHeader
import com.ava.studio.core.designsystem.EmptyState
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.avaColors
import com.ava.studio.domain.repository.RecordingRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class MoreViewModel @Inject constructor(
    repository: RecordingRepository
) : ViewModel() {
    val recordings: StateFlow<List<com.ava.studio.domain.model.Recording>> =
        repository.observeRecordings().stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
}

/** بیشتر — secondary destinations hub. */
@Composable
fun MoreScreen(
    viewModel: MoreViewModel = hiltViewModel(),
    onOpenPlayer: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenHelp: () -> Unit,
    onOpenAbout: () -> Unit,
    onOpenTranscription: () -> Unit,
    onOpenAccount: () -> Unit
) {
    val colors = avaColors()
    val recordings by viewModel.recordings.collectAsStateWithLifecycle()

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AvaHeader()
        Text(
            "دسترسی به بخش‌های بیشتر استودیو",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )

        if (recordings.isEmpty()) {
            EmptyState(
                icon = Icons.Rounded.GraphicEq,
                title = "پخش‌کننده خالی است",
                subtitle = "پس از اولین ضبط یا واردکردن فایل، اینجا پخش را باز کنید"
            )
        } else {
            MoreItem(
                icon = Icons.Rounded.GraphicEq,
                title = "پخش‌کننده حرفه‌ای",
                subtitle = "آخرین فایل: ${recordings.first().title}",
                onClick = { onOpenPlayer(recordings.first().id) }
            )
        }
        MoreItem(
            icon = Icons.Rounded.Subtitles,
            title = "تبدیل صوت به متن",
            subtitle = "رونویسی آفلاین فارسی با مدل کم‌حجم",
            onClick = onOpenTranscription
        )
        MoreItem(
            icon = Icons.Rounded.AccountCircle,
            title = "حساب کاربری",
            subtitle = "لایسنس، کیف اعتبار، اشتراک، دستگاه‌ها و حالت آفلاین",
            onClick = onOpenAccount
        )
        MoreItem(
            icon = Icons.Rounded.Settings,
            title = "تنظیمات",
            subtitle = "نمایش، ضبط، ذخیره‌سازی و حریم خصوصی",
            onClick = onOpenSettings
        )
        MoreItem(
            icon = Icons.Rounded.HelpOutline,
            title = "راهنما",
            subtitle = "راهنمای کامل فارسی و پرسش‌های متداول",
            onClick = onOpenHelp
        )
        MoreItem(
            icon = Icons.Rounded.Info,
            title = "درباره AVA",
            subtitle = "نسخه، توسعه‌دهنده و مجوزها",
            onClick = onOpenAbout
        )
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun MoreItem(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val colors = avaColors()
    PanelCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(icon, contentDescription = null, tint = colors.cyan, modifier = Modifier.height(26.dp))
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = colors.text)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = colors.muted)
            }
            Icon(Icons.Rounded.KeyboardArrowLeft, contentDescription = null, tint = colors.muted)
        }
    }
}
