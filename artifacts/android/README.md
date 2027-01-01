# artifacts/android — APKهای بیلد واقعی

این پوشه APKهای تولیدشده از بیلد واقعی GitHub Actions (`android-transcription.yml`
— NDK 26.1.10909125 + cargo-ndk 4.1.2 + Rust stable) را نگه می‌دارد.

## ۱) APK Production — مأموریت یکپارچه‌سازی (تحویل نهایی)

- **فایل:** `AVA-Studio-Production-1.4.0-alpha.2-e77ed18.apk` (14.85 MB)
- **SHA-256:** `2a984d2cd06200a7d7f2e740b35e17783da9d641e34bc4e907c35d29d16896f8` (هم‌خوان با `SHA256SUMS.txt` تولیدی CI — بازبینی مستقل: یکسان)
- **Version:** `1.4.0-alpha.2` / versionCode **6** · Application ID: `com.ava.studio` (تغییر نکرده)
- **منبع:** Run **53079084914** (push `e77ed18`، 2027-01-01) — هر سه job سبز: `android` (build+unit 70/70+emulator) · **`production`** (assembleRelease + بازبینی DEX) · `release`
- **Base URL پیش‌فرض (release):** `https://ava.alihoseinian.ir` → API base `https://ava.alihoseinian.ir/api/v1`
- **بازبینی مستقل APK (این نشست):**
  - DEX شامل `ava.alihoseinian.ir` ✔ · بدون `10.0.2.2` / `http://127.0.0.1:` / `http://localhost` ✔
  - TinyASR در APK: `lib/arm64-v8a/libava_transcription.so` + `libava_mp3.so` ✔ (۳ ABI)
  - بلوک امضای v2/v3 (`APK Sig Block 42`) ✔
- **امضا (شفاف):** keystore موقتِ همان اجرای CI (PKCS12، alias `ava_ci`، validity 30 روز؛ هرگز commit نمی‌شود) — **امضای رسمی Release نیست**؛ امضای رسمی با keystore مالک (سازوکار env در CI آماده است).
- **نصب:** `adb install -r AVA-Studio-Production-1.4.0-alpha.2-e77ed18.apk`

## ۲) APK Debug (مرجع قبلی 1.4.0-alpha.1)

- `ava-studio-1.4.0-alpha.1-26699b6-debug.apk` (36.7 MB) — خروجی Run 53011870468
  (commit `26699b6`)؛ Base URL پیش‌فرض `http://10.0.2.2:8080` (فقط debug)؛
  خلاصهٔ بیلد در `docs/integration/ANDROID_BUILD_AND_TESTS.md`.

## منابع

- شاخهٔ کاری: `feat/license-server-integration` · PR مأموریت: **#8**
- جزئیات آزمون و Run IDها: `docs/integration/FINAL_TEST_EVIDENCE.md`
- پیکربندی Production: `docs/integration/PRODUCTION_CONFIGURATION.md`
