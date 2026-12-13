package com.ava.studio.core.designsystem

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.ava.studio.domain.model.RecordingState
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sin

/**
 * Redesign 2026-12-14 (reference-UI task): while recording, the orb wears the
 * "radial live waveform" from the reference art — three phase-shifted colored
 * rings (blue → violet → cyan) that pulse outward around the microphone,
 * driven by the REAL audio level (bigger level = stronger, wider rings).
 */
@Composable
fun RecordingOrb(
    state: RecordingState,
    level: Float,
    modifier: Modifier = Modifier,
    size: Dp = 260.dp,
    onClick: () -> Unit
) {
    val colors = avaColors()
    val recording = state is RecordingState.Recording
    val paused = state is RecordingState.Paused

    val ringColor = if (recording) colors.red else if (paused) colors.gold else colors.cyan
    val spin = rememberInfiniteTransition(label = "spin")
    val rotation by spin.animateFloat(
        initialValue = 0f, targetValue = 360f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = if (recording) 5200 else 9000, easing = LinearEasing)
        ), label = "rotation"
    )
    val breath = rememberInfiniteTransition(label = "breath")
    val breathing by breath.animateFloat(
        initialValue = if (recording) 1.0f else 0.94f,
        targetValue = if (recording) 1.06f else 1.02f,
        animationSpec = infiniteRepeatable(
            tween(durationMillis = if (recording) 950 else 2600),
            RepeatMode.Reverse
        ), label = "breath"
    )
    val smoothLevel by animateFloatAsState(
        targetValue = level.coerceIn(0f, 1f),
        animationSpec = tween(120), label = "level"
    )

    // Radial live waveform: three expanding pulse rings with different phases.
    // (Phases are arithmetic offsets of one shared animation spec — no
    // version-sensitive API like StartOffset needed.)
    val pulse1 = rememberInfiniteTransition(label = "p1")
    val p1 by pulse1.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(if (recording) 1500 else 3400, easing = LinearEasing)),
        label = "p1v"
    )
    val pulse2 = rememberInfiniteTransition(label = "p2")
    val p2raw by pulse2.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(if (recording) 1500 else 3400, easing = LinearEasing)),
        label = "p2v"
    )
    val pulse3 = rememberInfiniteTransition(label = "p3")
    val p3raw by pulse3.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(if (recording) 1500 else 3400, easing = LinearEasing)),
        label = "p3v"
    )
    val p2 = (p2raw + 0.33f) % 1f
    val p3 = (p3raw + 0.66f) % 1f

    Box(
        modifier = modifier.size(size),
        contentAlignment = Alignment.Center
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onClick)
                // BUG-002 (device-QA finding, run 49058816340): the orb is the
                // PRIMARY start/stop control but was a bare Canvas with only
                // pointerInput — no contentDescription and no Role, so screen
                // readers and UI automation (uiautomator) could neither identify
                // nor target it. Expose it as a labeled button whose label
                // follows the same convention as RecorderControls' primary icon.
                .semantics {
                    role = Role.Button
                    // Redesign 2026-12-14: the mic orb is the PRIMARY control —
                    // idle tap starts, recording tap pauses, paused tap resumes;
                    // stopping lives on the dedicated stop button (reference UI).
                    // The "(میکروفون)" suffix keeps the description unique vs the
                    // bottom transport row so UI automation is never ambiguous.
                    contentDescription = when {
                        recording -> "مکث ضبط (میکروفون)"
                        paused -> "ادامه ضبط (میکروفون)"
                        else -> "شروع ضبط (میکروفون)"
                    }
                }
        ) {
            val c = center
            val orbRadius = this.size.minDimension * 0.30f
            val glowLevel = if (recording) 0.10f + smoothLevel * 0.55f else 0.08f + smoothLevel * 0.35f

            // Outer glow
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        if (recording) colors.red.copy(alpha = glowLevel) else colors.blue.copy(alpha = glowLevel),
                        Color.Transparent
                    ),
                    center = c,
                    radius = orbRadius * 2.4f
                ),
                radius = orbRadius * 2.4f,
                center = c
            )

            // Radial live waveform — expanding colored pulse rings (reference UI).
            // While recording they react to the real level; idle they are a soft
            // breathing halo. Colors: blue → violet → cyan.
            val pulseSpecs = listOf(
                Triple(p1, colors.blue, 0.34f),
                Triple(p2, colors.violet, 0.30f),
                Triple(p3, colors.cyan, 0.26f)
            )
            pulseSpecs.forEach { (phase, color, baseAlpha) ->
                val strength = if (recording) 0.45f + smoothLevel * 0.55f else 0.18f
                val radius = orbRadius * (1.15f + phase * (0.75f + strength * 0.35f))
                drawCircle(
                    color = color.copy(alpha = (baseAlpha * (1f - phase) * strength).coerceIn(0f, 0.85f)),
                    radius = radius,
                    center = c,
                    style = Stroke(width = (2.5f + (1f - phase) * 3.5f).dp.toPx())
                )
            }

            // Static concentric rings (4 layers, like the concept)
            val ringSpecs = listOf(0.46f to 0.35f, 0.565f to 0.5f, 0.665f to 0.45f, 0.755f to 0.5f)
            ringSpecs.forEachIndexed { i, (r, alpha) ->
                drawCircle(
                    color = ringColor.copy(alpha = alpha),
                    radius = this.size.minDimension * r,
                    center = c,
                    style = Stroke(width = if (i == 1) 2.dp.toPx() else 1.dp.toPx())
                )
            }

            // Spinning arc ring (r3 in the concept)
            drawArc(
                brush = Brush.sweepGradient(
                    listOf(
                        ringColor, colors.blue, ringColor.copy(alpha = 0.15f),
                        ringColor.copy(alpha = 0.15f), ringColor
                    )
                ),
                startAngle = rotation,
                sweepAngle = 130f,
                useCenter = false,
                topLeft = Offset(c.x - this.size.minDimension * 0.335f, c.y - this.size.minDimension * 0.335f),
                size = androidx.compose.ui.geometry.Size(this.size.minDimension * 0.67f, this.size.minDimension * 0.67f),
                style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            )

            // Level-reactive inner ring
            drawCircle(
                color = ringColor.copy(alpha = 0.25f + smoothLevel * 0.55f),
                radius = orbRadius * (1.14f + smoothLevel * 0.16f),
                center = c,
                style = Stroke(width = 2.dp.toPx())
            )

            // The orb itself
            val gradient = if (recording) colors.recordingOrbGradient
            else if (paused) listOf(colors.gold.copy(alpha = 0.9f), Color(0xFFB57A10), Color(0xFF6E4A00))
            else colors.orbGradient
            drawCircle(
                brush = Brush.radialGradient(
                    colors = gradient,
                    center = Offset(c.x - orbRadius * 0.35f, c.y - orbRadius * 0.45f),
                    radius = orbRadius * 2.1f
                ),
                radius = orbRadius,
                center = c
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White.copy(alpha = 0.35f), Color.Transparent),
                    center = Offset(c.x - orbRadius * 0.4f, c.y - orbRadius * 0.5f),
                    radius = orbRadius * 0.9f
                ),
                radius = orbRadius,
                center = c
            )
            drawCircle(
                color = (if (recording) colors.red else colors.blue).copy(alpha = 0.15f),
                radius = orbRadius * 1.18f,
                center = c,
                style = Stroke(width = (8 + smoothLevel * 14).dp.toPx() * 0.35f)
            )
        }

        // Mic glyph
        androidx.compose.material3.Icon(
            painter = androidx.compose.ui.res.painterResource(id = com.ava.studio.R.drawable.ic_stat_mic),
            contentDescription = null,
            tint = Color.White,
            modifier = Modifier
                .size(size * 0.36f)
                .scale(breathing)
        )
    }
}

/** Live spectrum bars driven by real FFT bands (idle: gentle breathing animation). */
@Composable
fun SpectrumBars(
    bands: FloatArray,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = avaColors()
    val idle = rememberInfiniteTransition(label = "idle")
    val idlePhase by idle.animateFloat(
        initialValue = 0f, targetValue = 2f * Math.PI.toFloat(),
        animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing)),
        label = "idlePhase"
    )
    Canvas(modifier = modifier.background(Color.Transparent)) {
        val n = bands.size
        if (n == 0) return@Canvas
        val gap = 3.dp.toPx()
        val barWidth = (size.width - gap * (n - 1)) / n
        val maxH = size.height
        val brush = Brush.verticalGradient(
            listOf(colors.cyan, colors.blue),
            startY = size.height, endY = 0f
        )
        for (i in 0 until n) {
            val v = if (active) bands[i].coerceIn(0f, 1f)
            else (0.05f + 0.05f * (1f + sin(idlePhase + i * 0.55f)) * 0.5f)
            val h = (0.06f + v * 0.94f) * maxH
            val x = i * (barWidth + gap)
            drawRoundRect(
                brush = brush,
                topLeft = Offset(x, size.height - h),
                size = androidx.compose.ui.geometry.Size(barWidth, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barWidth / 2f, barWidth / 2f),
                alpha = 0.45f + v * 0.55f
            )
        }
    }
}

/** Scrolling live waveform during recording (mirrored bars, newest at the leading edge). */
@Composable
fun LiveWaveform(
    peaks: List<Float>,
    active: Boolean,
    modifier: Modifier = Modifier
) {
    val colors = avaColors()
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Canvas(modifier = modifier) {
            if (peaks.isEmpty()) return@Canvas
            val n = peaks.size
            val step = size.width / n
            val barW = (step * 0.62f).coerceAtLeast(2f)
            val mid = size.height / 2f
            val brush = Brush.verticalGradient(
                listOf(colors.cyan, colors.blue, colors.violet),
                startY = 0f, endY = size.height
            )
            for (i in 0 until n) {
                val v = (if (active) peaks[i] else peaks[i] * 0.5f).coerceIn(0.02f, 1f)
                val h = (0.08f + v * 0.92f) * (size.height / 2f)
                val x = i * step
                drawRoundRect(
                    brush = brush,
                    topLeft = Offset(x, mid - h),
                    size = androidx.compose.ui.geometry.Size(barW, h * 2),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW, barW),
                    alpha = 0.9f
                )
            }
        }
    }
}

/** Static waveform (archive thumbnails, player, editor overview). */
@Composable
fun StaticWaveform(
    peaks: List<Float>,
    modifier: Modifier = Modifier,
    progress: Float? = null,
    playedColor: Color? = null,
    restColor: Color? = null,
    barCount: Int = 80
) {
    val colors = avaColors()
    val played = playedColor ?: colors.blue
    val rest = restColor ?: colors.outline
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Canvas(modifier = modifier) {
            if (peaks.isEmpty()) return@Canvas
            val mid = size.height / 2f
            val step = size.width / barCount
            val barW = (step * 0.6f).coerceAtLeast(1.5f)
            val bucket = peaks.size.toFloat() / barCount
            for (i in 0 until barCount) {
                val from = (i * bucket).toInt()
                val to = (((i + 1) * bucket).toInt()).coerceAtLeast(from + 1)
                var m = 0f
                for (j in from until min(to, peaks.size)) m = maxOf(m, abs(peaks[j]))
                val v = m.coerceIn(0.03f, 1f)
                val h = (0.10f + v * 0.90f) * mid
                val x = i * step
                val color = if (progress != null && (i.toFloat() / barCount) <= progress) played else rest
                drawRoundRect(
                    color = color,
                    topLeft = Offset(x, mid - h),
                    size = androidx.compose.ui.geometry.Size(barW, h * 2),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW, barW)
                )
            }
            if (progress != null) {
                drawLine(
                    color = colors.gold,
                    start = Offset(size.width * progress.coerceIn(0f, 1f), 0f),
                    end = Offset(size.width * progress.coerceIn(0f, 1f), size.height),
                    strokeWidth = 2.dp.toPx(),
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

/** Interactive waveform seek bar used by the professional player. */
@Composable
fun WaveformSeekBar(
    peaks: List<Float>,
    progress: Float,
    modifier: Modifier = Modifier,
    onSeek: (Float) -> Unit
) {
    val colors = avaColors()
    var widthPx by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    Box(
        modifier = modifier
            .onSizeChanged { widthPx = it.width.toFloat() }
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    if (widthPx > 0) onSeek((offset.x / widthPx).coerceIn(0f, 1f))
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    if (widthPx > 0) onSeek((change.position.x / widthPx).coerceIn(0f, 1f))
                }
            }
    ) {
        StaticWaveform(
            peaks = peaks,
            progress = progress,
            playedColor = colors.blue,
            restColor = colors.outline,
            modifier = Modifier.fillMaxSize()
        )
        Box(
            Modifier
                .align(Alignment.CenterStart)
                .fillMaxHeight()
                .graphicsLayer { translationX = widthPx * progress.coerceIn(0f, 1f) }
                .width(3.dp)
                .background(colors.gold)
        )
    }
}

/**
 * Redesign 2026-12-14 — decorative idle wave from the reference "Ready to
 * Record" art: layered soft blue/violet sine waves under the timer. Purely
 * decorative (non-reactive), gently drifting. Replaced by the live bar
 * visualizer while recording.
 */
@Composable
fun DecorativeWave(
    modifier: Modifier = Modifier,
    dark: Boolean = false
) {
    val colors = avaColors()
    val drift = rememberInfiniteTransition(label = "wave")
    val phase by drift.animateFloat(
        initialValue = 0f, targetValue = 2f * Math.PI.toFloat(),
        animationSpec = infiniteRepeatable(tween(6000, easing = LinearEasing)),
        label = "phase"
    )
    Canvas(modifier = modifier) {
        val waves = listOf(
            Triple(0.35f, if (dark) colors.blue else colors.blue.copy(alpha = 0.30f), 0.10f),
            Triple(0.55f, colors.violet.copy(alpha = 0.32f), 0.16f),
            Triple(0.80f, colors.cyan.copy(alpha = 0.30f), 0.22f)
        )
        waves.forEach { (amplitude, color, yOffset) ->
            val path = androidx.compose.ui.graphics.Path().apply {
                val step = 12f
                moveTo(0f, size.height * (0.5f + yOffset))
                var x = 0f
                while (x <= size.width) {
                    val t = x / size.width
                    val y = size.height * (0.5f + yOffset) +
                        sin(t * 2f * Math.PI.toFloat() * 1.6f + phase + yOffset * 10f) *
                        size.height * amplitude * 0.35f
                    lineTo(x, y)
                    x += step
                }
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(path, color = color)
        }
    }
}

/**
 * Redesign 2026-12-14 — the vertical green input-level meter inside the left
 * side card of the reference art. [level] is the real microphone level 0..1;
 * segments light from the bottom up with a green gradient.
 */
@Composable
fun VerticalLevelMeter(
    level: Float,
    modifier: Modifier = Modifier,
    segmentCount: Int = 9
) {
    val colors = avaColors()
    val smooth by animateFloatAsState(
        targetValue = level.coerceIn(0f, 1f),
        animationSpec = tween(140), label = "meter"
    )
    val lit = (smooth * segmentCount).coerceIn(0f, segmentCount.toFloat())
    Column(
        modifier = modifier,
        verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(3.dp),
        horizontalAlignment = androidx.compose.ui.Alignment.CenterHorizontally
    ) {
        // Top segment is the "peak" — draw from top down so index 0 = top.
        for (i in 0 until segmentCount) {
            val fromBottom = segmentCount - 1 - i
            val on = fromBottom < lit
            val t = fromBottom.toFloat() / (segmentCount - 1).coerceAtLeast(1)
            val color = when {
                on && t > 0.75f -> colors.green
                on && t > 0.45f -> Color(0xFF7DE9A6)
                on -> Color(0xFFB9F3CE).copy(alpha = 0.95f)
                else -> colors.outline
            }
            Box(
                Modifier
                    .size(width = 10.dp, height = 6.dp)
                    .background(color, RoundedCornerShape(3.dp))
            )
        }
    }
}
