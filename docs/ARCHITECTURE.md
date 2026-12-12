# معماری AVA Studio

<div dir="rtl">

## نمای کلی

AVA با **Clean Architecture + MVVM** و یک **موتور صوتی مستقل** ساخته شده است.
لایه Presentation هیچ منطق پردازش صوتی ندارد؛ همه پردازش‌ها در `audio/` و روی نخ‌های جدا اجرا می‌شوند.

```
┌────────────────────────── Presentation (Compose) ──────────────────────────┐
│  feature/*  :  Screen ها + ViewModel ها (StateFlow فقط-خواندنی)             │
│  core.designsystem : Theme، رنگ‌ها، تایپ وزیرمتن، Orb/Spectrum/Waveform      │
│  core.navigation   : NavHost + BottomBar / NavigationRail                   │
└───────────────▲─────────────────────────────────────────┬──────────────────┘
                │ State/Event                              │ UseCase
┌───────────────┴──────────────── Domain ──────────────────▼──────────────────┐
│  model/ (Recording, Bookmark, RecordSettings, ...)                          │
│  repository/ (interface)        usecase/ (Save, Delete)                     │
└───────────────▲─────────────────────────────────────────┬──────────────────┘
                │ implements                               │ calls
┌───────────────┴───────────────── Data ───────────────────▼──────────────────┐
│  data.db        Room (RecordingEntity, BookmarkEntity, DAO)                 │
│  data.settings  DataStore Preferences                                       │
│  data.files     AudioFileManager (archive/temp/import/export/share)         │
│  data.repository Room + DataStore implementations                           │
└───────────────▲─────────────────────────────────────────────────────────────┘
                │
┌─────────────────────────── Audio Engine ────────────────────────────────────┐
│  audio.recording  RecorderEngine (AudioRecord loop) + RecordingService FGS  │
│  audio.processing FftProcessor (radix-2 FFT)  + AudioDecoder (MediaCodec)   │
│  audio.encoding   Mp3Encoder JNI (LAME)  ·  WavStreamWriter  ·  AAC/Muxer   │
│  audio.playback   PlaybackService (Media3 MediaSession)                     │
│  audio.editor     EditorEngine (segments, undo/redo, re-encode export)      │
└──────────────────────────────────────────────────────────────────────────────┘
```

## جریان ضبط

1. UI مجوز میکروفون را می‌گیرد و `RecorderEngine.start(settings)` را صدا می‌زند.
2. `AudioRecord` (source انتخابی، 16-bit PCM) با بافر ۴ برابر حداقل ساخته می‌شود.
3. نخ اختصاصی `ava-record-loop` هر 2048 فریم می‌خواند:
   - RMS → `level`؛ Peak → نمایشی + آرشیو Peaks
   - هر دو چانک یک‌بار FFT → 42 باند لگاریتمی → `bands`
   - Encode استریمی به فایل temp واقعی (MP3/WAV/M4A)
4. `RecordingService` (FGS microphone) اعلان دائمی می‌سازد؛ Pause/Resume/Stop از اعلان.
5. `stop()` فایل را نهایی و `StoppedRecording` را به UI می‌دهد؛ ذخیره با `SaveRecordingUseCase`
   فایل را به `filesDir/recordings/{uuid}.mp3` منتقل و در Room ثبت می‌کند.

## جریان ویرایش

`AudioDecoder` فایل را به PCM16 (فایل temp روی دیسک) + Peaks رمزگشایی می‌کند؛
`EditorEngine` عملیات را روی **لیست Segments** اعمال می‌کند (بدون تغییر فایل اصلی)؛
خروجی با خواندن بازه‌های PCM و encode استریمی ساخته می‌شود.

## مدیریت منابع

- AudioRecord/WakeLock/NoiseSuppressor/Encoder در `finally` آزاد می‌شوند.
- FFT هر ۲ چانک (~۹۰ms) محاسبه می‌شود تا CPU کنترل شود.
- WorkManager روزانه temp ها را پاک می‌کند.
- Peaks فایل‌های بلند در Room به‌صورت BLOB Float32 ذخیره می‌شوند (کم‌حجم).

</div>
