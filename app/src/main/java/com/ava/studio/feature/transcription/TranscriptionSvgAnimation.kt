package com.ava.studio.feature.transcription

import android.provider.Settings
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/**
 * انیمیشن «تبدیل صوت به متن» — رندر واقعی فایل SVG متحرک داخل اپلیکیشن.
 *
 * The REAL animated SVG asset (app/src/main/assets/animation/
 * transcription_states.svg) is loaded into a lightweight WebView and its
 * state class + --fill CSS variable are driven directly from the
 * TranscriptionOrchestrator's real task state on every change:
 *   - آماده‌سازی (QUEUED/PREPARING/DECODING) → state-preparing
 *   - پردازش (TRANSCRIBING/SAVING)          → state-processing
 *   - تکمیل (COMPLETED)                     → state-completed (+ --fill = 1)
 *   - توقف/لغو (STOPPED/CANCELLED)          → state-paused
 *   - خطا (FAILED)                          → state-error
 *   - بیکار (IDLE)                          → state-idle
 * The text lines fill according to the REAL progress value — the animation
 * is never decorative-only.
 *
 * Cost guards (mission: بدون مصرف غیرضروری CPU/باتری):
 *  - the WebView exists ONLY while this composable is on screen (destroyed
 *    on dispose), it loads a local asset (no network), and no JS runs inside
 *    the page itself — the page is pure CSS animation; the only JS is the
 *    state/progress update pushed from Kotlin.
 *  - reduced motion (ANIMATOR_DURATION_SCALE = 0) injects a stylesheet that
 *    disables every animation; the static state colors remain.
 */
@Composable
fun TranscriptionSvgAnimation(
    phase: TranscriptionOrchestrator.Phase,
    progress: Float,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val reduceMotion = remember {
        Settings.Global.getFloat(
            context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f
        ) == 0f
    }
    val stateClass = when (phase) {
        TranscriptionOrchestrator.Phase.QUEUED,
        TranscriptionOrchestrator.Phase.PREPARING,
        TranscriptionOrchestrator.Phase.DECODING -> "preparing"
        TranscriptionOrchestrator.Phase.TRANSCRIBING,
        TranscriptionOrchestrator.Phase.SAVING -> "processing"
        TranscriptionOrchestrator.Phase.COMPLETED -> "completed"
        TranscriptionOrchestrator.Phase.STOPPED,
        TranscriptionOrchestrator.Phase.CANCELLED -> "paused"
        TranscriptionOrchestrator.Phase.FAILED -> "error"
        TranscriptionOrchestrator.Phase.IDLE -> "idle"
    }
    val fill = if (phase == TranscriptionOrchestrator.Phase.COMPLETED) 1f
    else progress.coerceIn(0f, 1f)

    var latestJs by remember { mutableStateOf("") }
    var webView by remember { mutableStateOf<WebView?>(null) }

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true // only for the Kotlin-pushed state updates
                settings.cacheMode = WebSettings.LOAD_NO_CACHE
                settings.useWideViewPort = true
                settings.loadWithOverviewMode = true
                settings.allowFileAccess = true
                settings.displayZoomControls = false
                settings.builtInZoomControls = false
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
                setBackgroundColor(Color.TRANSPARENT)
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView?, url: String?) {
                        // Re-apply the CURRENT real state once the SVG page is ready.
                        view?.evaluateJavascript(latestJs, null)
                    }
                }
                loadUrl("file:///android_asset/animation/transcription_states.svg")
                webView = this
            }
        },
        update = { wv ->
            latestJs = buildString {
                append("document.documentElement.setAttribute('class','state-")
                append(stateClass)
                append("');document.documentElement.style.setProperty('--fill','")
                append(fill)
                append("');")
                if (reduceMotion) {
                    append("(function(){var s=document.createElement('style');")
                    append("s.textContent='*{animation:none !important;}';")
                    append("document.head.appendChild(s);})();")
                }
            }
            wv.evaluateJavascript(latestJs, null)
        }
    )

    DisposableEffect(Unit) {
        onDispose {
            webView?.apply {
                stopLoading()
                destroy()
            }
            webView = null
        }
    }
}
