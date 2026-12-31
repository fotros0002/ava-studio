# پیکربندی Production — اتصال اپ به دامنهٔ سرور لایسنس

> مأموریت §6 · شاخهٔ `feat/license-server-integration` · از نسخهٔ `1.4.0-alpha.2` (versionCode 6)

## ۱. دامنهٔ قطعی و نگاشت Base URL

| مورد | مقدار |
| --- | --- |
| دامنهٔ Production | `ava.alihoseinian.ir` |
| Base URL نهایی API | `https://ava.alihoseinian.ir/api/v1` |
| مقدار ذخیره‌شده در اپ (release) | `https://ava.alihoseinian.ir` — چون تمام مسیرها در `ApiService` با `/api/v1/...` ساخته می‌شوند و به Base URL چسبانده می‌شوند (`ApiClient.buildRequest`), نتیجهٔ نهایی همان `https://ava.alihoseinian.ir/api/v1/...` است |
| تنظیم کاربر عادی | **هیچ** — مقدار پیش‌فرض همان دامنهٔ Production است؛ صفحهٔ حساب فقط برای Debug/عیب‌یابی امکان تغییر دارد |

مکانیزم: `BuildConfig.DEFAULT_BASE_URL` بر اساس نوع بیلد در `app/build.gradle.kts` تعریف شده و `ApiConfig.DEFAULT` آن را می‌خواند؛ مقدار واقعی مؤثر در DataStore ذخیره و از Settings قابل تغییر است.

## ۲. تفکیک سه محیط

| محیط | نوع بیلد | Base URL پیش‌فرض | Cleartext |
| --- | --- | --- | --- |
| Local Development | `debug` (روی دستگاه/دسکتاپ) | `http://10.0.2.2:8080` یا مقدارِ تغییر یافته در Settings | فقط برای `10.0.2.2`، `127.0.0.1`، `localhost` |
| Emulator / Test | `debug` | `http://10.0.2.2:8080` (loopback میزبان — مأموریت §8) | همان بالا |
| **Production** | `release` | `https://ava.alihoseinian.ir` | **کاملاً غیرفعال** — هیچ host مجاز نیست |

- آدرس‌های توسعه (`10.0.2.2`, `localhost`, `127.0.0.1`) **فقط در بیلد debug** وجود دارند؛ در release با `BuildConfig` حذف می‌شوند و CI در job `production` وجود آن‌ها را در DEX بازبینی می‌کند (مرحلهٔ «Verify production APK»).
- فایل‌های Network Security Config:
  - `app/src/main/res/xml/network_security_config.xml` — `cleartextTrafficPermitted="false"` برای همه (production).
  - `app/src/debug/res/xml/network_security_config.xml` — overlay فقط-debug با اجازهٔ سه host توسعه‌ای؛ هرگز در APK release بسته‌بندی نمی‌شود.
  - Manifest: `android:networkSecurityConfig="@xml/network_security_config"`.

## ۳. DNS / HTTPS — وضعیت واقعی (بررسی این نشست)

- DNS: از دو resolver عمومی (Cloudflare و Google DoH) دامنه به `88.135.75.144` resolve می‌شود (همان IP دامنهٔ والد؛ TTL 14400).
- از محیط ایجنت (IP خارج از ایران) اتصال TCP به 443 این هاست برقرار نشد (timeout) — الگوی رایج مسدودسازی ترافیک غیرایرانی در هاست‌های ایرانی. **اعتبارسنجی گواهی و پاسخ واقعی `/api/v1` باید هنگام نصب از داخل هاست انجام شود** — دستورهای آماده: `ava-license/docs/integration/DEPLOYMENT_HANDOFF.md` §8.
- اپ در release با HTTPS اجباری (بدون cleartext) کار می‌کند؛ اگر سرور هنوز نصب نباشد، کاربر پیام خطای شبکه/404 می‌بیند و ضبط و پخش — که کاملاً محلی‌اند — بدون تأثیر باقی می‌مانند. این «عدم استقرار» است، نه نقص قرارداد.

## ۴. بیلد نهایی Production

- نسخه: `1.4.0-alpha.2` / `versionCode 6` (Application ID تغییری نکرده: `com.ava.studio`).
- TinyASR و کتابخانه‌های native: همان پایپلاین `cargo-ndk + NDK 26.1.10909125` با ۳ ABI — در job `production` CI ساخته می‌شود.
- Minify/R8 فعال؛ قواعد نگهداری BouncyCastle/kotlinx-serialization/OkHttp در `app/proguard-rules.pro`.
- **امضا**: keystore رسمی در اختیار ایجنت نیست؛ CI یک keystore موقت (PKCS12، validity 30 روز) در همان job می‌سازد — **هیچ keystore/رمزی commit نمی‌شود** و APK خروجی «آزمایشی-قابل‌نصب» است، نه امضای رسمی Release. مستند امضای رسمی: `docs/RELEASE.md`.
- مسیر خروجی: `artifacts/android/AVA-Studio-Production-<version>-<commit7>.apk` + `SHA256SUMS.txt`.
- لاگ Debug در release: لایهٔ یکپارچه‌سازی اساساً هیچ `Log.` ندارد (see SECURITY_FINAL_REPORT) و `debug=false` build type عادی است.

## ۵. چک‌لیست پیش از انتشار رسمی (برای مالک)

1. نصب سرور روی هاست (بستهٔ `DEPLOYMENT_HANDOFF`) و سبز شدن health checkها از داخل شبکهٔ ایران.
2. تولید/انتخاب keystore رسمی Release و انتشار APK امضاشدهٔ رسمی (CI سازوکار env را دارد: `AVA_SIGN_STORE_PATH/...` — بدون commit کردن keystore).
3. تست نصب APK روی دستگاه واقعی + یک تبدیل کامل با شمارهٔ واقعی.
4. چرخش PAT چت (قبلاً در SECURITY_CHECKLIST ثبت شده).
