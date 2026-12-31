# Release

<div dir="rtl">

## نسخهٔ 1.4.0-alpha.2 (versionCode 6) — یکپارچه‌سازی License Server

اولین بیلد Production با اتصال به سرور لایسنس:

| مورد | مقدار |
| --- | --- |
| APK Production | `artifacts/android/AVA-Studio-Production-1.4.0-alpha.2-<sha7>.apk` |
| Base URL پیش‌فرض (release) | `https://ava.alihoseinian.ir` → API base `https://ava.alihoseinian.ir/api/v1` |
| Base URL پیش‌فرض (debug) | `http://10.0.2.2:8080` (فقط بیلد debug؛ در release وجود ندارد) |
| Cleartext | release: کاملاً غیرمجاز (`network_security_config`)؛ debug: فقط hostهای توسعه |
| Minify/R8 | فعال + قواعد BouncyCastle/kotlinx-serialization/OkHttp |
| سازوکار بیلد | CI job `production` در `.github/workflows/android-transcription.yml` (بعد از سبز شدن تست‌ها) |

### امضای 1.4.0-alpha.2 (شفاف)

- APK قابل‌نصبِ آزمایشی: در CI با **keystore موقتِ همان اجرا** (PKCS12، validity 30 روز، هرگز commit نمی‌شود) امضا شده است — این **امضای رسمی Release نیست**.
- امضای رسمی: فقط با keystore مالک (سازوکار CI از طریق متغیرهای `AVA_SIGN_STORE_PATH/AVA_SIGN_STORE_PASS/AVA_SIGN_KEY_ALIAS/AVA_SIGN_KEY_PASS` آماده است — مقدارها فقط به‌صورت Secret در تنظیمات مخزن):

```bash
apksigner sign --ks ava-release.keystore --out AVA-Studio-1.4.0-alpha.2.apk \
  app-release-unsigned.apk
apksigner verify AVA-Studio-1.4.0-alpha.2.apk
```

- هیچ keystore یا رمز امضایی در Git Commit نمی‌شود (`*.keystore`/`keystore.properties` در `.gitignore`).

### چرخهٔ حساب/اعتبار در این نسخه

ورود OTP → ثبت دستگاه → خواندن لایسنس/کیف از سرور → رزرو پیش از تبدیل → پردازش ۱۰۰٪ محلی TinyASR → complete/fail با کلید idempotent → صف PendingJobsStore + UsageSyncWorker برای قطعی/کرش. ضبط/ذخیره/پخش همچنان رایگان و نامحدود است و صوت/متن هرگز به سرور ارسال نمی‌شوند.

## خروجی‌های نسخه 1.0.0

| فایل | توضیح |
| --- | --- |
| `app/build/outputs/apk/debug/app-debug.apk` | APK دیباگ (قابل نصب مستقیم، debuggable) |
| `app/build/outputs/apk/release/app-release-unsigned.apk` | APK رلیز با R8 (نیاز به امضا) |
| `app/build/outputs/bundle/release/app-release.aab` | AAB برای Google Play (نیاز به امضا) |

## امضای رلیز

امضا باید با Keystore **مالک پروژه** انجام شود — کلید هرگز در Git قرار نمی‌گیرد:

```bash
keytool -genkeypair -v -keystore ava-release.keystore -alias ava \
  -keyalg RSA -keysize 2048 -validity 10000

apksigner sign --ks ava-release.keystore --out AVA-Studio-1.0.0.apk \
  app-release-unsigned.apk
apksigner verify AVA-Studio-1.0.0.apk
```

برای AAB از `jarsigner` یا Android Studio (Generate Signed Bundle) استفاده کنید.

## چک‌لیست انتشار

- [ ] امضا با Keystore مالک + تأیید `apksigner verify`
- [ ] تست نصب روی گوشی واقعی (API 26+ و یک گوشی Android 14+)
- [ ] تست MP3 خروجی با `ffprobe` (bitrate=192kbps، mime=audio/mpeg)
- [ ] شماره‌گذاری `versionCode/Name` در `app/build.gradle.kts`
- [ ] به‌روزرسانی CHANGELOG.md
- [ ] Tag: `git tag v1.0.0 && git push origin v1.0.0`
- [ ] ساخت GitHub Release و پیوست APK/AAB

## امنیت

- `*.keystore`، `keystore.properties` و هر توکن در `.gitignore` هستند.
- هیچ توکن/اطلاعات شخصی در کد یا مخزن وجود ندارد.
- مجوز `INTERNET` **فقط** برای ارتباط با سرور لایسنس (`core/network/ApiClient`)؛ هیچ بایت صوتی/متنی از این مسیر عبور نمی‌کند (فقط متادیتای job/مدت/وضعیت) — شواهد: `docs/integration/SECURITY_FINAL_REPORT.md`.
- از نسخهٔ 1.4.0: نشست توکن در DataStore خصوصی اپ ذخیره می‌شود و هرگز لاگ نمی‌شود.

</div>
