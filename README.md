# AVA Studio — Advanced Voice & Audio Studio 🎙

<div dir="rtl">

**استودیوی حرفه‌ای ضبط، مدیریت، پخش و ویرایش صدا — کاملاً Native اندرویدی، فارسی و RTL، آفلاین**

AVA یک اپلیکیشن Native اندروید (Kotlin + Jetpack Compose + Material 3) است که با موتور صوتی اختصاصی،
ضبط واقعی با `AudioRecord`، **خروجی MP3 واقعی با موتور LAME (NDK)**، آرشیو پایدار Room،
پخش‌کننده حرفه‌ای Media3 و ویرایشگر صوت روی PCM را در یک طراحی استودیویی Premium ارائه می‌دهد.

> بدون WebView، بدون React/Flutter، بدون API خارجی — همه‌چیز روی دستگاه شما.

</div>

---

## ✨ امکانات

### استودیوی ضبط
- ضبط واقعی از میکروفون با **AudioRecord** (کنترل کامل PCM)
- حلقه‌های واکنشی چندلایه (Orb) که به شدت صدای واقعی واکنش نشان می‌دهد
- **Live Spectrum** با FFT واقعی (radix-2، پنجره Hann، 42 باند لگاریتمی)
- **Live Waveform** زنده و انیمیشن Idle آرام
- تایمر دقیق `HH:MM:SS`، حجم موقت، وضعیت میکروفون و فضای ذخیره‌سازی
- شروع / مکث / ادامه / توقف / لغو + ثبت **نشانک** در حین ضبط
- پنجره پیش‌نمایش پس از توقف: پخش فایل واقعی، نام‌گذاری، ذخیره، ضبط مجدد، حذف

### خروجی MP3 واقعی
- رمزگذار **LAME 3.100 (libmp3lame)** کامپایل‌شده با NDK از طریق JNI
- Bitrate قابل انتخاب: 128 / **192 (پیش‌فرض)** / 320 kbps — CBR
- فرمت‌های دیگر: WAV (PCM16) و M4A/AAC (MediaCodec + MediaMuxer)
- تغییر پسوند بدون تبدیل واقعی ممنوع — خروجی‌ها فرمت واقعی‌اند

### ضبط در پس‌زمینه
- **Foreground Service** با نوع `microphone`
- اعلان دائمی با کنترل مکث/ادامه/توقف + زمان
- ادامه ضبط با خاموش‌شدن صفحه (WakeLock) و مدیریت منابع

### آرشیو (فایل‌های من)
- ذخیره پایدار: فایل روی دیسک، متادیتا در **Room** — قابل دسترسی پس از Restart
- جست‌وجو، فیلتر (امروز/هفته/ماه/نشانک‌دار/ضبط‌شده/واردشده/علاقه‌مندی)، مرتب‌سازی
- نمایش List/Grid، انتخاب چندگانه، حذف گروهی، تغییر نام، توضیحات، علاقه‌مندی
- **واردکردن** فایل صوتی (SAF) با تولید Waveform واقعی
- **خروجی گرفتن** تکی و گروهی (Storage Access Framework) + اشتراک‌گذاری

### پخش‌کننده حرفه‌ای (Media3)
- **MediaSession + MediaController** — کنترل از اعلان، Lock Screen و هدست
- سرعت 0.5x تا 2x، تکرار، صدا/بی‌صدا، جابه‌جایی فایل قبلی/بعدی
- Seek روی **Waveform واقعی**، پرش ۵ ثانیه‌ای، پخش از نشانک

### ویرایشگر صوت
- رمزگشایی واقعی فایل (MediaCodec/WAV) به PCM و نمایش Waveform دقیق
- انتخاب محدوده (RangeSlider + زوم تا 40x)، Trim ابتدا/انتها، حذف انتخاب، تقسیم
- **Undo/Redo** روی قطعات، نشانک‌ها با پرش زمانی
- «ذخیره نسخه جدید» با خروجی واقعی MP3/WAV/M4A — فایل اصلی دست‌نخورده

### سایر
- تنظیمات کامل در **DataStore**: تم، اندازه رابط، فرمت/کیفیت ضبط، میکروفون، کاهش نویز
- راهنمای فارسی ۱۳ بخشی + صفحه درباره با مجوز کتابخانه‌ها
- تم تاریک سرمه‌ای/روشن، RTL کامل، فونت **وزیرمتن**، Navigation Bar / Rail

---

## 🏗 معماری

Clean Architecture + MVVM با موتور صوتی مستقل:

```
com.ava.studio
├── core/            (designsystem, navigation, permissions, common)
├── domain/          (model, repository interfaces, usecase)
├── data/            (Room, DataStore, files, repository impls)
├── audio/           (recording, encoding, processing, playback, editor)
├── feature/         (dashboard, recordings, player, editor, transcription, settings, help, about, more)
├── di/              (Hilt modules)
└── worker/          (WorkManager housekeeping)
```

مستندات فنی: [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md) · [docs/AUDIO_ENGINE.md](docs/AUDIO_ENGINE.md) ·
[docs/MP3_ENCODING.md](docs/MP3_ENCODING.md) · [docs/INSTALLATION.md](docs/INSTALLATION.md) ·
[docs/TESTING.md](docs/TESTING.md) · [docs/RELEASE.md](docs/RELEASE.md) ·
[docs/IMPLEMENTATION_STATUS.md](docs/IMPLEMENTATION_STATUS.md)

---

## 🛠 پیش‌نیازها

- Android Studio Koala (یا جدیدتر) / JDK 17+
- Android SDK 35 + Android NDK (r26+) + CMake 3.22+
- گوشی اندروید 8.0 (API 26) به بالا

## 🔨 Build

```bash
git clone https://github.com/fotros0002/ava-studio.git
cd ava-studio
# در Android Studio: File > Open و سپس Run
# یا با CLI:
./gradlew :app:assembleDebug          # APK دیباگ
./gradlew :app:assembleRelease        # APK رلیز (بدون امضا)
./gradlew :app:bundleRelease          # AAB برای فروشگاه
```

نصب سریع: `adb install app/build/outputs/apk/debug/app-debug.apk`

راهنمای کامل نصب و امضای رلیز: [docs/INSTALLATION.md](docs/INSTALLATION.md) و [docs/RELEASE.md](docs/RELEASE.md)

---

## 📦 دانلود

- APK Debug: `app/build/outputs/apk/debug/app-debug.apk`
- APK Release (قابل امضا): `app/build/outputs/apk/release/app-release-unsigned.apk`
- AAB: `app/build/outputs/bundle/release/app-release.aab`

## 🧪 تست

فهرست تست‌های الزامی و وضعیت آن‌ها: [docs/TESTING.md](docs/TESTING.md)

## 🔐 حریم خصوصی

ضبط، پخش، ویرایش و تبدیل صوت به متن روی دستگاه انجام می‌شوند. دریافت اولیه مدل فارسی و مدل VAD به اینترنت نیاز دارد؛ پس از دریافت و اعتبارسنجی مدل‌ها، تبدیل صوت بدون اینترنت انجام می‌شود. فایل صوتی و متن رونویسی به سرور ارسال نمی‌شوند.

## 📝 تبدیل صوت به متن آفلاین

- موتور TinyASR با مدل اختصاصی فارسی (دانلود اولیه حدود ۳۶ مگابایت) و Silero VAD.
- انتخاب فایل از حافظه، رمزگشایی با MediaCodec و پردازش قطعه‌ای PCM 16 kHz.
- متن خروجی قابل کپی؛ فایل‌های طولانی با حافظه صوتی محدود پردازش می‌شوند.
- راهنمای فنی، پیش‌نیازهای ساخت Rust/NDK و محدودیت‌ها: [docs/TRANSCRIPTION.md](docs/TRANSCRIPTION.md).

## 📄 مجوز

کد پروژه تحت [GNU GPL v3.0 or later](LICENSE) منتشر شده است.
موارد ثالث: **LAME 3.100 (LGPL v2)** — سورس در `app/src/main/cpp/lame/` همراه مخزن است؛
**فونت وزیرمتن (OFL 1.1)**؛ جزئیات در [THIRD_PARTY.md](THIRD_PARTY.md).

---

<div dir="rtl">

توسعه‌دهنده: **fotros0002** · مخزن رسمی: https://github.com/fotros0002/ava-studio

</div>
