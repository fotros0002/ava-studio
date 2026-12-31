# Android Build & Test Evidence — License Server Integration

شاخه: `feat/license-server-integration` — آخرین اجرا در محیط ایجنت (sandbox).

## ۱. محیط بیلد محلی (ایجنت)

| مؤلفه | مقدار |
|---|---|
| JDK | OpenJDK 21.0.13 (jre-headless + jdk-headless از بسته‌های Debian) |
| Android SDK | cmdline-tools 12.0 + platform-tools + `platforms;android-35` + `build-tools;35.0.0` |
| Gradle | 8.9 (wrapper) — AGP 8.6.1، Kotlin 2.0.21، KSP 2.0.21-1.0.27 |
| محدودیت سخت‌افزاری | 2 vCPU / 4GB RAM / فضای دیسک محدود → **NDK + Rust برای بیلد نیتیو TinyASR در sandbox جا نمی‌شود**؛ بیلد کامل APK (شامل نیتیو) در **GitHub Actions** اجرا می‌شود (`android-transcription.yml` — همان pipeline پیشین با NDK 26.1.10909125 + cargo-ndk 4.1.2) و آرتیفکت واقعی APK از همان‌جا تولید و در `artifacts/android/` قرار می‌گیرد. |

## ۲. نتایج واقعی اجرا

```
./gradlew :app:compileDebugKotlin  → BUILD SUCCESSFUL
./gradlew :app:testDebugUnitTest   → BUILD SUCCESSFUL
```

خلاصهٔ تست‌ها (JVM unit — شامل E2E واقعی HTTP):

| کلاس | نتیجه |
|---|---|
| `core.security.OfflineLeaseVerifierTest` | ۷/۷ ✔ — تأیید امضای Ed25519 با fixture **واقعی سرور** (payload/signature/public_key از پاسخ HTTP واقعی)؛ payload/امضا/کلید دستکاری‌شده رد می‌شود |
| `core.network.ApiEnvelopeParsingTest` | ۹/۹ ✔ — پاکت استاندارد + DTOها با پاسخ‌های واقعی ثبت‌شدهٔ سرور؛ صفحه‌بندی transactions از envelope.meta؛ تاریخ Tehran |
| `data.billing.BillingFlowTest` | ۱۰/۱۰ ✔ — گیت/رزرو/complete/fail/صف پس از قطعی/بازیابی کرش/سقف آفلاین با سقفِ خوانده‌شده از payload امضاشده |
| `AvaServerHttpE2ETest` | ۸/۸ ✔ — **E2E واقعی HTTP** کد کلاینت اپ در برابر سرور لایسنس واقعی در حال اجرا؛ ۹ سناریوی مأموریت (ورود OTP، خواندن مالی، تبدیل موفق هدیه ۵→۴، تبدیل ناموفق با بازگشت کامل، replay idempotent بدون دوبارکسر، مجوز آفلاین+sync، ثبت دستگاه idempotent، چرخش/ابطال توکن، پرداخت Mock +۳۰۰ دقیقه). بدون سرور → skip خودکار |
| تست‌های پیشین (TextExport/ModelPrep/TimeUtils/SegmentsJson/AudioFormat) | ۳۶/۳۶ ✔ |

مجموع: **۷۰/۷۰ سبز** — خروجی XML در `app/build/test-results/testDebugUnitTest/`.

## ۳. اجرای سمت سرور (همین commit ها)

```
php tests/run.php                 → ۸۴/۸۴ (Unit 21 + Integration+Security 63)
php tests/run-http.php            → ۳۴/۳۴ (۳۳ قبلی + تست رگرسیون TTL طولانی)
php tools/e2e.php http://127.0.0.1:8080   → ۱۴/۱۴
php tools/android-client-sim.php …        → ۱۳/۱۳ (سناریوی ۱۹ گامی)
```

محیط سرور: PHP 8.4.29 (pdo_mysql/sodium/curl/mbstring) + MariaDB 11.4.5 — HTTP واقعی با `php -S` + `tools/dev-router.php` (هیچ فراخوانی مستقیم کلاس PHP جای HTTP استفاده نشده است).

## ۴. فرآیند APK

1. Push این شاخه → GitHub Actions (`android-transcription.yml`) → `assembleDebug` با NDK/cargo-ndk → آرتیفکت `app-debug.apk`.
2. همین‌طور `assembleRelease`/در صورت فعال بودن مسیر release در workflow.
3. APKهای دانلود‌شده از آرتیفکت‌های CI در `artifacts/android/` commit می‌شوند (نام فایل شامل SHA کوتاه commit).
4. بیلد release در CI فقط `assembleDebug` را تضمین می‌کند؛ برای release امضاشده، keystore لازم است (خارج از این مأموریت — `docs/RELEASE.md`).

## ۵. Emulator (مأموریت §15)

در sandbox هیچ `/dev/kvm` وجود ندارد و نصب system-image/emulator روی همین دیسک ممکن نیست؛
به جای آن E2E واقعی HTTP با **همان کد کلاینت اپ** (OkHttp/DTO/repositories/billing) اجرا شد
(بند ۲). برای اجرای UI واقعی: emulator میزبان با `AVA_SERVER=http://10.0.2.2:8080` —
همان آدرسِ پیش‌فرض build — آمادهٔ تست است؛ APK بخش ۴ روی هر emulator/device نصب می‌شود.

## ۶. نتایج بیلد CI نهایی (مأموریت §13/§15)

- Run: `53011870468` روی commit `26699b6` (شاخهٔ `feat/license-server-integration`) — **success**
- `assembleDebug` با NDK 26.1.10909125 + cargo-ndk 4.1.2 + Rust stable → `app-debug.apk` (۳۶.۷MB) →
  `artifacts/android/ava-studio-1.4.0-alpha.1-26699b6-debug.apk`
- job دوم (`release`) هم سبز — ساخت release (بدون امضا؛ keystore خارج از دامنهٔ مأموریت است)
- Unit روی CI: **۷۰ تست، ۰ شکست** — شامل ۸ تست E2E واقعی که بدون سرور با Assume به‌درستی skip شدند
- Emulator instrumented (مأموریت §15 — **اجرا شد روی emulator واقعی CI**):
  `transcription_report.json` (رونویسی فارسی واقعی روی دستگاه)،
  `live_stream_report.json` (نشست استریم زنده)، `real_voice_report.json` (EXECUTED)،
  `ui_evidence_report.json` + اسکرین‌شات‌های UI (home/record/files/more)
