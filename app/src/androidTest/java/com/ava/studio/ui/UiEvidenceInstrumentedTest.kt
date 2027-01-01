package com.ava.studio.ui

import android.util.Log
import androidx.lifecycle.Lifecycle
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.ava.studio.MainActivity
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Real on-device UI evidence (Issue #7 — real screenshots from the running app,
 * not mockups). Launches the actual production activity, walks the bottom
 * navigation like a user (Home → Files → Record → More), captures PNG
 * screenshots of each screen and writes a report consumed by CI artifacts.
 */
@RunWith(AndroidJUnit4::class)
class UiEvidenceInstrumentedTest {

    private val tag = "AVA-UI-EVIDENCE"

    @Test
    fun captureRealScreensForEvidence() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val context = androidx.test.platform.app.InstrumentationRegistry
            .getInstrumentation().targetContext

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.moveToState(Lifecycle.State.RESUMED)

            val report = JSONObject()
            report.put("device", "${android.os.Build.MODEL} (API ${android.os.Build.VERSION.SDK_INT})")
            report.put("screenSize", "${device.displayWidth}x${device.displayHeight}")
            val captures = JSONObject()

            // Home (dashboard) — wait until the bottom bar is visible
            device.wait(Until.hasObject(By.text("خانه")), 15_000)
                ?: throw AssertionError("bottom navigation never appeared — app did not render")
            device.waitForIdle(2_000)
            captures.put("home", capture(device, context, "ui_home"))

            // Files tab
            device.findObject(By.text("فایل‌ها")).click()
            device.wait(Until.hasObject(By.textContains("فایل")), 8_000)
            device.waitForIdle(2_000)
            captures.put("files", capture(device, context, "ui_files"))

            // Record tab (recording studio panel; recording itself is NOT started)
            device.findObject(By.text("ضبط")).click()
            device.waitForIdle(2_000)
            captures.put("record", capture(device, context, "ui_record"))

            // More tab
            device.findObject(By.text("بیشتر")).click()
            device.waitForIdle(2_000)
            captures.put("more", capture(device, context, "ui_more"))

            report.put("captures", captures)
            report.put("note", "screenshots are real renders of the installed APK on the CI emulator")
            writeReport(context, report)
        }
    }

    /** Captures a real screenshot and mirrors it to the e2e_out layers. */
    private fun capture(device: UiDevice, context: android.content.Context, name: String): JSONObject {
        val internal = File(context.filesDir, "e2e_out").apply { mkdirs() }
        val outFile = File(internal, "$name.png")
        val ok = device.takeScreenshot(outFile)
        if (ok) {
            context.getExternalFilesDir(null)?.let { ext ->
                File(ext, "e2e_out").apply { mkdirs() }
                outFile.copyTo(File(ext, "e2e_out/$name.png"), overwrite = true)
            }
            Log.i(tag, "UI_EVIDENCE $name ${device.displayWidth}x${device.displayHeight}")
        } else {
            Log.w(tag, "screenshot $name unavailable")
        }
        return JSONObject().put("captured", ok)
    }

    private fun writeReport(context: android.content.Context, report: JSONObject) {
        val json = report.toString(2)
        File(context.filesDir, "e2e_out/ui_evidence_report.json").writeText(json)
        context.getExternalFilesDir(null)?.let { ext ->
            File(ext, "e2e_out/ui_evidence_report.json").writeText(json)
        }
        Log.i(tag, "UI_EVIDENCE_REPORT_JSON $report")
    }
}
