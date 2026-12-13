package com.ava.studio.feature.help

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.avaColors

private data class HelpTopic(val title: String, val body: String)

private val topics = listOf(
    HelpTopic("شروع کار با AVA", "پس از نصب، اجازه دسترسی میکروفون را تأیید کنید. صفحه خانه شامل استودیوی ضبط، نمای زنده صدا و آخرین ضبط‌هاست. از نوار پایین (یا Navigation Rail در تبلت) بین خانه، ضبط، فایل‌ها، ویرایش و بیشتر جابه‌جا شوید."),
    HelpTopic("ضبط صدا", "در تب ضبط دکمه میکروفون (حلقه مرکزی) را لمس کنید. ضبط با AudioRecord و کیفیت انتخابی شما شروع می‌شود؛ موج صدا و Spectrum به‌صورت زنده از داده واقعی میکروفون به‌روز می‌شوند."),
    HelpTopic("ضبط در پس‌زمینه", "در حین ضبط می‌توانید برنامه را ترک کنید یا صفحه را خاموش کنید. ضبط با سرویس Foreground (نوع microphone) ادامه می‌یابد و از اعلان سیستم قابل کنترل است: مکث، ادامه و توقف. توجه: اگر سیستم‌عامل اجازه شروع سرویس از پس‌زمینه را ندهد، ضبط را از داخل برنامه شروع کنید."),
    HelpTopic("مکث و ادامه", "در حین ضبط، دکمه مرکزی به مکث تبدیل می‌شود. با مکث، تایمر و موج متوقف می‌شوند و داده ثبت‌شده حفظ می‌شود. با لمس دوباره، ضبط از همان نقطه ادامه می‌یابد."),
    HelpTopic("ذخیره فایل", "پس از توقف، پنجره پیش‌نمایش باز می‌شود: فایل واقعی (MP3/WAV/M4A) را پخش کنید، نام بدهید و ذخیره کنید یا «ضبط مجدد» و «حذف» را انتخاب کنید. فایل در آرشیو داخلی برنامه با متادیتای کامل ذخیره می‌شود."),
    HelpTopic("مدیریت آرشیو", "در فایل‌های من: جست‌وجو، فیلتر (امروز، هفته، ماه، نشانک‌دار، ضبط‌شده، واردشده، علاقه‌مندی‌ها)، مرتب‌سازی، نمایش لیست/شبکه‌ای، انتخاب چندگانه با نگه‌داشتن روی آیتم، تغییر نام، توضیحات، اشتراک‌گذاری، خروجی گرفتن و واردکردن فایل."),
    HelpTopic("ویرایش صوت", "از تب ویرایش یک فایل انتخاب کنید. انتخاب محدوده با اسلایدر بازه، زوم با اسلایدر زوم، و عملیات برش ابتدا/انتها، حذف انتخاب، تقسیم، بازگردانی و انجام مجدد روی داده واقعی PCM انجام می‌شود. «ذخیره نسخه جدید» خروجی واقعی MP3/WAV/M4A می‌سازد و فایل اصلی دست‌نخورده باقی می‌ماند."),
    HelpTopic("نشانک‌گذاری", "در حین ضبط با دکمه پرچم نشانک بگیرید؛ در پخش‌کننده و ویرایشگر نیز می‌توانید نشانک بسازید. لمس «برو» پخش را به همان نقطه می‌برد. نشانک‌ها در دیتابیس ذخیره می‌شوند."),
    HelpTopic("تغییر سرعت پخش", "در پخش‌کننده، روی چیپ سرعت بزنید و بین 0.5x تا 2x انتخاب کنید. سرعت روی پخش واقعی Media3 اعمال می‌شود."),
    HelpTopic("انتخاب میکروفون", "در تنظیمات ← ضبط، ورودی صدا را انتخاب کنید: خودکار، میکروفون دستگاه یا تشخیص گفتار. اگر هندزفری یا میکروفون بلوتوث متصل باشد و سیستم‌عامل آن را به‌عنوان ورودی ارائه دهد، در داشبورد شناسایی می‌شود."),
    HelpTopic("اتصال هندزفری", "اتصال/قطع هندزفری در حین ضبط و پخش توسط سیستم مدیریت می‌شود. برای پخش، قطع هدست پخش را متوقف می‌کند (HandleAudioBecomingNoisy) و کنترل از هدست بلوتوث از طریق MediaSession پشتیبانی می‌شود."),
    HelpTopic("مشکلات رایج", "دسترسی میکروفون داده نشده؟ از تنظیمات ← حریم خصوصی مجوز را بدهید. صدا ضبط نمی‌شود؟ میکروفون ممکن است توسط برنامه دیگر در حال استفاده باشد. فایل ذخیره نشد؟ فضای آزاد دستگاه را بررسی کنید."),
    HelpTopic("پرسش‌های متداول", "آیا به اینترنت نیاز است؟ خیر، AVA کاملاً آفلاین است. فرمت پیش‌فرض؟ MP3 با کیفیت 192kbps. کجا ذخیره می‌شود؟ در حافظه داخلی برنامه؛ برای خروجی از «خروجی گرفتن» استفاده کنید.")
)

@Composable
fun HelpScreen(
    onBack: () -> Unit,
    showBack: Boolean = true,
    onOpenAbout: (() -> Unit)? = null
) {
    val colors = avaColors()
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showBack) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Rounded.ArrowBack, contentDescription = "بازگشت", tint = colors.text)
                }
            } else {
                Spacer(Modifier.size(48.dp))
            }
            Column {
                Text("راهنما", style = MaterialTheme.typography.headlineSmall, color = colors.text)
                Text("راهنمای فارسی AVA Studio", style = MaterialTheme.typography.labelSmall, color = colors.muted)
            }
        }
        topics.forEach { topic ->
            HelpTopicCard(topic)
        }
        if (onOpenAbout != null) {
            PanelCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
                Row(
                    Modifier.fillMaxWidth().clickable { onOpenAbout() },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null,
                        tint = colors.blue, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(10.dp))
                    Text("درباره AVA Studio", style = MaterialTheme.typography.titleMedium,
                        color = colors.text, modifier = Modifier.weight(1f))
                    Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = null,
                        tint = colors.muted)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun HelpTopicCard(topic: HelpTopic) {
    val colors = avaColors()
    var expanded by remember { mutableStateOf(false) }
    PanelCard(contentPadding = androidx.compose.foundation.layout.PaddingValues(14.dp)) {
        Row(
            Modifier.fillMaxWidth().clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(topic.title, style = MaterialTheme.typography.titleMedium, color = colors.text,
                modifier = Modifier.weight(1f))
            Icon(
                if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                contentDescription = null, tint = colors.muted
            )
        }
        AnimatedVisibility(visible = expanded) {
            Text(
                topic.body,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
    }
}
