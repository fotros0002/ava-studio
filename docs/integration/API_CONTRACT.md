# API Contract — AVA Studio (Android) ↔ AVA License Server v1

> وضعیت: **استخراج‌شده از کد واقعی بک‌اند** (`fotros0002/ava-license` @ `feat/complete-license-server`
> پایه `24d2a8e` + وصله سازگاری `51325f6`) و **اعتبارسنجی‌شده با اجرای واقعی**:
> `tests/run.php` ۸۴/۸۴ · `tests/run-http.php` ۳۳/۳۳ · `tools/e2e.php` ۱۴/۱۴ · `tools/android-client-sim.php` ۱۳/۱۳.
> اپ اندروید این قرارداد را **نمی‌تواند** تغییر دهد؛ اگر ناهماهنگی دیده شود اپ وفق داده می‌شود.

## 0. Base URL

| محیط | Base |
|---|---|
| Production | `https://<دامنه واقعی>/api/v1` — هنگام استقرار از پنل تنظیم می‌شود |
| Emulator → میزبان | `http://10.0.2.2:PORT/api/v1` |
| Sandbox ایجنت (این مأموریت) | `http://127.0.0.1:8080/api/v1` |
| Laragon (کامپیوتر مالک) | `http://localhost/ava/api/v1` |

Base URL اپ در Settings ذخیره می‌شود (DataStore) و مقدار پیش‌فرض debug بیلد `http://10.0.2.2:8080` است؛ production مقدار واقعی سرور می‌گیرد.

## 1. استاندارد درخواست/پاسخ

**Headers:**
- `Content-Type: application/json` + `Accept: application/json` روی همه درخواست‌های JSON
- `Authorization: Bearer <token>` — endpointهای 🔒
- `X-Idempotency-Key: <کلید یکتا>` — الزامی روی عملیات مالی/تغییری: `transcriptions/reserve|complete|fail`, `orders`, `payments/bazaar/verify`, `offline/lease`, `offline/sync`, `devices/register`, `devices/deactivate`
- پاسخ‌ها همیشه `X-Request-Id` دارند (برای گزارش خطا به کاربر ذخیره می‌شود)

**پاکت پاسخ (همه endpointها):**
```json
{ "success": true,  "data": {...}, "error": null, "meta": { "request_id": "…" } }
{ "success": false, "data": null, "error": { "code": "…", "message": "…", "details": {} }, "meta": { "request_id": "…" } }
```

**HTTP codes:** 200 · 201 · 400 · 401 · 402 · 403 · 404 · 409 · 422 · 429 · 500 · 502 · 503.

**کدهای خطا و رفتار اپ** (مطابق `docs/integration/ERROR_CODES.md` سرور):

| کد | HTTP | رفتار اپ |
|---|---|---|
| `VALIDATION_FAILED` | 422 | نمایش پیام فیلد |
| `UNAUTHORIZED` | 401 | یک‌بار `POST /auth/refresh` → retry؛ در شکست → خروج محلی + صفحه ورود |
| `ACCOUNT_BLOCKED` / `FORBIDDEN` | 403 | صفحه وضعیت حساب |
| `DEVICE_NOT_ACTIVE` | 403 | هدایت به فعال‌سازی دستگاه |
| `INSUFFICIENT_CREDIT` | 402 | هدایت به خرید/پلن‌ها |
| `JOB_ALREADY_FINALIZED` | 409 | نتیجه قبلی = موفق؛ بدون کسر دوباره |
| `RESERVATION_EXPIRED` | 409 | اعتبار خودکار آزاد شده؛ رزرو جدید یا fail محلی |
| `JOB_CONFLICT` | 409 | UUID جدید و رزرو مجدد |
| `SYNC_REPLAY` | 409 | batch با UUID جدید |
| `IDEMPOTENT_IN_PROGRESS` | 409 | retry با backoff |
| `OTP_INVALID/OTP_EXPIRED/OTP_MAX_ATTEMPTS` | 400 | کد جدید |
| `OTP_RATE_LIMITED` | 429 | صبر تا `resend_after` |
| `RATE_LIMITED` | 429 | backoff نمایی |
| `SERVER_ERROR` | 500 | retry؛ request_id گزارش شود |

## 2. Endpoints (همان‌طور که سرور واقعی سرو می‌کند)

### 2.1 احراز هویت
- `POST /auth/otp/request` — `{phone:"09…11 رقم"}` → `{challenge_id, expires_in, resend_after}`
- `POST /auth/otp/verify` — `{phone, challenge_id, code:"6 رقم", device:{uuid,name,os,app_version}}`
  → `{token(64hex), expires_at, is_new_user, user{id,phone,status,registered_at}, device{id,uuid,name,status}, device_activated, device_message, free_grant{units_total,units_remaining,expires_at}}`
- `POST /auth/refresh` 🔒 → `{token جدید, expires_at}` (توکن قبلی ابطال)
- `POST /auth/logout` 🔒 → `{revoked:true}`
- `GET /me` 🔒 → `{id, phone, status, registered_at, last_login_at, license, wallet, subscription, free_grant, device}`

### 2.2 دستگاه
- `POST /devices/register` 🔒 [Idem] — `{device:{uuid,name,os,app_version}, activate:true}` → `{device, activated, message}`
- `GET /devices` 🔒 → آرایه `{id,uuid,name,os_version,app_version,status,is_current,activated_at,deactivated_at,last_seen_at}`
- `GET /devices/current` 🔒 → آبجکت یا null
- `POST /devices/deactivate` 🔒 [Idem] → `{deactivated, message}` — توکن جاری هم ابطال می‌شود → خروج محلی

### 2.3 لایسنس / کیف / اشتراک
- `GET /license` 🔒 → `{license_key, status, issued_at, last_validated_at, valid}`
- `GET /entitlements` 🔒 → نمای کامل UI: `{account, license, subscription|null, purchased_credit, gift_credit, device, offline, can_transcribe}` — **سرور مرجع محاسبات است؛ اپ فقط نمایش/اعمال می‌کند**
- `GET /wallet` 🔒 → `{gift, subscription, purchased, total}`
- `GET /wallet/transactions` 🔒 `?page&per_page` → `{data[…], meta}`
- `GET /plans` و `GET /products` (عمومی)
- `GET /subscriptions/current` 🔒 → آبجکت یا null

### 2.4 مصرف تبدیل — هیچ بایت صوتی/متنی ارسال نمی‌شود
- `POST /transcriptions/reserve` 🔒(دستگاه فعال) [Idem] — `{job_uuid: UUIDv4 اپ, duration_seconds, source_type:"file|recording"}`
  → `{job_uuid, status:"reserved", minutes_cost=ceil(N/60), source:"gift|subscription|purchased|mixed", applied{gift_units,subscription_minutes,purchased_minutes}, reservation_expires_in}`
  خطاها: `INSUFFICIENT_CREDIT` 402 · `DEVICE_NOT_ACTIVE` 403 · `JOB_CONFLICT` 409
- `POST /transcriptions/complete` 🔒 [Idem] — `{job_uuid}` → `{status:"completed", minutes_cost, completed_at}`
- `POST /transcriptions/fail` 🔒 [Idem] — `{job_uuid, reason}` → `{status:"failed", refunded{…}}`
- `GET /transcriptions` 🔒 — تاریخچه (page/per_page)

State Machine سرور: `reserved → completed | failed | expired`؛ تکرار هر فراخوانی ⇒ همان پاسخ قبلی (Idempotency دوسطحی: هدر + `job_uuid UNIQUE`).

### 2.5 پرداخت
- `POST /orders` 🔒 [Idem] — `{product_code}` → `{order_no:"AV-…", amount_irt, product{code,title,type,sku}}`
- `POST /payments/bazaar/verify` 🔒 [Idem] — `{order_no, sku, purchase_token, package_name, purchase_time?}` → `{order_no, status:"successful|already_credited", credited}`
- `GET /orders` 🔒 · `GET /payments` 🔒 · `GET /payments/history` 🔒 (page/per_page)

### 2.6 مجوز آفلاین (Ed25519)
- `POST /offline/lease` 🔒(دستگاه فعال) [Idem] → `{lease_uuid, payload, signature(base64), public_key(base64), algorithm:"Ed25519", quota_minutes, issued_at, expires_at}`
- **payload**: JSON کانونیکال UTF-8 — کلیدها مرتب صعودی، بدون فاصله؛ دقیقاً این کلیدها:
  `{"device_id":1,"expires_at":"2027-01-07 00:00:00","issued_at":"2026-12-31 00:00:00","lease_uuid":"…","quota_minutes":120,"user_id":1,"v":1}`
- **اعتبارسنجی اپ**: `Ed25519.verifyDetached(sig, payloadBytes, pkBytes)` روی **بایت‌های payload** (هرگز رشته بازنویسی‌شده)؛ کلید عمومی از پاسخ lease + embed در build (بک‌اند: `storage/keys/offline_sign.pub`)
- `POST /offline/sync` 🔒 [Idem] — `{lease_uuid, batch_uuid: UUIDv4, events:[{event_uuid, job_uuid, duration_seconds, occurred_at, source_type}] ≤200}` → `{accepted_events, rejected_events[], consumed_minutes, lease_consumed_minutes, quota_minutes}`
- `GET /offline/status` 🔒 — lease جاری + ۲۰ batch آخر

### 2.7 تاریخ‌ها
همه تاریخ‌های سرور میلادی `Y-m-d H:i:s` به وقت **Asia/Tehran** هستند؛ اپ فقط نمایش می‌دهد و برای مقایسه انقضا، TTL را از خود سرور (فیلدهای `expires_at` + تلورانس ۱ ساعت سرور) می‌گیرد.
