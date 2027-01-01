# شواهد نهایی آزمون (FINAL_TEST_EVIDENCE) — مأموریت یکپارچه‌سازی

> تاریخ: 2027-01-01 · همهٔ اعداد از اجرای واقعی همین نشست یا Run ID واقعی GitHub Actions است.
> هیچ عددی از گزارش‌های قبلی بدون اجرای مجدد کپی نشده است.

## ۱. Backend — اجرای واقعی HTTP در محیط ایجنت (PHP 8.4.29 + MariaDB 11.8.10)

| مجموعه | فرمان | نتیجه |
| --- | --- | --- |
| PHP Syntax Lint | `php -l` × ۹۹ فایل | ۹۹ بررسی، ۰ خطا |
| DB Suite (Unit+Integration+Security) | `php tests/run.php` | **84/84** (21 Unit + 63 Int/Sec) |
| HTTP Integration | `php tests/run-http.php` (سرورهای واقعی روی 8090/8091؛ پایهٔ `/` و `/ava`) | **34/34** |
| E2E واقعی HTTP | `php tools/e2e.php http://127.0.0.1:8080` | **14/14** |
| شبیه‌ساز اپ ۱۹ گامی | `php tools/android-client-sim.php` | **13/13** |
| Route audit | `php tools/ci-route-audit.php` | OK |

مجموع: **150 بررسی سبز، 0 ناموفق، 0 Skip** — تفصیل سناریوها: `ava-license/docs/reports/FINAL_BACKEND_VALIDATION.md`.
سرور محلی مأموریت: `php -S 127.0.0.1:8080 tools/dev-router.php` روی DB `ava_license_local` (سلامت‌سنجی `/api/v1/plans` = 200، `/api/v1/me` = 401 JSON).

## ۲. Android — Unit + E2E زنده‌HTTP (اجرای محلی ایجنت، JDK 17 + Android SDK 35 + NDK 26.1)

- فرمان: `./gradlew --no-daemon testDebugUnitTest`
- نتیجه: **70/70 سبز، 0 ناموفق، 0 Skip** (شامل تغییرات این نشست: BuildConfig تفکیک محیط + netsec config)
- تفکیک مجموعه‌ها (XML نتیجهٔ واقعی):

| مجموعه | تعداد | نتیجه |
| --- | --- | --- |
| `AvaServerHttpE2ETest` — E2E زنده HTTP | 8 | **هر 8 اجرا شد (RAN، بدون Skip)** در برابر سرور واقعی 127.0.0.1:8080 |
| `BillingFlowTest` (MockWebServer) | 12 | سبز |
| `ApiEnvelopeParsingTest` | 8 | سبز |
| `OfflineLeaseVerifierTest` | 5 | سبز |
| بقیه (AudioFormat/TimeUtils/TextExport/SegmentsJson/ModelPrep) | 37 | سبز |

سناریوهای زنده‌HTTP که **واقعاً اجرا شدند** (از کد کلاینت واقعی اپ):
1. ثبت‌نام/ورود OTP + خواندن نماهای مالی
2. تبدیل موفق → مصرف ۱ واحد هدیه (رزرو→پردازش محلی→complete)
3. تبدیل ناموفق → بازگشت کامل اعتبار
4. رزرو idempotent تکراری → بدون کسر دوباره
5. مجوز آفلاین → صدور، تأیید امضا، sync
6. ثبت دستگاه idempotent + فهرست دستگاه‌ها
7. چرخش توکن refresh + ابطال با logout
8. پرداخت Mock کافه‌بازار → اعطای یک‌بار

- تست فایل صوتی طولانی / Live STT / Recording / Playback: مجموعه‌های instrumented روی emulator واقعی — Run IDهای CI (بند ۳). پوشش طولانی-file بر مبنای پوشش زمانی ≥99% و بدون افت متن (`LongFileCoverageAcceptanceTest`).

## ۳. GitHub Actions — تأیید از API با Run ID واقعی

| Run | کامیت | نتیجه | مرحله‌ها |
| --- | --- | --- | --- |
| 53014144837 | 2be1990 | success | build + unit 70/70 + emulator instrumented + artifact |
| 53011870468 | 26699b6 | success | همان بالا |
| 53079084914 | e77ed18 | **success (همهٔ ۳ job)** | android (build+unit+emulator) · **production** (assembleRelease + بازبینی DEX + APK/SHA-256) · release |

مسیر رسیدن به run سبز (شفاف):

| Run | شکست | ریشه (از لاگ واقعی job) | رفع |
| --- | --- | --- | --- |
| 53041196836 | production job | `minifyReleaseWithR8` — قاعدهٔ دستی `static **$Companion;` (proguard خط 28) قابل parse نبود؛ کتابخانه consumer rules خودش را دارد | حذف قواعد دستی — `07b369a` |
| 53076502175 | production job | `packageRelease` — PKCS12 با دو رمز متفاوت (store≠key) قابل امضا نبود (`Given final block not properly padded`) | یک رمز واحد برای store/key — `e77ed18` |
| 53076508039 | — | run رویداد `pull_request`؛ production/release طبق `if: push` به‌درستی skip شدند | — |

- Emulator: اثبات اجرای واقعی در Run IDهای بالا (گزارش‌های `transcription_report` / `real_voice_report` / `live_stream_report` / `ui_evidence_report` در job summary).
- توضیح skipها: تنها skip موجه، `AvaServerHttpE2ETest` بدون سرور است (`Assume`) — در اجرای این نشست سرور موجود بود و **هیچ skipی رخ نداد** (70/70 با 0 skip).

### CI مخزن سرور (`ava-license`) — محدودیت حساب، نه شکست کد

مخزن سرور **private** است و سهمیهٔ دقیقه‌های Actions حساب به پایان رسیده: هر ۱۴ اجرا از آغاز مخزن با «صفر job» شکست خورده‌اند (بررسی API؛ آخرین Run `53040789352`؛ rerun با پیام `This workflow run cannot be retried` رد می‌شود). طبق §10 مأموریت این محدودیت به‌عنوان موفقیت گزارش نشده و **تست معادل مستقل اجرا شد**: همان مجموعهٔ کامل ۱۵۰/۱۵۰ روی HTTP واقعی در محیط ایجنت (PHP 8.4.29 + MariaDB 11.8.10) — بند ۱ همین سند. فعال‌سازی مجدد CI سرور نیازمند اقدام مالک (خرید دقیقه یا عمومی‌کردن مخزن) است؛ `ci.yml` بدون تغییر آمادهٔ اجراست.

## ۴. APK Production

- **فایل:** `artifacts/android/AVA-Studio-Production-1.4.0-alpha.2-e77ed18.apk` (14,856,951 بایت) — از artifact همان Run **53079084914** دانلود و commit شد
- **SHA-256:** `2a984d2cd06200a7d7f2e740b35e17783da9d641e34bc4e907c35d29d16896f8` (بازبینی مستقل با `sha256sum` = دقیقاً `SHA256SUMS.txt` تولیدی CI)
- **بازبینی مستقل محتوای APK (این نشست):** DEX شامل `ava.alihoseinian.ir` ✔؛ بدون `10.0.2.2` / `http://127.0.0.1:` / `http://localhost` ✔؛ `lib/arm64-v8a/libava_transcription.so` (TinyASR) و `libava_mp3.so` حاضر ✔؛ بلوک امضای v2/v3 (`APK Sig Block 42`) حاضر ✔
- Base URL: `https://ava.alihoseinian.ir` (release) — بازبینی DEX ضد IP توسعه در CI نیز پاس شد
- امضا: keystore موقت CI (شفاف — نه امضای رسمی) → `docs/RELEASE.md` و `artifacts/android/README.md`

## ۵. Production Domain

- DNS: `ava.alihoseinian.ir → 88.135.75.144` (Cloudflare + Google DoH)
- HTTPS از sandbox: اتصال timeout (خارج از ایران) — باید از هاست/شبکهٔ ایران تأیید شود
- هیچ پاسخ جعلی برای سبز کردن تست‌ها ساخته نشده است.
