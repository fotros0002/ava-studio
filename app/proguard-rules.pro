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
