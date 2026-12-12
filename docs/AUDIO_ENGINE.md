# Audio Engine

<div dir="rtl">

## ضبط (AudioRecord)

- منبع ورودی: قابل انتخاب (DEFAULT / MIC / VOICE_RECOGNITION / UNPROCESSED)
- فرمت ضبط: PCM 16-bit، 44.1 یا 48 kHz، Mono (پیش‌فرض) یا Stereo
- بافر: ۴× حداقل بافر سیستم → مقاومت در برابر کندی UI
- نخ ضبط با اولویت MAX؛ مکث با `AudioRecord.stop()` و ادامه با `startRecording()`
  (تایمر بر اساس شمارش واقعی فریم‌هاست، نه ساعت)
- خطاهای `read() < 0` (قطع میکروفون) → پیام کاربر + آزادسازی کامل + عدم ذخیره فایل خراب
- WakeLock جزئی برای ادامه ضبط با صفحه خاموش

## تحلیل زنده

- **RMS** برای سطح صدا (سوییچ نرم با `animateFloatAsState` در UI)
- **FFT**: پنجره 2048 نقطه‌ای، Hann، Cooley–Tukey بازگشتی-تکراری با bit-reversal؛
  42 باند لگاریتمی بین 60Hz تا 16kHz؛ نرمال‌سازی 0..1
- **Peaks**: هر چانک یک Peak (حدود 43ms)؛ لیست نمایشی 130 نقطه‌ای؛
  آرشیو کامل برای Thumbnail و Waveform پخش‌کننده

## رمزگذاری

| فرمت | موتور | جزئیات |
| --- | --- | --- |
| MP3 (پیش‌فرض) | libmp3lame 3.100 (JNI, NDK) | CBR 128/192/320، quality=2، بدون Xing tag (استریم) |
| WAV | WavStreamWriter | RIFF/PCM16، هدر در close نهایی می‌شود |
| M4A | MediaCodec AAC-LC + MediaMuxer | PTS پیوسته با شمارش فریم |

همه رمزگذارها **استریمی** هستند: داده حین ضبط مستقیم به فایل temp می‌رود؛
ضبط طولانی‌مدت حافظه را اشغال نمی‌کند و Cancel فقط فایل temp را حذف می‌کند.

## پخش

Media3 `MediaSessionService` + `ExoPlayer`:
AudioAttributes با handleAudioFocus=true، `handleAudioBecomingNoisy=true`؛
UI با `MediaController` (SessionToken) متصل می‌شود؛ پخش بین صفحات و پس از خروج ادامه دارد.

## مدیریت Audio Focus و مسیر خروجی

- پخش: Focus درخواست می‌شود (pause on loss)؛ قطع هدست → توقف خودکار
- ضبط: تغییر میکروفون با توقف/ادامه session مدیریت می‌شود؛ NoiseSuppressor در صورت وجود

</div>
