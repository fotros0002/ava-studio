# AVA Studio ProGuard rules

# Native MP3 encoder bridge (accessed from JNI)
-keep class com.ava.studio.audio.encoding.** { *; }
-keepclassmembers class com.ava.studio.audio.encoding.** { *; }

-keepclasseswithmembernames class * {
    native <methods>;
}

# kotlinx.coroutines
-dontwarn kotlinx.coroutines.**

# Media3 / ExoPlayer
-dontwarn androidx.media3.**

# ── License-server integration (release build, mission §11) ──────────────
# BouncyCastle Ed25519 (lightweight API used directly by OfflineLeaseVerifier;
# BC also touches some metadata reflectively → keep the crypto core).
-keep class org.bouncycastle.crypto.signers.Ed25519Signer { *; }
-keep class org.bouncycastle.crypto.params.Ed25519PublicKeyParameters { *; }
-keep class org.bouncycastle.crypto.CipherParameters { *; }
-dontwarn org.bouncycastle.**

# kotlinx.serialization 1.7.x ships its own consumer rules
# (META-INF/proguard/kotlinx-serialization.proguard) that cover the
# generated $$serializer classes and Companion accessors. Hand-written
# rules here caused an R8 parse failure at release minification
# (CI run 53041196836, :app:minifyReleaseWithR8, line 28) — do NOT
# re-add them.

# OkHttp / Okio ship their own consumer rules; silence remaining warnings.
-dontwarn okhttp3.**
-dontwarn okio.**
