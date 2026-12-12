package com.ava.studio.feature.about

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ava.studio.BuildConfig
import com.ava.studio.R
import com.ava.studio.core.designsystem.InfoRow
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.SectionHeader
import com.ava.studio.core.designsystem.avaColors

@Composable
fun AboutScreen(onBack: () -> Unit) {
    val colors = avaColors()
    val context = LocalContext.current

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "بازگشت", tint = colors.text)
            }
            Text("درباره AVA", style = MaterialTheme.typography.headlineSmall, color = colors.text)
        }

        Spacer(Modifier.height(6.dp))
        Image(
            painter = androidx.compose.ui.res.painterResource(id = R.drawable.ic_launcher_foreground),
            contentDescription = "AVA",
            colorFilter = ColorFilter.tint(colors.cyan),
            modifier = Modifier
                .size(92.dp)
                .padding(8.dp)
                .background(colors.panel2, RoundedCornerShape(22.dp))
        )
        Text("AVA Studio", style = MaterialTheme.typography.headlineLarge, color = colors.text)
        Text(
            "Advanced Voice & Audio Studio",
            style = MaterialTheme.typography.bodyMedium, color = colors.muted
        )
        Text(
            "نسخه ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
            style = MaterialTheme.typography.labelMedium, color = colors.cyan
        )

        PanelCard {
            SectionHeader("توضیحات")
            Text(
                "AVA یک استودیوی صوتی Native اندرویدی است: ضبط واقعی با AudioRecord، خروجی MP3 واقعی با موتور LAME، آرشیو پایدار، پخش‌کننده حرفه‌ای Media3 و ویرایشگر صوت روی PCM. طراحی بر اساس زبان فارسی و RTL کامل است و برنامه کاملاً آفلاین کار می‌کند.",
                style = MaterialTheme.typography.bodyMedium, color = colors.muted
            )
        }

        PanelCard {
            SectionHeader("قابلیت‌ها")
            listOf(
                "ضبط با حلقه‌های واکنشی و Spectrum/Waveform زنده (FFT واقعی)",
                "مکث/ادامه، ضبط پس‌زمینه با Foreground Service و کنترل از اعلان",
                "خروجی MP3 (128/192/320) با LAME + WAV و M4A",
                "آرشیو با جست‌وجو، فیلتر، Grid/List، نشانک و علاقه‌مندی",
                "پخش‌کننده Media3 با سرعت، تکرار، Volume و نشانک",
                "ویرایشگر واقعی: Trim، Cut، Split، Undo/Redo، ذخیره نسخه جدید",
                "تنظیمات کامل، تم تاریک/روشن، اندازه رابط، حریم خصوصی"
            ).forEach {
                Text("•  $it", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
                Spacer(Modifier.height(4.dp))
            }
        }

        PanelCard {
            SectionHeader("توسعه‌دهنده و مخزن")
            InfoRow("توسعه‌دهنده", "fotros0002")
            InfoRow("پلتفرم", "Android (Kotlin + Jetpack Compose)")
            InfoRow("معماری", "Clean Architecture + MVVM")
            Button(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/fotros0002/ava-studio"))
                        )
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = colors.blue, contentColor = Color.White),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Code, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.height(0.dp))
                Text("مشاهده مخزن GitHub")
            }
        }

        PanelCard {
            SectionHeader("مجوز کتابخانه‌ها")
            listOf(
                "LAME 3.100 (libmp3lame) — LGPLv2 — کدنویسی MP3",
                "Jetpack Compose / Material 3 — Apache 2.0",
                "AndroidX (Room, Media3, DataStore, Hilt, WorkManager) — Apache 2.0",
                "فونت وزیرمتن — OFL 1.1",
                "FFT — پیاده‌سازی داخلی Kotlin"
            ).forEach {
                Text("•  $it", style = MaterialTheme.typography.bodySmall, color = colors.muted)
                Spacer(Modifier.height(4.dp))
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}
