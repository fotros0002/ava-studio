# تبدیل صوت به متن آفلاین (TinyASR)

<div dir="rtl">

## هدف

افزودن قابلیت مستقل «تبدیل صوت به متن» به AVA Studio اندروید، با پردازش صددرصد محلی پس از دریافت مدل. فایل صوتی و متن کاربر نباید به هیچ سرور یا API ارسال شوند.

## موتور و مدل‌های اولیه

- موتور: [TinyASR](https://github.com/dkaraush/tinyasr)، کتابخانه Rust با C API.
- مدل پیش‌فرض فارسی: بسته فارسی TinyASR با کد زبان `fa` (حدود 34.2 MiB طبق جدول بنچمارک upstream).
- گزینه آزمایشی دوزبانه: بسته `en-fa` برای گفتارهای فارسی/انگلیسی؛ فقط پس از تأیید وجود و سازگاری فایل در manifest رسمی فعال شود.
- مدل آزمایشی فارسی بهینه‌شده: [Shenava Rizeh v1.5](https://huggingface.co/Reza2kn/Shenava-Rizeh-v1.5)، حدود 34 MB؛ به‌عنوان گزینه آزمایشگاهی و نه مدل پیش‌فرض.
- مدل‌های کمکی موردنیاز موتور (Silero VAD و در صورت فعال بودن پاراگراف‌بندی tinypar) باید جداگانه با نسخه و SHA-256 ثبت و مدیریت شوند.

هیچ فایل مدل باینری بزرگی نباید بدون ضرورت در Git نگهداری شود. مدل‌ها از منبع رسمی با HTTPS دریافت، checksum آن‌ها اعتبارسنجی و در فضای خصوصی اپ ذخیره شوند. تا پیش از دریافت موفق مدل، قابلیت باید وضعیت «نیازمند دریافت مدل» را نشان دهد.

## معماری پیشنهادی

- `feature.transcription`: صفحه Compose فارسی/RTL، انتخاب فایل از Storage Access Framework، انتخاب مدل/زبان، پیشرفت، لغو، نمایش متن و خروجی.
- `domain`: قراردادهای `TranscriptionRepository`، `TranscriptionJob`، `TranscriptSegment` و UseCaseها.
- `data`: دانلود امن و resumeپذیر مدل، manifest نسخه‌دار، SHA-256، نگهداری مدل در `noBackupFilesDir/models` و ذخیره خروجی‌ها.
- `audio.processing`: استفاده مجدد از MediaCodec/AudioDecoder موجود برای decode فایل‌های پشتیبانی‌شده به PCM تک‌کاناله 16 kHz float32؛ قطعه‌بندی استریمی برای جلوگیری از بارگذاری فایل بلند در RAM.
- `tinyasr`: ساخت Rust به‌صورت Android native library با C API و بسته‌بندی ABIهای پشتیبانی‌شده؛ JNI باید lifecycle مدل/session/file را ایمن مدیریت کند.
- خروجی موتور JSON eventهاست؛ parser باید رویدادهای commit/partial/replace و timestampها را به مدل دامنه تبدیل کند.
- پردازش فایل‌های طولانی باید از API فایل TinyASR (push/next/finish) با حافظه صوتی محدود استفاده کند؛ UI با WorkManager/Foreground Service و اعلان قابل لغو اجرا شود.

## جریان کاربر

1. کاربر فایل صوتی را از فایل‌گزین اندروید انتخاب می‌کند یا یک ضبط موجود در آرشیو AVA را برمی‌گزیند.
2. اپ فرمت را با MediaCodec تشخیص و به PCM 16 kHz mono float تبدیل می‌کند؛ فایل اصلی بدون تغییر می‌ماند.
3. اگر مدل موجود نیست، صفحه دریافت مدل و حجم دقیق/فضای موردنیاز را نشان می‌دهد.
4. پس از تأیید checksum و load موفق مدل، تبدیل در نخ پس‌زمینه آغاز می‌شود.
5. نتیجه با زمان شروع/پایان کلمات، قابلیت ویرایش، کپی و ذخیره محلی نمایش داده می‌شود.
6. خطا، قطع فرایند، کمبود فضا و لغو باید وضعیت پایدار و قابل بازیابی داشته باشند.

## حریم خصوصی و آفلاین

- هیچ مجوز INTERNET برای اجرای تبدیل لازم نیست؛ تنها دریافت اولیه مدل به اینترنت نیاز دارد.
- بعد از نصب مدل، تبدیل باید در حالت Airplane Mode موفق باشد.
- URI فایل ورودی فقط با مجوز موقت SAF خوانده شود؛ محتوا به فضای عمومی یا سرور کپی نشود.
- هیچ telemetry، crash payload یا log نباید صوت یا متن تشخیص‌داده‌شده را ثبت کند.

## مجوزها و اعلان‌ها

TinyASR و مدل‌های رسمی آن GPL-3.0-or-later هستند. توزیع APK/AAB حاوی کتابخانه یا وزن‌های مدل مستلزم رعایت GPL و فراهم‌کردن Corresponding Source و متن مجوز برای نسخه دقیق توزیع‌شده است. پیش از انتشار باید وضعیت مجوز تمام فایل‌های مدل، Silero VAD، tinypar، Rust dependencies و روش ارائه سورس build بازبینی شود. مجوز GPL موتور را نباید با مجوز قبلی Apache-2.0 پروژه مخلوط و بدون بررسی اعلام کرد؛ اعلان‌های فایل‌های موجود و تاریخچه مجوز آن‌ها حفظ شوند.

## معیارهای پذیرش

- [ ] مدل فارسی دریافت و SHA-256 آن اعتبارسنجی شود.
- [ ] مدل روی arm64-v8a و armeabi-v7a build و load شود؛ x86_64 برای emulator/CI.
- [ ] تبدیل WAV/MP3/M4A/AAC/OGG/FLAC (مطابق codecهای دستگاه) و گزارش روشن برای فرمت نامعتبر.
- [ ] تست فایل ۳۰ و ۶۰ دقیقه‌ای با مصرف RAM محدود و پیشرفت قابل مشاهده.
- [ ] تست قطع/ادامه دانلود، checksum نامعتبر، فضای ناکافی و لغو.
- [ ] تست فارسی با نمونه‌های گفتار تمیز، نویزی، سخنرانی و چند گوینده؛ ثبت WER/CER بدون ادعای دقت اثبات‌نشده.
- [ ] تست Airplane Mode پس از دریافت مدل و تأیید عدم ارسال شبکه‌ای.
- [ ] تست RTL، کپی، ویرایش، ذخیره متن و export.
- [ ] Build Debug/Release، lint و unit/instrumentation tests در CI.

## منابع upstream

- https://github.com/dkaraush/tinyasr
- https://huggingface.co/TelegramMessenger/TinyASR
- https://huggingface.co/Reza2kn/Shenava-Rizeh-v1.5
- https://github.com/bbqsrc/cargo-ndk

</div>


## Implemented integration (feature branch)

The Android feature now includes:
- Persian model and Silero VAD download from the pinned upstream commit, with exact byte-count and Git blob SHA-1 validation before gzip extraction.
- Model storage under `noBackupFilesDir/tinyasr`; audio and transcript remain local.
- Kotlin JNI facade and C++ bridge for TinyASR's file-transcription C API.
- MediaCodec decoding into a temporary PCM file, then streaming mono 16 kHz float chunks to TinyASR to avoid retaining long recordings in memory.
- A Persian Compose screen reachable from More, file selection through Storage Access Framework, progress/cancel state, transcript display and copy.

### Build prerequisites

Initialize the pinned submodule and install Rust 1.85+ plus cargo-ndk:
```bash
git submodule update --init --recursive
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
cargo install cargo-ndk
```
Then build with Android SDK/NDK installed. CMake invokes cargo-ndk for the selected ABI.

### Current limitations to validate before release

- The engine is Persian-only in this first UI; language identification and other language packs are not exposed.
- Supported audio codecs depend on Android MediaCodec implementation. Unsupported input reports a decode error.
- The first model download requires internet; subsequent inference uses only local files.
- Native build, device inference, WER/CER, cancellation under load and memory benchmarks must pass CI/device testing before the PR can be marked ready.
