# artifacts/android — APKهای بیلد واقعی

این پوشه APKهای تولیدشده از بیلد واقعی GitHub Actions (`android-transcription.yml`
— NDK 26.1.10909125 + cargo-ndk 4.1.2 + assembleDebug) را نگه می‌دارد.

نام فایل: `ava-studio-<versionName>-<sha>.apk`

- منبع: آرتیفکت اجرای workflow روی شاخهٔ `feat/license-server-integration`
- اجرای مرجع این مأموریت: بیلد روی commit `ab03dc2..` (خلاصهٔ run در
  `docs/integration/ANDROID_BUILD_AND_TESTS.md`)
- نصب: `adb install -r app-debug.apk` — Base URL پیش‌فرض `http://10.0.2.2:8080`
  (emulator)؛ در Settings → حساب کاربری → «آدرس سرور» قابل تغییر است.
