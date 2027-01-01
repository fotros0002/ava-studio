package com.ava.studio.core.network

import com.ava.studio.data.remote.dto.EntitlementsResponse
import com.ava.studio.data.remote.dto.OtpVerifyResponse
import com.ava.studio.data.remote.dto.PlanDto
import com.ava.studio.data.remote.dto.ReserveResponse
import com.ava.studio.data.remote.dto.SyncResponse
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * پارس پاکت استاندارد با **پاسخ‌های واقعی ثبت‌شدهٔ سرور** — نام فیلدها عیناً
 * قرارداد است؛ هر انحراف در mapping اینجا زرد می‌شود.
 */
class ApiEnvelopeParsingTest {

    @Test
    fun `success envelope parses - plans response shape`() {
        val body = """
            {"success":true,"data":[{"code":"pro_monthly","title":"AVA Pro ماهانه","quota_minutes":600,
             "period_days":30,"price_irt":399000,"description":"۶۰۰ دقیقه تبدیل در هر دوره ماهانه"}],
             "error":null,"meta":{"request_id":"381089504386"}}
        """.trimIndent()
        val (success, data, meta) = extractEnvelope(body)
        assertTrue(success)
        val plans = ApiJson.decodeFromJsonElement(kotlinx.serialization.serializer<List<PlanDto>>(), data!!)
        assertEquals("pro_monthly", plans[0].code)
        assertEquals(600, plans[0].quotaMinutes)
        assertEquals(399000L, plans[0].priceIrt)
        assertEquals("381089504386", meta?.requestId)
    }

    @Test
    fun `error envelope maps code and message`() {
        val body = """
            {"success":false,"data":null,
             "error":{"code":"INSUFFICIENT_CREDIT","message":"اعتبار کافی برای این تبدیل موجود نیست.","details":{}},
             "meta":{"request_id":"r-42"}}
        """.trimIndent()
        val error = errorFromEnvelope(402, extractEnvelope(body).third)
        assertTrue(error != null)
        assertEquals("INSUFFICIENT_CREDIT", error!!.code)
        assertEquals(402, error.http)
        assertTrue(error.isInsufficientCredit)
        assertEquals("r-42", error.requestId)
    }

    @Test
    fun `otp verify response decodes nested device and free grant`() {
        val body = """
            {"data": {"token":"tok64hexvalue","expires_at":"2027-01-30 00:00:00","is_new_user":true,
              "user":{"id":1,"phone":"09123456789","status":"active","registered_at":"2026-12-31 10:00:00"},
              "device":{"id":1,"uuid":"dev-uuid-1","name":"Test","status":"active"},
              "device_activated":false,"device_message":"دستگاه فعلی باید غیرفعال شود",
              "free_grant":{"units_total":5,"units_remaining":5,"expires_at":"2027-01-30 00:00:00"}},
             "success":true,"error":null,"meta":{"request_id":"v1"}}
        """.trimIndent()
        val (success, data, _) = extractEnvelope(body)
        assertTrue(success)
        val res = ApiJson.decodeFromJsonElement(OtpVerifyResponse.serializer(), data!!)
        assertEquals("tok64hexvalue", res.token)
        assertTrue(res.isNewUser)
        assertFalse(res.deviceActivated)
        assertEquals("دستگاه فعلی باید غیرفعال شود", res.deviceMessage)
        assertEquals(5, res.freeGrant?.unitsRemaining)
        assertEquals(1, res.device?.id)
    }

    @Test
    fun `reserve response decodes applied buckets`() {
        val body = """
            {"success":true,
             "data":{"job_uuid":"11111111-2222-3333-4444-555555555555","status":"reserved","minutes_cost":11,
                     "source":"gift","applied":{"gift_units":1,"subscription_minutes":0,"purchased_minutes":0},
                     "reservation_expires_in":1800},
             "error":null,"meta":{"request_id":"r1","replay":true}}
        """.trimIndent()
        val (success, data, meta) = extractEnvelope(body)
        val res = ApiJson.decodeFromJsonElement(ReserveResponse.serializer(), data!!)
        assertEquals(11, res.minutesCost)
        assertEquals("gift", res.source)
        assertEquals(1, res.applied?.giftUnits)
        // replay flag از meta استخراج می‌شود — همان مسیر ApiClient
        val replay = meta?.root?.get("meta")
            ?.let { runCatching { it.jsonObject["replay"]?.jsonPrimitive?.booleanOrNull }.getOrNull() }
            ?: false
        assertTrue(replay)
    }

    @Test
    fun `transactions list decodes - real shape rows in data paging in meta`() {
        // شکل واقعی سرور: envelope.data = آرایه ردیف‌ها؛ page/per_page/total در envelope.meta
        // (Response::ok + MeController::transactions)
        val body = """
            {"success":true,
             "data":[{"id":9,"direction":"debit","bucket":"gift","unit":"unit","amount":1,"balance_after":4,
                      "txn_type":"consume","source_type":"transcription_job","source_id":"11111111-2222-3333-4444-555555555555",
                      "note":"رزرو تبدیل ۱۱ دقیقه","created_at":"2026-12-31 20:00:00"}],
             "error":null,"meta":{"page":1,"per_page":20,"total":1,"request_id":"t1"}}
        """.trimIndent()
        val (success, data, meta) = extractEnvelope(body)
        assertTrue(success)
        val rows = ApiJson.decodeFromJsonElement(
            kotlinx.serialization.serializer<List<com.ava.studio.data.remote.dto.WalletTransactionDto>>(), data!!
        )
        assertEquals(1, rows.size)
        assertEquals("debit", rows[0].direction)
        assertEquals(4, rows[0].balanceAfter)
        // صفحه‌بندی از meta پاکت — همان مسیر ApiClient/ApiAccountRepository
        val total = (meta?.root?.get("meta") as? kotlinx.serialization.json.JsonObject)?.get("total")
            ?.let { runCatching { (it as kotlinx.serialization.json.JsonPrimitive).content.toIntOrNull() }.getOrNull() }
        assertEquals(1, total)
    }

    @Test
    fun `sync response decodes rejected events`() {
        val body = """
            {"success":true,
             "data":{"lease_uuid":"l1","accepted_events":2,
                     "rejected_events":[{"event_uuid":"e9","error":"SYNC_QUOTA_EXCEEDED","message":"سقف"}],
                     "consumed_minutes":4,"lease_consumed_minutes":6,"quota_minutes":120},
             "error":null,"meta":{"request_id":"s1"}}
        """.trimIndent()
        val (_, data, _) = extractEnvelope(body)
        val res = ApiJson.decodeFromJsonElement(SyncResponse.serializer(), data!!)
        assertEquals(2, res.acceptedEvents)
        assertEquals(1, res.rejectedEvents.size)
        assertEquals("SYNC_QUOTA_EXCEEDED", res.rejectedEvents[0].error)
        assertEquals(6, res.leaseConsumedMinutes)
    }

    @Test
    fun `entitlements decodes offline view`() {
        val body = """
            {"success":true,
             "data":{"account":{"id":1,"phone":"09123456789","status":"active"},
               "license":{"license_key":"AVA-XXXX","status":"issued","valid":true},
               "subscription":null,
               "purchased_credit":{"minutes":300,"reserved":11,"available":289,"expires_at":null},
               "gift_credit":{"units_total":5,"units_remaining":4,"expires_at":"2027-01-30 00:00:00","status":"active"},
               "device":{"id":1,"uuid":"dev-uuid-1","status":"active"},
               "offline":{"lease_uuid":"l1","status":"active","expires_at":"2027-01-07 00:00:00",
                          "quota_minutes":120,"consumed_minutes":2,"last_sync_at":null},
               "can_transcribe":true},
             "error":null,"meta":{"request_id":"e1"}}
        """.trimIndent()
        val (_, data, _) = extractEnvelope(body)
        val res = ApiJson.decodeFromJsonElement(EntitlementsResponse.serializer(), data!!)
        assertTrue(res.canTranscribe)
        assertEquals(289, res.purchasedCredit?.available)
        assertEquals(4, res.giftCredit?.unitsRemaining)
        assertEquals(2, res.offline?.consumedMinutes)
    }

    @Test
    fun `non-json body yields null envelope - BadResponse path`() {
        val (success, data, meta) = extractEnvelope("<html>500</html>")
        assertFalse(success)
        assertNull(data)
        assertNull(meta)
    }

    @Test
    fun `server time tehran parses to epoch`() {
        // 2026-12-31 20:07:09 Asia/Tehran = UTC 16:37:09 (وقت تابستانی ندارد)
        val ms = ServerTime.toEpochMs("2026-12-31 20:07:09")
        assertEquals(1798735029000L, ms)
        assertEquals(0L, ServerTime.toEpochMs("garbage"))
    }
}
