# Security Checklist — AVA Studio ↔ License Server Integration (مأموریت §16)

وضعیت: همه موارد با کد واقعی همین شاخه (`feat/license-server-integration`) و تست‌های
`app/src/test/...` و `tests/run-http.php` بک‌اند تأیید شده‌اند؛ موارد عملیاتی به‌صورت
چک‌لیست استقرار علامت زده شده‌اند.

## ۱. صوت/متن هرگز به سرور نمی‌رود

- [x] فقط `job_uuid`, `duration_seconds`, `source_type`, `status` در بدنهٔ reserve/complete/fail است — DTOها در `data/remote/dto/Dtos.kt` هیچ فیلد صوتی/متنی ندارند.
- [x] در کل لایهٔ شبکه (`core/network`, `data/remote`) هیچ `toRequestBody(byteArrayOf…)` / فایل / PCM وجود ندارد (grep پاک — بند Evidence).
- [x] تست `tools/android-client-sim.php` سرور و `AvaServerHttpE2ETest` کلاینت همین قرارداد را اجرا می‌کنند.
- [x] پردازش ASR بین reserve و complete **هیچ** تماس شبکه‌ای دارد؛ پیام‌های `/transcriptions/*` فقط متادیتا هستند.

## ۲. OTP و توکن در لاگ نمی‌روند

- [x] کد OTP فقط در سرور (درایور fake در محیط dev: `storage/logs/dev-otp.log`)؛ کلاینت آن را لاگ نمی‌کند.
- [x] در کد جدید integration هیچ `Log.*` / `println` وجود ندارد (grep پاک).
- [x] توکن در `SessionManager` (DataStore خصوصی اپ) نگه‌داری می‌شود؛ فقط به‌صورت هدر `Authorization: Bearer` ارسال می‌شود؛ در پیام‌های خطای UI هرگز نمایش داده نمی‌شود.
- [x] لاگ سرور کلیدهای حساس را ماسک می‌کند (بک‌اند: `App::logger()->security(...)`).

## ۳. ضد دوبار‌کسر (double-charge)

- [x] هر job یک `X-Idempotency-Key` مشتق‌شده از `job_uuid` دارد (`reserve:<uuid>` / `complete:<uuid>` / `fail:<uuid>`) — تکرار پس از قطعی همان پاسخ را می‌دهد.
- [x] سرور دو لایه دارد: هدر Idempotency + `UNIQUE(job_uuid)`؛ تست هم‌زمانی (`curl_multi`) سبز.
- [x] کلاینت: PendingJobsStore بلافاصله پس از رزرو روی دیسک می‌نشیند؛ بازیابی استارت (`recoverPending`) با همان کلید ادامه می‌دهد (`BillingFlowTest::network loss …`).
- [x] `resultSaved` قبل از هر اعلام مالی persist می‌شود → پس از کرش مسیر درست (complete نه fail) انتخاب می‌شود.

## ۴. ضد اعطای دوباره (double-credit)

- [x] اعتبار فقط از پاسخ رسمی سرور اعمال می‌شود (`payments/bazaar/verify`)؛ اپ هیچ کسر/اعطای محلی انجام نمی‌دهد.
- [x] سرور: `UNIQUE(purchase_token)` + سفارش `paid` → پاسخ idempotent `already_credited`؛ رسید دستکاری‌شده (packageName متفاوت) → بدون اعطا (تست‌های HTTP بخش ۵).
- [x] کلید Idempotency برای order/verify یکتا per-operation است.

## ۵. ضد Replay آفلاین

- [x] سقف و انقضای lease فقط از **payload امضاشدهٔ Ed25519** خوانده می‌شود — فیلدهای نمایشی پاکت (quota_minutes/expires_at) بی‌اثرند (`BillingFlowTest::offline quota cap …`).
- [x] امضا روی بایت‌های خام کانونیکال payload اعتبارسنجی می‌شود؛ هر بازنویسی امضا را باطل می‌کند (`OfflineLeaseVerifierTest` — fixture واقعی سرور).
- [x] sync با `batch_uuid` یکتا؛ تکرار ⇒ `409 SYNC_REPLAY` و batch جدید؛ رویدادهای rejected حذف می‌شوند.
- [x] `event_uuid`/`job_uuid` برای هر تبدیل آفلاین یکتا → `SYNC_EVENT_DUPLICATE` در سرور.

## ۶. کلیدها و Secretها

- [x] کلید خصوصی Ed25519 فقط روی سرور (`storage/keys/offline_sign.key`, 0600) — هرگز در گیت/APK/لاگ.
- [x] کلید عمومی در build اپ embed می‌شود (`storage/keys/offline_sign.pub`) و با کلید پاسخ lease تطبیق داده می‌شود.
- [x] هیچ secretی در کد اندروید نیست (grep پاک). PAT گیت‌هاب مأموریت فقط برای clone/push استفاده شد و در هیچ فایل/کمیتی ذخیره نشده است.
- [ ] **اقدام استقرار**: چرخش (rotate) توکن دسترسی که در متن مأموریت ارسال شده بود — توصیهٔ فوری.

## ۷. HTTPS و Production

- [x] سرور: `force_https` در production (localhost مستثنا) + CORS فقط Originهای تنظیمی.
- [ ] **اقدام استقرار**: Base URL اپ در production باید `https://…/api/v1` باشد (در Settings/DataStore ذخیره می‌شود؛ مقدار پیش‌فرضِ این build، `http://10.0.2.2:8080` برای emulator است و باید در انتشار تغییر کند).
- [ ] **اقدام استقرار**: در `AndroidManifest` برای production، `usesCleartextTraffic` فعال نشده است (پیش‌فرض false از API 28) — اتصال production فقط HTTPS.

## ۸. حساب و دستگاه

- [x] Device UUID = UUIDv4 پایدار DataStore — بدون IMEI/ANDROID_ID/شماره سریال.
- [x] سیاست تک‌دستگاه فعال سمت سرور (`max_active_devices=1`, deny) — اپ مسیر deactivate→register را می‌رود؛ deactivate توکن دستگاه را ابطال می‌کند و کلاینت نشست را می‌بندد.
- [x] 401 → یک‌بار refresh → در شکست، پاک‌سازی نشست + هدایت به ورود (بدون حلقه).

## ۹. منابع

- کد: `app/src/main/java/com/ava/studio/{core/network,core/security,core/device,data/remote,data/local,data/billing,worker}`
- تست‌های امنیتی: `app/src/test/java/com/ava/studio/{core/security,core/network,data/billing}`, `AvaServerHttpE2ETest`
- سمت سرور: `tests/run-http.php` (۳۴/۳۴ شامل هم‌زمانی/TTL/رسید تکراری/امضا)، `docs/SECURITY.md` بک‌اند
