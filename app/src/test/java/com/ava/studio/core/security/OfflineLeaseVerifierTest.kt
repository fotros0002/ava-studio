package com.ava.studio.core.security

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * تست اعتبارسنجی امضای Ed25519 با **دادهٔ واقعی سرور** (نه self-signed):
 * fixture از پاسخ HTTP واقعی POST /api/v1/offline/lease در اجرای واقعی بک‌اند
 * (fotros0002/ava-license @ feat/complete-license-server، PHP 8.4 + sodium).
 */
class OfflineLeaseVerifierTest {

    // ── fixture واقعی سرور ──
    private val realPayload =
        """{"device_id":3,"expires_at":"2027-01-07 20:07:09","issued_at":"2026-12-31 20:07:09","lease_uuid":"0b5141e8-4395-4993-9a45-3b8b8d161c10","quota_minutes":120,"user_id":3,"v":1}"""
    private val realSignature = "CgkTk0/gm2J6tMKlbS/n/0rok7Se8pxE8EeKEAlqYJXjlC1aMA2dyj4fASDaWfn4P0DzqcSLWsr1NwEOyZgfAA=="
    private val realPublicKey = "tCy7A0XoUN609VUADlBH3UZhv0P2FhWwFUrPU+iNLMY="

    @Test
    fun `real server signature verifies`() {
        assertTrue(OfflineLeaseVerifier.verify(realPayload, realSignature, realPublicKey))
    }

    @Test
    fun `tampered payload breaks signature`() {
        // یک تغییر ناچیز در payload (سقف 120→121) باید امضا را باطل کند
        val tampered = realPayload.replace("\"quota_minutes\":120", "\"quota_minutes\":121")
        assertFalse(OfflineLeaseVerifier.verify(tampered, realSignature, realPublicKey))
    }

    @Test
    fun `tampered signature fails`() {
        val bytes = java.util.Base64.getDecoder().decode(realSignature).copyOf()
        bytes[3] = (bytes[3].toInt() xor 0x01).toByte()
        val tampered = java.util.Base64.getEncoder().encodeToString(bytes)
        assertFalse(OfflineLeaseVerifier.verify(realPayload, tampered, realPublicKey))
    }

    @Test
    fun `wrong public key fails`() {
        val wrongKey = "1Cy7A0XoUN609VUADlBH3UZhv0P2FhWwFUrPU+iNLMY="
        assertFalse(OfflineLeaseVerifier.verify(realPayload, realSignature, wrongKey))
    }

    @Test
    fun `garbage inputs never throw`() {
        assertFalse(OfflineLeaseVerifier.verify("", "", ""))
        assertFalse(OfflineLeaseVerifier.verify("not-json", "!!!", "%%%"))
        assertFalse(OfflineLeaseVerifier.verify(realPayload, "short", realPublicKey))
    }

    @Test
    fun `only Ed25519 is supported`() {
        assertTrue(OfflineLeaseVerifier.isSupportedAlgorithm("Ed25519"))
        assertTrue(OfflineLeaseVerifier.isSupportedAlgorithm("ed25519"))
        assertFalse(OfflineLeaseVerifier.isSupportedAlgorithm("RS256"))
    }

    @Test
    fun `payload field order is the server canonical order`() {
        // اپ payload را بازنویسی نمی‌کند؛ این تست فقط ثابت می‌کند فرمت fixture
        // همان ترتیب کانونیکال قرارداد است (device_id, expires_at, issued_at,
        // lease_uuid, quota_minutes, user_id, v).
        val keys = Regex("\"([a-z_]+)\":").findAll(realPayload).map { it.groupValues[1] }.toList()
        assertEquals(
            listOf("device_id", "expires_at", "issued_at", "lease_uuid", "quota_minutes", "user_id", "v"),
            keys
        )
    }
}
