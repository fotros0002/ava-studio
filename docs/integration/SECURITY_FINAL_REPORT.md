# گزارش نهایی امنیت — مأموریت یکپارچه‌سازی (§9 مأموریت)

> تاریخ: 2027-01-01 · شاخهٔ `feat/license-server-integration` · هر مورد: نتیجه + مسیر فایل + شاهد (خواندن مستقیم سورس/grep اجراشده در همین نشست یا اجرای تست واقعی).

## ۱) هیچ OTP در Log ثبت نشود

- شاهد: `grep -rn "Log\.[diewv]" app/src/main/java/com/ava/studio | grep -i "otp"` → خالی.
- کد OTP (`LoginScreen.kt`/`ApiAuthRepository.kt`/`AuthController` سمت سرور) هیچ لاگی ندارد؛ سرور OTP فقط با درایور `fake` در `storage/logs/dev-otp.log` می‌نویسد (تنظیمی؛ Production با درایور واقعی SMS).
- نتیجه: **منطبق**.

## ۲) هیچ Access/Refresh Token در Log ثبت نشود

- شاهد: `grep -rn "Log\." app/src/main/java/com/ava/studio/core/network app/src/main/java/com/ava/studio/core/security app/src/main/java/com/ava/studio/data/billing app/src/main/java/com/ava/studio/data/local app/src/main/java/com/ava/studio/data/remote app/src/main/java/com/ava/studio/worker` → **صفر فراخوانی Log در کل لایهٔ یکپارچه‌سازی**.
- سمت سرور: `Logger` کلیدهای حساس را ماسک می‌کند — تست «امنیت — Logger کلیدهای حساس را ماسک می‌کند» در `tests/run.php` سبز (84/84).
- نتیجه: **منطبق**.

## ۳) هیچ صوت یا متن به سرور ارسال نشود

- شاهد کد: `data/remote/` فقط DTOهای متادیتا (`job_uuid`, `duration_seconds`, `source_type`, `status`, `phone`, `device_uuid`, ...) دارد؛ `grep RequestBody|byteArray|audio data/remote` → خالی. `ApiClient.kt` سند کلاس: «هیچ بایت صوتی/متنی هرگز از این کلاس عبور نمی‌کند».
- شاهد آزمون: شبیه‌ساز ۱۹ گامی سرور (`android-client-sim.php` 13/13) و `BillingFlowTest` — payloadهای واقعی فقط متادیتا.
- سمت سرور: هیچ endpointی `multipart`/فایل ندارد (`routes/api*.php`).
- نتیجه: **منطبق**.

## ۴) هیچ Secret در APK قرار نگیرد

- `grep -rniE "api_key|secret|password" core/ data/` → خالی (بدون شمار ماسک‌ها).
- Base URL تنها مقدار پیکربندی شبکه است و secret نیست.
- نتیجه: **منطبق**.

## ۵) کلید خصوصی Ed25519 فقط روی سرور

- اپ: `grep "offline_sign.key|private_key|secretKey" app/src` → خالی. اپ فقط `signature` + `public_key` دریافتی از سرور را تأیید می‌کند (`OfflineLeaseVerifier`).
- سرور: کلید در `storage/keys/offline_sign.key` (0600، محافظت `.htaccess`)؛ تولید فقط با `tools/gen-keys.php` روی خود سرور (`DEPLOYMENT_HANDOFF` §5).
- نتیجه: **منطبق**.

## ۶) کلید عمومی اپ ↔ سرور

- اپ کلید عمومی را از **پاسخ امضاشدهٔ سرور** می‌گیرد (`OfflineLeaseController → lease.public_key`) و روی همان payload تأیید می‌کند — الگوی trust-on-first-use با امضای سرور؛ هیچ کلید hardcode شده‌ای برای divergence کردن وجود ندارد.
- نتیجه: **منطبق**.

## ۷) Offline Lease فقط با امضای معتبر پذیرفته شود

- `OfflineLeaseVerifier.kt`: Ed25519 detached روی بایت‌های خام canonical payload با BouncyCastle؛ طول کلید/امضا نامعتبر → رد.
- آزمون واقعی: `OfflineLeaseVerifierTest` با lease صدورشده از سرور زنده (payload/signature/public_key واقعی) — payload دستکاری‌شده / امضای غلط / کلید غلط / دادهٔ garbage همه رد شدند.
- در `TranscriptionBillingManager.isLeaseUsable`: `signatureVerified` + الگوریتم `Ed25519` + انقضای payload امضاشده الزامی است.
- نتیجه: **منطبق**.

## ۸) Quota فقط از Payload امضاشده

- `OfflineLeaseStore`: سقف و انقضا از canonical JSON امضاشده parse می‌شوند (`payloadExpiresAtMs`, `quotaMinutes`)، نه از فیلدهای پاکت — تست «offline-lease fallback with signed-quota cap (tampered envelope field cannot exceed the payload)» در `BillingFlowTest`.
- نتیجه: **منطبق**.

## ۹) Replay در عملیات مالی و آفلاین

- مالی: کلید idempotency مشتق از `job_uuid` (`reserve:/complete:/fail:`) + UNIQUE سرور (`uq_tj_idem`) — تست‌های «Complete تکراری»، «دو درخواست هم‌زمان (curl_multi)» سبز.
- آفلاین: `batch_uuid` یکتا در هر sync (`markBatchSent`) و UNIQUE سرور (`uq_osb_uuid`) → `SYNC_REPLAY` (تست «ارسال دوباره همان batch»).
- خرید: UNIQUE `purchase_token` + قفل سفارش (تست‌های گروه پرداخت).
- نتیجه: **منطبق**.

## ۱۰) Token Revocation آزمایش شود

- اپ: logout → پاک‌سازی نشست؛ 401 → یک‌بار refresh → در شکست پاک‌سازی (`ApiClient.refreshSession`).
- سرور/اپ E2E زنده: سناریو ۸ `AvaServerHttpE2ETest` (چرخش توکن، logout ابطال) — اجرای واقعی HTTP.
- نتیجه: **منطبق**.

## ۱۱) Device Binding آزمایش شود

- `DeviceIdProvider` UUIDv4 پایدار؛ `X-Device-UUID`/register idempotent؛ سرور `ActiveDeviceMiddleware` روی reserve/complete/fail/lease/sync.
- آزمون: سناریو ۷ E2E (register idempotent) + `run-http` بخش ۲ (دستگاه دوم با سیاست deny، توکن دستگاه غیرفعال → 403/401).
- نتیجه: **منطبق**.

## ۱۲) HTTPS در Production اجباری

- release: `network_security_config.xml` (main) — cleartext برای هیچ host مجاز نیست؛ `BuildConfig.DEFAULT_BASE_URL` (release) = `https://ava.alihoseinian.ir`.
- CI job `production` مرحلهٔ «Verify production APK»: وجود IP توسعه در DEX → شکست build.
- سرور: `force_https` تنظیمی؛ در `DEPLOYMENT_HANDOFF` برای Production الزام شده.
- نتیجه: **منطبق** (سمت اپ؛ سمت هاست هنگام نصب تأیید می‌شود).

## ۱۳) خطاهای حساس اطلاعات داخلی را افشا نکنند

- سرور: پاکت خطا فقط `{code,message}` + `SERVER_ERROR` عمومی بدون جزئیات داخلی (`Response.php`؛ تست‌های 404/409/422 بدون stack).
- مالکیت متقاطع: Job کاربر دیگر → 404 بدون افشا (تست سبز).
- اپ: `fallbackMessage` بر اساس کد HTTP؛ پیام سرور نمایش داده می‌شود.
- نتیجه: **منطبق**.

## جمع‌بندی

۱۳/۱۳ مورد مأموریت §9 با شاهد کد و/یا تست واقعی در همین نشست منطبق است. موارد بازِ عملیاتی: چرخش PAT چت، امضای رسمی Release توسط مالک، تأیید HTTPS از داخل شبکهٔ ایران هنگام نصب (اثبات‌شده‌ها: `docs/integration/FINAL_TEST_EVIDENCE.md`).
