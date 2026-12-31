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

# kotlinx.serialization: generated serializers are found reflectively by name
# fallback paths (KSP output is direct-referenced, this is defense in depth).
-keepclassmembers @kotlinx.serialization.Serializable class ** {
    static **$Companion;
    static *** Companion;
}
-keepclasseswithmembers class **$$serializer { *; }
-keepclassmembers class * implements kotlinx.serialization.KSerializer { *; }
-keep,includedescriptorclasses class com.ava.studio.**$$serializer { *; }

# OkHttp / Okio ship their own consumer rules; silence remaining warnings.
-dontwarn okhttp3.**
-dontwarn okio.**
