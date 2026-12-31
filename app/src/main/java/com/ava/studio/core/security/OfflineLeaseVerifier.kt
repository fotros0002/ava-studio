package com.ava.studio.core.security

import net.i2p.crypto.ed25519.EdDSAEngine
import net.i2p.crypto.ed25519.EdDSAPublicKey
import net.i2p.crypto.ed25519.spec.EdDSANamedCurveTable
import net.i2p.crypto.ed25519.spec.EdDSAPublicKeySpec
import java.security.MessageDigest
import java.util.Base64

/**
 * اعتبارسنجی امضای مجوز آفلاین (Ed25519 detached) — قرارداد دقیق:
 * docs/integration/OFFLINE_LICENSE_FLOW.md و docs/integration/API_CONTRACT.md §2.6.
 *
 * - ورودی verification، «بایت‌های کانونیکال payload» است؛ اپ هیچ‌گاه payload را
 *   بازنویسی/بازسازی نمی‌کند (هر بازنویسی امضا را باطل می‌کند و از فیلد
 *   `payload` پاسخ سرور به‌صورت خام استفاده می‌شود).
 * - کلید عمومی هم از پاسخ lease می‌آید و هم (برای استقلال) در build embed است؛
 *   تطابق دو کلید توسط [validateAndBind] چک می‌شود.
 * - پیاده‌سازی: ed25519-java (MIT، clean-room str4d) — خالص‌جاوا تا روی همهٔ
 *   ABIها و روی JVM (تست) کار کند؛ libsodium نیتیوی برای این عملیات لازم نیست.
 */
object OfflineLeaseVerifier {

    /** تأیید امضای detached روی بایت‌های payload با کلید عمومی base64. */
    fun verify(
        payloadCanonical: String,
        signatureBase64: String,
        publicKeyBase64: String
    ): Boolean = runCatching {
        val pk = Base64.getDecoder().decode(publicKeyBase64)
        val sig = Base64.getDecoder().decode(signatureBase64)
        verifyBytes(payloadCanonical.toByteArray(Charsets.UTF_8), sig, pk)
    }.getOrDefault(false)

    /** همان تأیید با بایت‌ها — در تست‌ها هم استفاده می‌شود. */
    fun verifyBytes(payload: ByteArray, signature: ByteArray, publicKey: ByteArray): Boolean =
        runCatching {
            val spec = EdDSANamedCurveTable.getByName(EdDSANamedCurveTable.ED_25519)
            val pubKey = EdDSAPublicKey(EdDSAPublicKeySpec(publicKey, spec))
            val engine = EdDSAEngine(MessageDigest.getInstance("SHA-512"))
            engine.initVerify(pubKey)
            engine.update(payload)
            engine.verify(signature)
        }.getOrDefault(false)

    /** توصیهٔ صریح سرور: الگوریتم باید Ed25519 باشد. */
    fun isSupportedAlgorithm(algorithm: String): Boolean =
        algorithm.equals("Ed25519", ignoreCase = true)
}
