package com.ava.studio.feature.transcription

import android.provider.Settings
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ava.studio.core.designsystem.avaColors
import kotlin.math.sin

/**
 * انیمیشن «تبدیل صوت به متن» — معادل بومی SVG متحرک (بدون GIF، بدون اینترنت).
 *
 * حیاتی: انیمیشن صرفاً نمایشی نیست — به وضعیت واقعی task متصل است:
 *  - فاز آماده‌سازی: موج کم‌نوسان (انتظار)
 *  - فاز تبدیل: موج صوتی زنده + ذرات در حال انتقال + خطوط متنی که با
 *    پیشرفت واقعی پردازش (progress) خط‌به‌خط ظاهر می‌شوند
 *  - توقف/لغو: ایستا (بدون حرکت)
 *  - تکمیل: همهٔ خطوط پر + نشانهٔ موفقیت
 *  - خطا: رنگ خطا
 * کاهش حرکت (ANIMATOR_DURATION_SCALE=0) رعایت می‌شود: رندر ایستا.
 */
@Composable
fun TranscriptionAnimation(
    phase: TranscriptionOrchestrator.Phase,
    progress: Float,
    modifier: Modifier = Modifier
) {
    val colors = avaColors()
    val context = LocalContext.current
    val reduceMotion = Settings.Global.getFloat(
        context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f
    ) == 0f

    val transition = rememberInfiniteTransition(label = "transcription")
    val waveTime by transition.animateFloat(
        label = "wave",
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        initialValue = 0f, targetValue = 1f
    )
    val particleTime by transition.animateFloat(
        label = "particles",
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        initialValue = 0f, targetValue = 1f
    )

    val animating = !reduceMotion && phase in setOf(
        TranscriptionOrchestrator.Phase.PREPARING,
        TranscriptionOrchestrator.Phase.DECODING,
        TranscriptionOrchestrator.Phase.TRANSCRIBING,
        TranscriptionOrchestrator.Phase.QUEUED
    )
    val wave = if (animating) waveTime else 0.25f
    val particles = if (animating) particleTime else 0f

    val failed = phase == TranscriptionOrchestrator.Phase.FAILED
    val completed = phase == TranscriptionOrchestrator.Phase.COMPLETED
    val paused = phase in setOf(
        TranscriptionOrchestrator.Phase.STOPPED,
        TranscriptionOrchestrator.Phase.CANCELLED
    )
    val liveProgress = when {
        completed -> 1f
        else -> progress.coerceIn(0f, 1f)
    }

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(120.dp)
    ) {
        val w = size.width
        val h = size.height
        val midY = h * 0.42f

        val waveColor = when {
            failed -> colors.red
            paused -> colors.gold
            completed -> colors.green
            else -> colors.blue
        }
        val textColor = when {
            failed -> colors.red
            paused -> colors.gold
            completed -> colors.green
            else -> colors.cyan
        }

        // ---- موج صوتی (چپ) ----
        val barCount = 7
        val barW = w * 0.018f
        val gap = w * 0.012f
        val waveZoneW = barCount * (barW + gap)
        for (i in 0 until barCount) {
            val x = i * (barW + gap)
            val t = if (animating) wave else 0f
            val amp = when {
                !animating -> if (phase == TranscriptionOrchestrator.Phase.IDLE) 0.25f else 0.4f
                else -> (0.25f + 0.75f * (0.5f + 0.5f * sin(t * 2f * Math.PI.toFloat() + i * 0.9f)))
                    .let { if (paused) 0.3f else it }
            }
            val barH = h * 0.34f * amp
            drawRoundRect(
                color = waveColor,
                topLeft = Offset(x, midY - barH / 2),
                size = Size(barW, barH),
                cornerRadius = CornerRadius(barW, barW)
            )
        }

        // ---- ذرات انتقال داده (وسط) ----
        if (animating) {
            val startX = waveZoneW + w * 0.04f
            val endX = w * 0.62f
            val pCount = 5
            for (i in 0 until pCount) {
                val p = (particles + i * 0.2f) % 1f
                val x = startX + (endX - startX) * p
                val y = midY + sin(p * 6f + i) * h * 0.10f
                drawCircle(
                    color = waveColor.copy(alpha = (1f - p) * 0.9f),
                    radius = w * 0.008f * (1f - p * 0.5f),
                    center = Offset(x, y)
                )
            }
        }

        // ---- خطوط متنی که با پیشرفت واقعی ظاهر می‌شوند (راست) ----
        val linesStart = w * 0.64f
        val linesEnd = w - 8f
        val linesZoneW = (linesEnd - linesStart).coerceAtLeast(1f)
        val lineCount = 4
        val lineH = h * 0.075f
        val lineGap = h * 0.10f
        // پیشرفت واقعی تعیین می‌کند چند خط پر شده (خط آخر نسبی)
        val filledLines = liveProgress * lineCount
        for (i in 0 until lineCount) {
            val y = midY - (lineCount - 1) * (lineH + lineGap) / 2 + i * (lineH + lineGap)
            val fill = (filledLines - i).coerceIn(0f, 1f)
            val width = linesZoneW * when (i) {
                lineCount - 1 -> 0.62f
                else -> 1f
            } * if (fill > 0f) maxOf(fill, 0.08f) else 0.0f
            if (width > 0f) {
                drawRoundRect(
                    color = textColor.copy(alpha = if (fill >= 1f) 0.95f else 0.55f),
                    topLeft = Offset(linesStart, y),
                    size = Size(width, lineH),
                    cornerRadius = CornerRadius(lineH / 2, lineH / 2)
                )
            } else {
                drawRoundRect(
                    color = colors.panel2,
                    topLeft = Offset(linesStart, y),
                    size = Size(linesZoneW * if (i == lineCount - 1) 0.62f else 1f, lineH),
                    cornerRadius = CornerRadius(lineH / 2, lineH / 2)
                )
            }
        }

        // ---- نشانهٔ وضعیت پایانی ----
        if (completed) {
            val cx = w * 0.5f
            val cy = h * 0.9f
            val r = h * 0.05f
            drawCircle(color = colors.green, radius = r, center = Offset(cx, cy))
        }
    }
}
