# گزارش نهایی یکپارچه‌سازی — AVA Studio ↔ AVA License Server

> مأموریت نهایی · تاریخ: 2027-01-01 · شاخهٔ اپ: `feat/license-server-integration` · شاخهٔ سرور: `feat/complete-license-server`
> شواهد آزمون: `docs/integration/FINAL_TEST_EVIDENCE.md` · امنیت: `docs/integration/SECURITY_FINAL_REPORT.md` · پیکربندی: `docs/integration/PRODUCTION_CONFIGURATION.md`

## ۱. معماری نهایی اتصال

```
┌─ AVA Studio (Android) ─────────────────────────────┐      ┌─ AVA License Server (PHP 8.1+/MariaDB) ─┐
│ audio/ (ضبط/پخش — رایگان و نامحدود، بدون تغییر)     │      │  routes/api.php (+usage/billing/offline) │
│ feature/transcription/TinyASR (پردازش 100% محلی)   │      │  Controllers/Api/* ← ApiAuthMiddleware   │
│ data/billing/TranscriptionBillingManager (BillingGate)│HTTPS│   +ActiveDeviceMiddleware               │
│ data/remote/ApiClient + ApiService (تک کلاینت)     │◄────►│  Services: Auth/Device/License/Wallet/   │
│ data/local/PendingJobsStore + OfflineLeaseStore    │ JSON │  Usage/Subscription/Bazaar/OfflineLease  │
│ core/security/SessionManager + OfflineLeaseVerifier│      │  Crypto (Ed25519) + Idempotency (UNIQUE) │
│ core/device/DeviceIdProvider (UUID پایدار)          │      │  storage/keys/offline_sign.key (فقط سرور)│
│ worker/UsageSyncWorker (WorkManager)               │      └──────────────────────────────────────────┘
└────────────────────────────────────────────────────┘
```

- **تنها کلاینت HTTP**: `core/network/ApiClient.kt` — پاکت استاندارد، `Authorization: Bearer`، `X-Idempotency-Key`، `X-Request-Id`، 401 → یک‌بار refresh (mutex، بدون حلقه) → پاک‌سازی نشست.
- **قرارداد**: `ava-license/docs/integration/API_CONTRACT.md` — اپ از آن به‌عنوان مرجع ساخته شد؛ Endpointها ۱:۱ با `routes/` سرور مطابق‌اند (inventory در ممیزی).
- **حلقهٔ billing** (هستهٔ مأموریت): `gate()` (resume-or-reserve + entitlements سرور + fallback آفلاین با lease) → پردازش TinyASR کاملاً محلی → `finish()` (complete/fail با کلید idempotent) → `recoverPending()` در استارت → `UsageSyncWorker` با CONNECTED+backoff.
- **آفلاین**: lease امضاشدهٔ Ed25519 — سقف/انقضا فقط از payload امضاشده؛ صف رویداد روی دیسک؛ sync دسته‌ای ≤200 با `batch_uuid` یکتا (ضد Replay).
- **محیط‌های بیلد**: debug (emulator/10.0.2.2) و release (`https://ava.alihoseinian.ir`) با `BuildConfig.DEFAULT_BASE_URL` + Network Security Config تفکیک‌شده — IP توسعه هرگز در release نیست.
- **حفظ رفتار رایگان**: ضبط/ذخیره/پخش هیچ تغییری نکرده‌اند؛ مسیر billing فقط قبل از ASR (پس از decode محلی و دانستن مدت دقیق) وارد می‌شود؛ بدون نشست/اعتبار، خطای شفاف فارسی — نه قطع ضبط.

## ۲. تغییرات هر مخزن در این مأموریت

### ava-studio (`feat/license-server-integration`)
کامیت‌های پایهٔ یکپارچه (قبل از این نشست): `4303802` docs/contract، `449ec33` network core، `9beed7e` billing loop، `8130936` UI حساب، `24943b5` آزمون‌ها، `30af5bf` سبزسازی compile/test، `ab03dc2` CI، `b38506c` release/security docs، `9aa08fe` version-catalog، `26699b6` BillingGate seam، `2be1990` APK artifacts.

کامیت این نشست (مأموریت §6 — دامنهٔ Production):
- تفکیک محیط با `BuildConfig.DEFAULT_BASE_URL` (debug→10.0.2.2:8080 فقط debug؛ release→دامنهٔ Production) در `app/build.gradle.kts` + `core/network/ApiClient.kt`.
- `network_security_config` (main سخت‌گیر + overlay فقط-debug) + اتصال به Manifest.
- نسخهٔ `1.4.0-alpha.2` / versionCode 6.
- job CI `production`: assembleRelease با keystore موقتِ همان job (هرگز commit نمی‌شود) + بازبینی DEX ضد IP توسعه + artifact `AVA-Studio-Production-*.apk` + SHA-256.
- قواعد R8 برای BouncyCastle/kotlinx-serialization/OkHttp.

### ava-license (`feat/complete-license-server`)
- کامیت کد این مأموریت قبلاً در شاخه بود (contract/envelope `24d2a8e`، PHP 8.4 `51325f6`، TTL `68c61f9`، شبیه‌ساز `4cd3994`) — در این نشست **مجدداً اجرا و سبز شد**.
- کامیت مستندات این نشست `6708ed1`: `docs/reports/FINAL_BACKEND_VALIDATION.md` (شواهد واقعی) + `docs/FINAL_AUDIT_REPORT.md` + `docs/integration/DEPLOYMENT_HANDOFF.md` (بستهٔ نصب).

## ۳. نتایج واقعی تست‌ها (خلاصه — جزئیات در FINAL_TEST_EVIDENCE)

| مجموعه | نتیجه | منبع |
| --- | --- | --- |
| Backend DB Suite | 84/84 | اجرای این نشست (PHP 8.4.29 + MariaDB 11.8.10) |
| Backend HTTP Suite | 34/34 | اجرای این نشست (HTTP واقعی، دو پایهٔ مسیر) |
| Backend E2E | 14/14 | اجرای این نشست |
| شبیه‌ساز اپ (۱۹ گام) | 13/13 | اجرای این نشست |
| PHP Lint | 99 فایل / 0 خطا | اجرای این نشست |
| اپ — Unit | 70/70 + E2E زنده‌HTTP (حسب محیط) | CI run واقعی + اجرای محلی این نشست |
| اپ — Emulator E2E | آورده در Run ID واقعی CI | GitHub Actions API |
| APK Production | artifact CI + SHA-256 | GitHub Actions |

## ۴. وضعیت GitHub Actions (تأیید از API — Run ID واقعی)

- `53079084914` — **success (هر ۳ job)** — push `e77ed18` (2027-01-01): android (build + unit + emulator) · **production** (assembleRelease + بازبینی DEX + APK/SHA-256) · release — ۱ این run منبع APK تحویلی است
- `53014144837` / `53011870468` — success — pushهای `2be1990`/`26699b6` (build+unit+emulator)
- دو شکست واسط production job شفاف مستند و رفع شد: R8 قاعدهٔ دستی kotlinx (`07b369a`) و PKCS12 دو-رمزی (`e77ed18`) — جدول کامل در `docs/integration/FINAL_TEST_EVIDENCE.md` §3
- مخزن سرور (private): Actions به علت اتمام دقیقه‌های حساب اجرا نمی‌شود (۱۴/۱۴ صفر-job) — تست معادل مستقل ۱۵۰/۱۵۰ اجرا شد؛ جزئیات در `ava-license/docs/reports/FINAL_BACKEND_VALIDATION.md` §5

## ۵. موارد باقی‌مانده (نیازمند اقدام انسانی/مرحلهٔ بعد)

1. **نصب سرور روی هاست** — توسط ایجنت لوکال با `DEPLOYMENT_HANDOFF` (خارج از scope این مأموریت طبق §1).
2. **تأیید HTTPS از داخل شبکهٔ ایران** — از sandbox غیرایرانی ممکن نشد (DNS سبز؛ اتصال timeout).
3. **Keystore رسمی Release** — مالک باید keystore رسمی بسازد؛ CI سازوکار env آماده دارد (متغیرهای `AVA_SIGN_*` به‌صورت Secret). APK تحویلی با keystore موقت CI امضا شده و شفاف «تست-نصب» معرفی می‌شود.
4. **چرخش PAT چت** — توکن ارائه‌شده در چت پس از پایان مأموریت باید revoke شود.
