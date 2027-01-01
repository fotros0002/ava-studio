# گزارش ممیزی نهایی (FINAL_AUDIT_REPORT) — مخزن اپلیکیشن AVA Studio

> مأموریت: تکمیل یکپارچه‌سازی AVA Studio و AVA License Server · تاریخ: 2027-01-01
> شاخهٔ ممیزی‌شده: `feat/license-server-integration` · این سند نسخهٔ سمت اپ است؛ نسخهٔ کامل دو-مخزنه + سمت سرور: `ava-license/docs/FINAL_AUDIT_REPORT.md`
> قاعده: هیچ موردی صرفاً از گزارش قبلی تأیید نشده؛ هر سطر با خواندن مستقیم سورس، grep، اجرای تست واقعی یا Run ID تأیید شده است.

## ۱. وضعیت واقعی Git (ثبت‌شده از API در این نشست)

| مورد | مقدار |
| --- | --- |
| مخزن | `fotros0002/ava-studio` (**public**) |
| شاخهٔ کاری | `feat/license-server-integration` @ tip (بستهٔ تحویل APK `e77ed18` + مستندات نهایی؛ PR مأموریت #8) |
| CI | authoritative: **Run 53079084914** (`e77ed18`) = success، هر ۳ job (android / production / release)؛ قبلی‌ها: 53014144837 و 53011870468 = success؛ دو شکست واسط production رفع و مستند شد (R8 `07b369a`، امضا `e77ed18`) |
| PR مأموریت | **#8** باز → `main` (عنوان: billing loop, OTP account UI, offline lease, production build) |

نکات Git:
- Working Tree محلی ایجنت در شروع مأموریت: سه فایل تغییرنیافته از session قبل (CI/CMake/NEON) — به stash و patch ذخیره شد؛ سرنخ‌هایش در شاخهٔ یکپارچه‌سازی پوشش داده شده بود.
- sandbox در میانهٔ مأموریت بازیابی شد (rollback)؛ کل محتوا از remote بازسازی شد — تاریخچهٔ push دست‌نخورده است.

## ۲. اجزای یکپارچه‌سازی — واقعاً در سورس (خواندن مستقیم در این نشست)

| جزء مأموریت | فایل واقعی | وضعیت ممیزی |
| --- | --- | --- |
| تنها کلاینت HTTP مرکزی | `core/network/ApiClient.kt` | ✔ هدرهای Accept/Bearer/X-Idempotency-Key؛ 401 → یک‌بار refresh با mutex (بدون حلقه)؛ پاک‌سازی نشست؛ NoNetwork → صف |
| پاکت استاندارد + Request ID | `core/network/ApiModels.kt` (`ApiOutcome`, `meta.request_id`, `meta.replay`) | ✔ تست با پاسخ‌های واقعی (`ApiEnvelopeParsingTest`) |
| نشست امن | `core/security/SessionManager.kt` | ✔ DataStore خصوصی؛ صفر فراخوانی Log در کل لایه (grep) |
| دستگاه پایدار | `core/device/DeviceIdProvider.kt` | ✔ UUIDv4 یک‌بار در DataStore |
| گیت billing + حلقهٔ مالی | `data/billing/TranscriptionBillingManager.kt` + `BillingGate` | ✔ gate=resume-or-reserve→entitlements سرور→reserve؛ finish idempotent؛ `recoverPending()` در استارت؛ fallback آفلاین فقط با lease معتبر |
| صف کاری کرش‌امن | `data/local/PendingJobsStore.kt` | ✔ RESERVED→COMPLETE_PENDING/FAIL_PENDING→DONE/FAILED_FINAL؛ `resultSaved` قبل از اعلام مالی |
| مجوز آفلاین | `data/local/OfflineLeaseStore.kt` + `core/security/OfflineLeaseVerifier.kt` | ✔ سقف/انقضا فقط از payload امضاشده؛ Ed25519 روی بایت‌های خام |
| Sync پس‌زمینه | `worker/UsageSyncWorker.kt` | ✔ CONNECTED + backoff؛ همان کلیدهای idempotent |
| UI حساب/ورود | `feature/account/LoginScreen.kt`, `AccountScreen.kt`, `AccountViewModel.kt` | ✔ فارسی RTL؛ Base URL قابل ویرایش (کمک debug)؛ همهٔ اعداد از سرور |
| Base URL | `ApiConfig` + `BuildConfig.DEFAULT_BASE_URL` | ✔ این نشست: debug→`http://10.0.2.2:8080` فقط debug؛ release→`https://ava.alihoseinian.ir` |
| Manifest/Gradle | `AndroidManifest.xml` + `app/build.gradle.kts` | ✔ INTERNET فقط برای ApiClient؛ netsec config؛ versionCode 6 / 1.4.0-alpha.2 |
| تست‌ها | ۹ فایل unit + ۱۴ فایل instrumented | ✔ 70/70 محلی (0 skip، شامل 8/8 E2E زنده‌HTTP)؛ CI emulator: گزارش‌های transcription/real-voice/live-stream/ui-evidence |
| CI | `.github/workflows/android-transcription.yml` | ✔ build+unit+emulator+artifact+prerelease+job `production` |
| APK موجود | `artifacts/android/ava-studio-1.4.0-alpha.1-26699b6-debug.apk` | ✔ خروجی همان Run 53011870468 |

## ۳. حفظ رفتار رایگان (ضد رگرسیون)

- `git diff 2be1990..HEAD --name-only` → **صفر** تغییر در `audio/`، ضبط، پخش، TinyASR، UI ضبط/پخش.
- ضبط/ذخیره/پخش بدون نشست/اعتبار کار می‌کنند؛ گیت billing فقط پیش از ASR (بعد از decode محلی و مدت دقیق) وارد می‌شود؛ پیام‌های فارسی شفاف برای NeedLogin/NeedCredit/OfflineBlocked.

## ۴. اصلاحات این نشست روی این مخزن

1. `d98c8df` — تفکیک سه محیط با `BuildConfig.DEFAULT_BASE_URL`؛ netsec config (main سخت‌گیر + overlay فقط-debug)؛ نسخهٔ 1.4.0-alpha.2؛ job CI `production` (keystore موقتِ job، بازبینی DEX ضد IP توسعه، APK+SHA-256)؛ قواعد R8 برای BC.
2. `07b369a` — **رفع شکست R8**: قواعد دستی kotlinx-serialization (`static **$Companion;` خط 28) minifyReleaseWithR8 را شکسته بود (Run 53041196836)؛ حذف شد — کتابخانه consumer rules خودش را دارد.
3. `e77ed18` — **رفع شکست امضای production**: PKCS12 با دو رمز متفاوت (store≠key) قابل امضا نبود (Run 53076502175)؛ یک رمز واحد برای store/key.
4. بستهٔ تحویل نهایی: `artifacts/android/AVA-Studio-Production-1.4.0-alpha.2-e77ed18.apk` + `SHA256SUMS.txt` (SHA-256 `2a984d2c…6896f8`، بازبینی مستقل: یکسان؛ DEX بدون IP توسعه، شامل دامنهٔ Production و TinyASR native؛ بلوک امضای v2/v3 حاضر) — منبع Run 53079084914 (سبز، ۳/۳ job).
5. `b087c2f`/`4773bf2` + کامیت نهایی — مستندات مأموریت + CHANGELOG + همین گزارش.

## ۵. چیزی که فقط در مستندات ادعا شده (محدودیت‌های ثبت‌شده)

- **امضای رسمی Release**: keystore رسمی در اختیار ایجنت نیست؛ APK Production با keystore موقت CI امضا می‌شود و به‌صورت شفاف «تست-نصب» معرفی می‌شود (`docs/RELEASE.md`).
- **Emulator محلی**: sandbox ایجنت KVM/SDK ندارد؛ شواهد Emulator فقط از Run ID واقعی CI است.
- **تأیید HTTPS از ایران**: از IP غیرایرانی timeout؛ باید هنگام نصب از هاست انجام شود.

## ۶. جمع‌بندی پذیرش

همهٔ الزامات سمت اپ (ApiClient واحد، refresh بدون حلقه، حلقهٔ billing کامل، صف کرش‌امن، lease آفلاین، UI، تفکیک Production، تست‌ها) با سورس واقعی و اجرای واقعی تأیید شد؛ APK Production از Run سبز CI تحویل می‌شود (`docs/integration/FINAL_TEST_EVIDENCE.md`).
