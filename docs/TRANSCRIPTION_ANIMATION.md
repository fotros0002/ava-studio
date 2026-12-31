# انیمیشن «تبدیل صوت به متن» — SVG واقعی در خود اپلیکیشن

## تصمیم نهایی (نهایی‌شده در مأموریت اعتبارسنجی)

**فایل SVG متحرک واقعی، رندر رسمی و استفاده‌شده در خود اپلیکیشن است** — نه
فقط یک دارایی در مخزن:

- دارایی: `app/src/main/assets/animation/transcription_states.svg`
  (SVG متحرک با CSS Keyframes، شش وضعیت کامل، خودکفا، بدون اینترنت/GIF،
  با پشتیبانی `prefers-reduced-motion`، خطوط RTL).
- رندرکننده در اپ: `TranscriptionSvgAnimation.kt` — یک WebView سبک که همان
  فایل asset را بارگذاری می‌کند و وضعیت کلاس ریشه و متغیر `--fill` را از
  **وضعیت واقعی** `TranscriptionOrchestrator.TaskState` به‌روزرسانی می‌کند:

| وضعیت واقعی Task | کلاس SVG |
|---|---|
| QUEUED / PREPARING / DECODING | `state-preparing` |
| TRANSCRIBING / SAVING | `state-processing` |
| COMPLETED | `state-completed` (+ `--fill = 1`) |
| STOPPED / CANCELLED | `state-paused` |
| FAILED | `state-error` |
| IDLE | `state-idle` |

- درصد پیشرفت خطوط متنی SVG از `TaskState.progress` واقعی موتور می‌آید
  (متغیر CSS `--fill`)؛ انیمیشن هرگز تزئینی-مستقل نیست.

## محدودیت فنی که مستند شد و راه‌حل آن

- Compose رندرکنندهٔ بومی SVG متحرک ندارد؛ تنها مسیرهای ممکن:
  WebView، کتابخانهٔ شخص ثالث، یا AnimatedVectorDrawable.
- AnimatedVectorDrawable رد شد: انیمیشن‌هایش tween از پیش‌تعریف‌شده‌اند و
  **نمی‌توان مقدار progress واقعی موتور را به آن داد** — الزام اصلی مأموریت
  «اتصال به وضعیت واقعی» است.
- راه‌حل انتخابی: **WebView سبک با همان فایل SVG** با این مهارها:
  - WebView فقط تا وقتی این composable روی صفحه است زنده است
    (`DisposableEffect` → `stopLoading()` + `destroy()`)؛
  - بارگذاری از asset محلی — هیچ شبکه‌ای در کار نیست؛
  - صفحهٔ SVG خودش هیچ JS اجرا نمی‌کند (فقط CSS)؛ تنها JS، همان به‌روزرسانی
    وضعیت است که از Kotlin push می‌شود (`evaluateJavascript`);
  - کاهش حرکت: هم `prefers-reduced-motion` در خود SVG و هم تزریق
    stylesheet غیرفعال‌کنندهٔ انیمیشن وقتی `ANIMATOR_DURATION_SCALE = 0` است؛
  - `LOAD_NO_CACHE` + پس‌زمینهٔ شفاف + بدون zoom/scrollbar.
- نسخهٔ قبلی Canvas حذف شد تا هیچ پیاده‌سازی موازی‌ای باقی نماند.

## آزمون

- اعتبار XML فایل SVG در CI-checkable حالت تأیید شده (parser XML).
- حالت‌بندی SVG در خود اپ با «گزارش تبدیل» صفحهٔ Transcription دیده می‌شود:
  آماده‌سازی → پردازش (خطوط با پیشرفت واقعی پر می‌شوند) → تکمیل/توقف/خطا.
