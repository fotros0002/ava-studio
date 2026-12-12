# Release

<div dir="rtl">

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
- برنامه هیچ مجوز اینترنتی ندارد → هیچ داده‌ای خارج نمی‌شود.

</div>
