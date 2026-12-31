package com.ava.studio.core.security

import org.bouncycastle.crypto.params.Ed25519PublicKeyParameters
import org.bouncycastle.crypto.signers.Ed25519Signer
import java.util.Base64

/**
 * اعتبارسنجی امضای مجوز آفلاین (Ed25519 detached) — قرارداد دقیق:
 * docs/integration/OFFLINE_LICENSE_FLOW.md و docs/integration/API_CONTRACT.md §2.6.
 *
 * - ورودی verification، «بایت‌های کانونیکال payload» است؛ اپ هیچ‌گاه payload را
 *   بازنویسی/بازسازی نمی‌کند (هر بازنویسی امضا را باطل می‌کند و فیلد `payload`
 *   پاسخ سرور به‌صورت خام استفاده می‌شود).
 * - کلید عمومی هم از پاسخ lease می‌آید و هم (برای استقلال) در build embed است.
 * - پیاده‌سازی: BouncyCastle Ed25519Signer (خالص‌جاوا؛ روی همهٔ ABIها و روی
 *   JVM تست‌ها کار می‌کند) — پیاده‌سازی معتبر و مستقل از libsodium نیتیو.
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
            if (publicKey.size != 32 || signature.size != 64) return@runCatching false
            val verifier = Ed25519Signer()
            verifier.init(false, Ed25519PublicKeyParameters(publicKey, 0))
            verifier.update(payload, 0, payload.size)
            verifier.verifySignature(signature)
        }.getOrDefault(false)

    /** قرارداد صریح سرور: الگوریتم باید Ed25519 باشد. */
    fun isSupportedAlgorithm(algorithm: String): Boolean =
        algorithm.equals("Ed25519", ignoreCase = true)
}
