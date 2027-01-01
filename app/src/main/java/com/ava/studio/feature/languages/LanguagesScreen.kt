package com.ava.studio.feature.languages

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
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ava.studio.core.common.TimeUtils
import com.ava.studio.core.designsystem.ConfirmDialog
import com.ava.studio.core.designsystem.InfoRow
import com.ava.studio.core.designsystem.PanelCard
import com.ava.studio.core.designsystem.avaColors
import com.ava.studio.feature.transcription.ArtifactPhase
import com.ava.studio.feature.transcription.ModelPrepCard
import com.ava.studio.feature.transcription.PrepPhase
import com.ava.studio.feature.transcription.TinyAsrModelManager

/**
 * زبانها و بستههای گفتار — وضعیت واقعی مدلها؛ نامهای نمایشی غیرتخصصی
 * (Issue #7 §2): نام موتور/کتابخانه فقط در «دربارهٔ برنامه» میماند.
 */
@Composable
fun LanguagesScreen(
    viewModel: LanguagesViewModel = hiltViewModel(),
    onBack: () -> Unit
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val prep by viewModel.prep.collectAsStateWithLifecycle()
    val colors = avaColors()
    var confirmDelete by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "بازگشت", tint = colors.text)
            }
            Text("زبان‌ها و بسته‌های گفتار", style = MaterialTheme.typography.headlineSmall, color = colors.text)
        }
        Text(
            "بستهٔ گفتار فارسی را دریافت کنید؛ پس از نصب، همهٔ تبدیل‌ها آفلاین و روی همین دستگاه انجام می‌شود.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted
        )

        // Persian — the real engine row
        PanelCard {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Rounded.Language, contentDescription = null, tint = colors.blue)
                Column(Modifier.weight(1f)) {
                    Text("فارسی — تبدیل گفتار به متن", color = colors.text, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "حجم نصب‌شده: ${TimeUtils.formatBytes(state.recognizerBytes.takeIf { it > 0 } ?: RECOGNIZER_PINNED_BYTES)} • " +
                            "پشتیبانی: تبدیل فایل و گفتار زنده، آفلاین",
                        color = colors.muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                when (state.modelState) {
                    TinyAsrModelManager.ModelState.READY -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = colors.cyan)
                        Text(" آماده استفاده", color = colors.cyan, style = MaterialTheme.typography.labelMedium)
                    }
                    TinyAsrModelManager.ModelState.CORRUPT -> Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = colors.gold)
                        Text(" ناقص — حذف و دریافت مجدد", color = colors.gold, style = MaterialTheme.typography.labelMedium)
                    }
                    TinyAsrModelManager.ModelState.DOWNLOADING -> CircularProgressIndicator(Modifier.padding(4.dp))
                    else -> Text("دریافت نشده", color = colors.muted, style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        // Companion capability row (silence/moments detection) — real dependency
        PanelCard {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Rounded.Language, contentDescription = null, tint = colors.cyan)
                Column(Modifier.weight(1f)) {
                    Text("قابلیت تشخیص لحظه‌های گفتار", color = colors.text, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "حجم نصب‌شده: ${TimeUtils.formatBytes(state.vadBytes.takeIf { it > 0 } ?: VAD_PINNED_BYTES)} • همراه بستهٔ فارسی",
                        color = colors.muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
                when (state.modelState) {
                    TinyAsrModelManager.ModelState.READY ->
                        Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = colors.cyan)
                    TinyAsrModelManager.ModelState.CORRUPT ->
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = colors.gold)
                    TinyAsrModelManager.ModelState.DOWNLOADING ->
                        CircularProgressIndicator(Modifier.padding(4.dp))
                    else ->
                        Text("دریافت نشده", color = colors.muted, style = MaterialTheme.typography.labelSmall)
                }
            }
        }

        // Live preparation card: real size/percent/speed/ETA + real pause/resume/cancel/retry
        ModelPrepCard(
            prep = prep,
            start = viewModel::startPreparation,
            pause = viewModel::pausePreparation,
            resume = viewModel::resumePreparation,
            cancel = viewModel::cancelPreparation,
            retry = viewModel::retryPreparation,
            title = "دریافت و آماده‌سازی بسته‌ها",
            headline = "ترتیب دریافت: ابتدا بستهٔ گفتار فارسی، سپس قابلیت تشخیص لحظه‌های گفتار. " +
                "پس از دریافت، صحت هر بسته بررسی و سپس نصب می‌شود."
        )

        InfoRow(label = "نسخهٔ بسته", value = "پین‌شده (نسخهٔ ثابت منتشرشده)")

        if (state.modelState == TinyAsrModelManager.ModelState.READY ||
            state.modelState == TinyAsrModelManager.ModelState.CORRUPT
        ) {
            OutlinedButton(onClick = { confirmDelete = true }, modifier = Modifier.fillMaxWidth()) {
                Icon(Icons.Rounded.Delete, contentDescription = null)
                Text("حذف بسته‌ها و آزادسازی فضا")
            }
        }

        if (state.modelState == TinyAsrModelManager.ModelState.CORRUPT && prep.phase != PrepPhase.RUNNING) {
            OutlinedButton(onClick = viewModel::retryPreparation, modifier = Modifier.fillMaxWidth()) {
                Text("دریافت مجدد بسته‌های ناقص")
            }
        }

        state.message?.let { Text(it, color = colors.cyan, style = MaterialTheme.typography.bodySmall) }
        state.error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }

        PanelCard {
            Text(
                "زبان‌های دیگر (انگلیسی، عربی، ترکی و…) هنوز موتور آفلاین ندارند و در این نسخه قابل دریافت نیستند؛ " +
                    "به‌محض افزودن موتور واقعی، در همین صفحه ظاهر می‌شوند.",
                color = colors.muted,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }

    if (confirmDelete) {
        ConfirmDialog(
            title = "حذف بسته‌ها؟",
            message = "بستهٔ گفتار فارسی و قابلیت تشخیص لحظه‌های گفتار حذف می‌شوند. پرونده‌های آرشیو دست‌نخورده می‌مانند؛ " +
                "برای تبدیل مجدد باید بسته‌ها دوباره دریافت شوند.",
            confirmLabel = "حذف",
            destructive = true,
            onConfirm = {
                confirmDelete = false
                viewModel.deleteModels()
            },
            onDismiss = { confirmDelete = false }
        )
    }
}

private const val RECOGNIZER_PINNED_BYTES = 40_114_515L
private const val VAD_PINNED_BYTES = 2_204_103L
