# Installation Guide

<div dir="rtl">

## نصب روی دستگاه (کاربر نهایی)

### گزینه ۱: APK دیباگ (آماده نصب)
1. فایل `app-debug.apk` را به گوشی منتقل کنید.
2. روی فایل بزنید؛ اگر پرسید، «اجازه نصب از این منبع» را فعال کنید.
3. هنگام اولین ضبط، مجوز میکروفون (و در Android 13+ مجوز اعلان) را تأیید کنید.

### گزینه ۲: نسخه Release امضاشده
نسخه `app-release-unsigned.apk` هنوز امضا نشده است. برای امضا:

```bash
# 1) ساخت keystore (فقط یک‌بار — هرگز در Git قرار نگیرد!)
keytool -genkeypair -v -keystore ava-release.keystore \
  -alias ava -keyalg RSA -keysize 2048 -validity 10000

# 2) امضا
apksigner sign --ks ava-release.keystore --out ava-studio.apk \
  app-release-unsigned.apk

# 3) نصب
adb install -r ava-studio.apk
```

`apksigner` در `build-tools/35.0.0` قرار دارد. Keystore را امن نگه دارید و آن را commit نکنید.

### انتشار در Google Play
فایل `app-release.aab` را با امضای Play App Signing در کنسول Play آپلود کنید.

## Build از سورس (توسعه‌دهنده)

### پیش‌نیازها
- JDK 17 یا 21 (کامل، با jlink)
- Android SDK: platform-tools، platforms;android-35، build-tools;35.0.0
- **NDK r26.x** و **CMake 3.22.1** (برای کامپایل LAME)
- Android Studio Koala یا جدیدتر (اختیاری ولی توصیه‌شده)

### مراحل
```bash
git clone https://github.com/fotros0002/ava-studio.git
cd ava-studio

# مسیر SDK را مشخص کنید:
echo "sdk.dir=/path/to/android-sdk" > local.properties

./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

> نکته شبکه: اگر Maven Central محدودیت نرخ (HTTP 429) داشت، می‌توانید موقتاً
> میرور (مثلاً Tencent/Huawei) را در `settings.gradle.kts` یا init script اضافه کنید.

### تست سریع MP3 روی دستگاه
1. یک ضبط ۳۰ ثانیه‌ای بگیرید و ذخیره کنید.
2. از «فایل‌های من» خروجی بگیرید یا اشتراک‌گذاری کنید.
3. `file` یا `ffprobe` روی فایل خروجی: باید `Audio: mp3, 192 kb/s` گزارش شود.

</div>
