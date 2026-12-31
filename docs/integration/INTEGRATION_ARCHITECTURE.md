# Integration Architecture — AVA Studio ↔ AVA License Server

> مأموریت: یکپارچه‌سازی واقعی اپ اندروید AVA Studio با سرور لایسنس PHP، بدون از دست دادن
> استقلال محلی ضبط/ذخیره/پخش و بدون توقف «ضبط رایگان و نامحدود».

## 0. وضعیت واقعی مخزن‌ها (بررسی‌شده با GitHub API — بدون حدس)

| Repo | شاخه | پایه این مأموریت | یادداشت |
|---|---|---|---|
| `fotros0002/ava-license` (PHP, private) | `feat/complete-license-server` | `24d2a8e` (مرجع مأموریت — روی remote تأیید شد) + `51325f6` (وصله سازگاری PHP 8.4 این مأموریت) | قرارداد رسمی + پاکت استاندارد + تست‌ها همگی در همین commit |
| `fotros0002/ava-studio` (Android) | `feat/license-server-integration` | `5b50ccf` = نوک `feat/offline-transcription-tinyasr` | شاخه از آخرین وضعیت رونویسی ساخته شد تا پیپلاین TinyASR حفظ شود |

- نام مالک «fotros0000» در متن مأموریت **روی GitHub وجود ندارد**؛ مالک واقعی هر دو مخزن `fotros0002` است (تأییدشده با API).
- قرارداد از سمت سرور مرجع است؛ اپ هیچ چیز از قرارداد را تغییر نمی‌دهد → `API_CONTRACT.md`.

## 1. اصول تغییرناپذیر

1. **ضبط/ذخیره/پخش کاملاً محلی و آفلاین می‌ماند** — لایه `audio/**` دست‌نخورده؛ ضبط بدون حساب کاربری و بدون اینترنت همیشه کار می‌کند.
2. **هیچ بایت صوتی، بافر، transcript یا متنی به سرور نمی‌رود** — فقط `job_uuid`، `duration_seconds`، `source_type` و وضعیت.
3. **سرور مرجع محاسبات تجاری است** — اپ محاسبه تجاری انجام نمی‌دهد؛ فقط `can_transcribe` را می‌پرسد و نتیجه را اعمال می‌کند.
4. **عملیات مالی بدون تأیید سرور نهایی نمی‌شود** — رزرو/کسر/ثبت خرید فقط با پاسخ HTTP معتبر قطعی می‌شود.
5. **توقف شاخه‌های دیگر ممنوع** — `main` دست‌نخورده؛ کار فقط روی `feat/license-server-integration`؛ commitهای کوچک معنایی + push فوری.

## 2. معماری لایه‌ای اپ (فقط لایه‌های جدید؛ لایه‌های موجود حفظ شده‌اند)

```
feature/
  account/        ← UI جدید: Login (OTP)، Account (پروفایل/لایسنس/کیف/دستگاه/آفلاین)
  transcription/  ← موجود + نقطه اتصال واحد به BillingGate
core/
  network/        ← ApiClient مرکزی (OkHttp)، پاکت پاسخ، AuthInterceptor،
                    تازه‌سازی 401→refresh→retry-یک‌بار، Idempotency، X-Request-Id
  security/       ← TokenStore (DataStore)، OfflineLeaseVerifier (Ed25519)
  device/         ← DeviceIdProvider (UUIDv4 پایدار در DataStore، بدون IMEI)
data/
  remote/         ← DTOهای @Serializable + ApiService واحد (بدون client دوم)
  local/          ← PendingJobsStore + OfflineLeaseStore + صف رویداد آفلاین (DataStore JSON)
  repository/     ← ApiAuthRepository، ApiAccountRepository، ApiUsageRepository،
                    ApiPaymentRepository، ApiOfflineRepository
domain/           ← مدل‌های حساب/کیف/لایسنس + قراردادهای repository
worker/           ← UsageSyncWorker (@HiltWorker، NetworkType.CONNECTED، backoff)
audio/            ← دست‌نخورده
```

- **یک API Client**: همه درخواست‌ها از `core/network/ApiClient` می‌روند؛ interceptor توکن و رفرش را سرو می‌کند.
- **توکن**: فقط در DataStore خصوصی اپ (`ava_session`)؛ در لاگ/ANR/crash گزارش نمی‌رود.
- **Device UUID**: یک‌بار تولید و پایدار؛ فرم^[A-Za-z0-9_\-.:]{6,64}$ مطابق Validator سرور.

## 3. حلقه billing تبدیل صوت (هسته مأموریت)

```
startFromUri / startFromRecording / resume
        │
        ▼
┌─ BillingGate.canStart(sourceType, durationSeconds, recordingId?) ─┐
│ 1) pending job همین recording → reuse همان job_uuid (بدون رزرو دوباره) │
│ 2) بدون نشست → NEED_LOGIN  (UI: ورود)                              │
│ 3) آنلاین → GET /entitlements.can_transcribe?                       │
│      ├ false+402 → NEED_CREDIT (UI: پلن‌ها/کیف)                     │
│      └ true → POST /transcriptions/reserve                          │
│            ├ ok → PendingJobsStore.put(RESERVED) → RUN              │
│            ├ 402 → NEED_CREDIT      ├ 403 → DEVICE_NOT_ACTIVE       │
│            └ شبکه قطع → گام ۴                                      │
│ 4) آفلاین → lease معتبر؟ (امضای Ed25519 + انقضا + سقف)              │
│      ├ بله → OfflineLeaseStore.enqueue(event) → RUN                 │
│      └ نه → OFFLINE_BLOCKED (فقط تبدیل؛ ضبط آزاد می‌ماند)           │
└───────────────────────────────────────────────────────────────────┘
        │ RUN = پیپلاین محلی TinyASR (بدون هیچ تماس شبکه)
        ▼
COMPLETED → BillingGate.finish(job, Completed) → complete (Idempotent)
   خطای شبکه → PendingJobsStore.state=COMPLETE_PENDING → UsageSyncWorker
FAILED/CANCELLED → BillingGate.finish(job, Failed(reason)) → fail (Idempotent)
   خطای شبکه → PendingJobsStore.state=FAIL_PENDING → UsageSyncWorker
```

- **Crash-safe**: `PendingJobsStore` بلافاصله بعد از reserve روی دیسک می‌نشیند؛ بعد از کرش، `AvaApplication` بازیابی را اجرا می‌کند: job در حالت `RESERVED` بدون نتیجه محلی → `fail` (آزادسازی اعتبار)؛ اگر متن محلی کامل ذخیره شده بود → `complete`.
- **Idempotency**: هر job یک `X-Idempotency-Key` ثابت (derived از job_uuid) دارد؛ تکرار هر فراخوانی پاسخ قبلی را می‌دهد و کسر دوباره رخ نمی‌دهد (دو لایه سرور: هدر + UNIQUE(job_uuid)).
- **TTL رزرو**: پاسخ `RESERVATION_EXPIRED` یعنی اعتبار خودکار برگشته → job به `FAILED_FINAL` می‌رود و رزرو جدید لازم است.

## 4. آفلاین (lease)

- صدور: `POST /offline/lease` هنگام نیاز (دکمه «آماده‌سازی حالت آفلاین» یا پس از هر sync موفق در نزدیکی انقضا).
- اعتبارسنجی سخت‌گیرانه سمت اپ: امضای Ed25519 با کلید عمومی، `device_id`/`user_id` تطابق، انقضا با تلورانس، سقف `quota_minutes − consumed_minutes`.
- مصرف آفلاین: برای هر تبدیل `{event_uuid, job_uuid, duration_seconds, occurred_at, source_type}` در صف محلی؛ جمع صف ≤ باقیمانده سقف.
- Sync: `UsageSyncWorker` (WorkManager، NetworkType.CONNECTED، backoff نمایی) batch ≤200 رویداد می‌فرستد؛ `SYNC_REPLAY` → batch جدید با UUID جدید؛ رویدادهای rejected از صف حذف و در گزارش UI می‌آیند.

## 5. محیط اجرا و استقرار (واقعی‌سازی شده در محیط ایجنت)

| مؤلفه | مأموریت اصلی | محیط ایجنت (این اجرا) |
|---|---|---|
| وب‌سرور | Laragon/Apache، `D:\laragon\www\ava` | **Linux sandbox**؛ PHP 8.4.29 + `php -S` + `tools/dev-router.php` (HTTP واقعی، نه فراخوانی مستقیم کلاس) |
| دیتابیس | MySQL 8 | **MariaDB 11.4** (سازگار PDO/mysqlnd — خود LOCAL_SETUP بک‌اند MariaDB 10.6+ را هدف گرفته) |
| PHP | 8.1+ | 8.4.29 با pdo_mysql/sodium/curl/mbstring؛ وصله سازگاری `51325f6` push شد |
| کلید Ed25519 | `storage/keys` | همان ابزار `tools/gen-keys.php`؛ کلید عمومی در build اپ embed می‌شود |
| اندروید | JDK/SDK/Gradle | JDK 21 + SDK 35 + Gradle wrapper؛ بیلد debug + APK |

- **API پایه اپ در emulator**: `http://10.0.2.2:8080/api/v1` (10.0.2.2 = loopback میزبان).
- iOS نه، وب نه — فقط Android، فارسی/RTL.

## 6. ماتریس شکست → رفتار

| رخداد | رفتار |
|---|---|
| قطع اینترنت حین reserve | offline lease؟ → RUN آفلاین : OFFLINE_BLOCKED؛ هیچ کسر محلی انجام نمی‌شود |
| قطع اینترنت حین complete/fail | job به صف PendingJobs می‌رود؛ WorkManager با اتصال مجدد same-key تکرار می‌کند |
| کرش اپ بعد از reserve | بازیابی در استارت: بدون نتیجه محلی → fail (بازگشت اعتبار) |
| کرش بعد از پردازش، قبل از complete | بازیابی: نتیجه ذخیره شده → complete با همان key (کسر یک‌بار) |
| `409 JOB_ALREADY_FINALIZED` | به‌مثابه موفقیت (نتیجه قبلی) |
| `409 RESERVATION_EXPIRED` | اعتبار برگشته؛ fail محلی و اطلاع کاربر |
| توکن باطل (401 بعد از refresh) | خروج محلی؛ UI به ورود؛ داده محلی (ضبط‌ها/متن‌ها) دست‌نخورده |
| دستگاه دوم (deny) | `device_activated=false` + پیام؛ مسیر تعویض دستگاه در Account UI |
