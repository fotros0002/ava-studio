# PHYSICAL_DEVICE_REPORT — AVA Studio (دور نهایی راستی‌آزمایی انتشار)

> **یادداشت نام‌گذاری:** طبق درخواست مأموریت، این سند با نام `PHYSICAL_DEVICE_REPORT.md` نگهداری می‌شود؛ محیط اجرای واقعی این دور **دستگاه مجازی Android (Android Virtual Device)** است — مطابق آخرین دستور کار («تأیید عملکرد واقعی روی گوشی Android مجازی»). اجرای روی گوشی فیزیکی واقعی در این فرصت انجام نشد و با وضعیت `NOT RUN` در `KNOWN_LIMITATIONS.md` ثبت شده است.

- **برنچ:** `qa/physical-device-final-20261213` · **PR:** #4 · **پایه:** `main` (روی `main` هیچ تغییری اعمال نشده؛ Merge و Release تا تأیید نهایی انجام نشده است)
- **روی چه پایه‌ای ساخته شده:** دور قبلی Device-Based QA (PR #3، برنچ `qa/full-ux-functional-20261212`، ران نهایی 49083556514 — 33/34 PASS) به‌طور کامل حفظ شده و این برنچ از سرِ همان شاخه ساخته شد (`03c061a`).
- **چرخه اجرا:** Audit → Install → Launch → Interact → Capture → Diagnose → Fix → Retest، چهار تکرار کامل روی runnerهای واقعی GitHub Actions (KVM).

## ۱. محیط واقعی اجرا (شواهد: `device_env.txt`، `adb_devices.txt`)

| مورد | مقدار |
|---|---|
| دستگاه | `sdk_gphone64_x86_64` (Android Virtual Device, Pixel 2 profile) |
| نسخه Android | 15 (API 35)، `google_apis`، x86_64 |
| نمایشگر | 1080×1920 @ 420dpi، بدون پنجره (`-no-window -gpu swiftshader_indirect`) |
| شتاب‌دهنده | KVM روی runner میزبان GitHub (udev fix `99-kvm4all.rules`) |
| اعتبارسنجی فایل خروجی | ffmpeg 8.0.1 (`ffprobe` مدت/کدک/کانال + decode کامل) |
| ورودی کاربر | لمس واقعی (`input tap/swipe`) + درخت دسترس‌پذیری (uiautomator) |
| لاگ | `logcat -v threadtime` پیوسته در کل نشست (~۴۵ دقیقه) |

## ۲. اصلاحات کد این دور (در دامنهٔ مجاز)

| شناسه | شدت | مؤلفه | شرح | وضعیت |
|---|---|---|---|---|
| BUG-004 | High | `RecorderEngine` | ضبط هرگز Audio Focus درخواست نمی‌کرد؛ تماس/هشدار سیستمی ضبط را متوقف نمی‌کرد. اکنون کل نشست `AUDIOFOCUS_GAIN` می‌گیرد، روی هر نوع از دست دادن فوکوس مکث می‌کند (بدون resume خودکار — عمدی)، و در stop/cancel فوکوس را آزاد می‌کند | **FIXED و روی دستگاه راستی‌آزمایی شد** (CALL-01/NOAUTO-01/RES-01) |
| UX-03 | Medium | `DashboardViewModel` | ذخیرهٔ ضبط بدون هیچ پیام موفقیت بود؛ اکنون پس از تکمیل واقعی use-case، Toast ««…» در آرشیو ذخیره شد» (LENGTH_LONG) نمایش داده می‌شود | **FIXED و روی دستگاه راستی‌آزمایی شد** (SAVE-MSG-01 + اسکرین‌شات `toast_during.png`) |
| QA-DEF-006 | Low | درایور QA | ردیاب کنترل‌ها با پیمایش چندمرحله‌ای + dump تازه (`find_scroll_tap`)؛ سوایپ روی ناحیهٔ موج زنده ممکن است مصرف شود | FIXED (هر دو درایور) |
| QA-DEF-007 | Low | درایور QA | یافتن سوییچ «ضبط استریو» با پیمایش به پایین (`scroll_top` هرگز به آن نمی‌رسید) | FIXED |
| QA-DEF-008 | Low | درایور QA | نام فایل‌های آرشیو UUID است؛ «جدیدترین فایل» با diff فهرست قبل/بعد گرفته می‌شود نه `sort` | FIXED |
| QA-DEF-009 | Low | درایور QA | کپی آرشیو async است؛ pull تا رسیدن بایت‌های واقعی تکرار می‌شود (پull 0-byte در ران 49111821115) | FIXED |

گیت رگرسیون: `testDebugUnitTest` + `connectedDebugAndroidTest` **41/41** و `lintDebug`/`assembleDebug/Release` روی همهٔ HEADهای این دور سبز ماندند (ران‌های `android-qa.yml`)؛ هیچ تستی حذف/کاهش نیافت.

## ۳. جدول سناریوها (ماتریس نهایی — ۵۵ سناریو)

وضعیت‌ها از جدول `qa_results.md` ران‌های واقعی برداشته شده‌اند. ران مرجع این سند: **49116906322** (روی commit کد `6d32193`، ۴۷.۵ دقیقه اجرا؛ نتیجه: SUCCESS)؛ ران‌های پشتیبان با همان نتیجه‌ها: 49106196946 و 49111821115 (روی `f732e45` و `f1e1279`).

| id | سناریو | وضعیت | شواهد |
|---|---|---|---|
| INSTALL-01 | نصب debug APK روی دستگاه مجازی | PASS | `adb install -r` خروجی Success |
| LAUNCH-01 | فرایند برنامه پس از launch زنده است | PASS | `pidof` + `am start -W` در `launch.txt` |
| UI-READY-01 | داشبورد و نوار ناوبری رندر شده | PASS | `01_dashboard.png` |
| NAV-01 | تب ضبط از نوار پایین باز می‌شود | PASS | `02_record_idle.png` |
| PERM-01 | ردِ دسترسی میکروفون از دیالوگ واقعی سیستم → ضبط شروع نمی‌شود و برنامه پاسخ‌گو می‌ماند | PASS | `03_permission_dialog.png`، `04_permission_denied.png` |
| PERM-02 | پذیرش دسترسی → ضبط واقعاً شروع می‌شود («در حال ضبط») | PASS | `05_permission_granted.png` |
| A11Y-01 | همهٔ نودهای clickable برچسب (text/contentDescription خود یا فرزند) دارند | PASS | `a11y_record.txt`، `a11y_record.xml` |
| REC-01 | شروع ضبط → وضعیت واقعی «در حال ضبط» | PASS | `06_recording.png` |
| TIMER-01 | تایمر روی صفحه در حین ضبط جلو می‌رود (7s → 16s) | PASS | `tree_02_recording.txt` |
| REC-02 | مکث → وضعیت «ضبط متوقف شده» | PASS | `07_paused.png` |
| REC-03 | ادامه → دوباره «در حال ضبط» | PASS | همان |
| REC-04 | ثبت نشانک در حین ضبط بدون crash | PASS | `logcat_full.txt` |
| FGS-01 | RecordingService به‌صورت foreground (نوع microphone) ثبت است | PASS | `services.txt` |
| FGS-ACT-01 | لمس اکشن «مکث» از سایهٔ اعلان | **BLOCKED (ابزاری)** | dump پنجرهٔ سایه در دسترس uiautomator نیست؛ خود اکشن‌ها در `notification.txt` موجودند |
| REC-05 | توقف روی کنترل اصلی → صفحهٔ پیش‌نمایش/ذخیره (ایمن به دابل‌تپ) | PASS | `10_save_dialog.png` |
| SAVE-MSG-01 | پیام موفقیت ذخیره نمایش داده می‌شود | PASS | pixel-diff نوار toast + `toast_during.png` / `toast_after.png` |
| FILE-01 | فایل ذخیره‌شده در آرشیو برنامه وجود دارد (0 → 1) | PASS | `run-as` count |
| CANCEL-01 | لغو در حین ضبط → دیالوگ تأیید → READY، بدون فایل | PASS | `12_after_cancel.png` |
| SEQ-01 | پنج ضبط متوالی کامل (record→stop→save ×۵) و رشد آرشیو (1 → 6) | PASS | `seq_take_1..5.png` |
| DECODE-01 | همهٔ فایل‌های MP3 آرشیو با ffmpeg بدون خطا decode می‌شوند (6/6) | PASS | `ffprobe_validation.txt` |
| LOCK-01 | خاموش‌شدن صفحه ۹۰ ثانیه در میانهٔ ضبط: ضبط ادامه یافت (تایمر 8s → 107s) | PASS | `13_after_unlock.png` |
| BG-02 | ۴۰ ثانیه HOME در حین ضبط: فرایند زنده | PASS | `pidof` |
| LONG-01 | ضبط طولانی ≥۱۰ دقیقه کامل شد (مدت گزارش‌شده 00:10:19) | PASS | `14_long_before_stop.png` |
| LONG-02 | فایل ۱۰ دقیقه‌ای با ffprobe: مدت واقعی ≥۵۸۰s و decode تمیز | PASS | **619.9s / 14.9MB / mp3 / decode_rc=0** |
| FMT-WAV-01 | ضبط WAV: `pcm_s16le`، decode تمیز | PASS | `format_wav.png` |
| FMT-M4A-01 | ضبط M4A: `aac`، decode تمیز | PASS | `format_m4a.png` |
| FMT-MP3-01 | ضبط MP3: `mp3`، decode تمیز | PASS | `format_mp3.png` |
| SET-02 | سوییچ استریو در DataStore ماندگار می‌شود | PASS | digest `ava_settings.preferences_pb` تغییر کرد |
| SET-04 | ضبط استریو: ffprobe ۲ کانال گزارش می‌کند | PASS | `channels=2` |
| SET-03 | اجرای مجدد پس از force-stop بدون مشکل | PASS | `21_library_after_restart.png` |
| SET-01 | صفحهٔ تنظیمات با بخش‌های میکروفون/آرشیو باز می‌شود | PASS | `26_settings.png` |
| LIB-01 | کتابخانه ضبط‌ها را فهرست می‌کند | PASS | `15_library.png` |
| LIB-02 | UI جست‌وجو باز می‌شود | PASS | `23_search_filtered.png` |
| SEARCH-01 | تایپ کوئری فارسی با adb | **BLOCKED (ابزاری)** | `input text` فارسی نمی‌پذیرد؛ منطق جست‌وجو unit-test و SEARCH-02/03 پوشش ASCII هستند |
| SEARCH-02 | کوئری ASCII فهرست را فیلتر می‌کند (5 → 4) | PASS | `23_search_filtered.png` |
| SEARCH-03 | کوئری بدون نتیجه → فهرست خالی | PASS | `24_search_nomatch.png` |
| PLAYER-01 | پلیر از آیتم کتابخانه باز می‌شود | PASS | `16_player.png` |
| PLAY-01 | پخش واقعی: فریم‌های پیشرفت تغییر می‌کنند + session فعال | PASS | `17/18_player_playing*.png`، `media_session.txt` |
| PLAY-02 | مکث/ادامهٔ پخش با تغییر برچسب خودِ کنترل («مکث»↔«پخش») | PASS | `19_player_pause_resume.png` |
| HEADSET-01 | مسیر نرم‌افزاری قطع هدفون: پخش `AUDIO_BECOMING_NOISY` → مکث شد | PASS | `becoming_noisy_probe2.txt` (روتینگ فیزیکی هدفون: NOT TESTED — سخت‌افزار) |
| NEXT-01 | ناوبری فایل بعدی/قبلی بدون crash | PASS | `logcat_full.txt` |
| CALL-02 | تماس ورودی در حین پخش → پخش مکث/duck می‌شود | PASS | `media_session` |
| CALL-01 | تماس ورودی در حین ضبط → loss فوکوس → ضبط مکث شد (اثبات BUG-004) | PASS | `20_call_paused_recording.png` + لاگ `audio focus loss` |
| NOAUTO-01 | پس از پایان تماس، ضبط خودبه‌خود resume نمی‌شود (طراحی عمدی) | PASS | همان |
| CALL-RES-01 | resume کاربر پس از تماس → دوباره ضبط | PASS | همان |
| CALL-02B | ذخیرهٔ تمیز تایم پس از تماس | PASS | `run-as` count |
| RES-01 | آزادسازی AudioRecord/Focus: پشتهٔ focus پس از توقف خالی است | PASS | `dumpsys_audio_end.txt` |
| RES-02 | MediaSession پس از بستن پلیر PLAYING نیست | PASS | `media_session_end.txt` |
| PERSIST-01 | آرشیو پس از force-stop + اجرای مجدد دست‌نخورده (۱۲ فایل = ۱۲ فایل) | PASS | `21_library_after_restart.png` |
| LIB-PERSIST | کتابخانه پس از restart همهٔ فایل‌ها را نشان می‌دهد | PASS | همان |
| INCOMPLETE-01 | kill در میانهٔ ضبط: فایل temp یتیم مدیریت می‌شود، restart تمیز، آرشیو سالم | PASS | `22_after_midkill.png`، `TempCleanupWorker` |
| ROT-01 | چرخش به افقی بدون crash | PASS | `27/28_*landscape.png` |
| RTL-01 | ناوبری فارسی RTL کامل رندر می‌شود | PASS | برچسب‌های خانه/ضبط/فایل‌ها/ویرایش/بیشتر |
| MEM-01 | رشد PSS کل نشست: **+25.8MB < 30MB** (111.6MB → 137.5MB) | PASS | `meminfo_timeline.txt` |
| CRASH-01 | صفر FATAL/ANR در کل نشست (~۴۵ دقیقه تعامل) | PASS | `crash_scan.txt` خالی |

**جمع (کارنامهٔ ران 49116906322): ۵۵ سناریو — PASS=53 — FAIL=0 — BLOCKED=2 (هر دو ابزاری، نه نقص محصول).**

## ۴. تحلیل فنی فایل‌های خروجی (ffprobe — `ffprobe_validation.txt`)

| نمونه | مدت واقعی | حجم | کدک | کانال | decode |
|---|---|---|---|---|---|
| ضبط طولانی MP3 | **620.1s (10:20)** | 14.9MB | mp3 | 1 | تمیز |
| WAV | 46.5s | 4.46MB | pcm_s16le | 1 | تمیز |
| M4A | 46.5s | 1.13MB | aac | 1 | تمیز |
| MP3 استریو | 45.5s | 1.09MB | mp3 | **2** | تمیز |
| ۵× ضبط متوالی MP3 | 44.5s…109.9s | ~1.05MB هر یک | mp3 | 1 | تمیز (5/5) |

مدت‌های بالای ۴۰ ثانیه در نمونه‌های کوتاه سربار retry درایور است (نه رفتار اپ)؛ سنجه‌های راستی‌آزمایی، مدت/کدک/کانال/decode فایل واقعی هستند.

## ۵. UX — بررسی دستی کنترل‌ها (اسکرین‌شات‌محور)

- همهٔ کنترل‌های ضبط (orb اصلی، مکث/ادامه، ثبت نشانک، توقف، لغو) لمس‌پذیر و دارای برچسب دسترس‌پذیری‌اند؛ ردیف ثانویه یک اسکرول زیرِ پنل موج است (رفتار طراحی‌شده، UX-01 دور قبل).
- دکمهٔ توقف در هر دو حالت orb و ردیف کنترل‌ها به صفحهٔ پیش‌نمایش/ذخیره می‌رسد و به دابل‌تپ ایمن است (REC-05).
- نمایش زمان و وضعیت: pill وضعیت + تایمر HH:MM:SS + حجم زنده + چیپ فرمت/بیت‌ریت (TIMER-01، `06_recording.png`).
- پیام ذخیرهٔ موفق اکنون نمایش داده می‌شود (UX-03، `toast_during.png`).
- کتابخانه/پلیر/جست‌وجو/حذف گروهی همه کار می‌کنند؛ RTL و لیبل‌های فارسی سالم‌اند (RTL-01).
- تنظیم استریو واقعاً دو-کاناله ضبط می‌کند (SET-04) و در DataStore ماندگار است (SET-02).
- دسترس‌پذیری: هر نود clickable برچسب دارد (A11Y-01).

## ۶. حکم نهایی این دور

- **محیط مجازی:** همهٔ الزامات ماتریس نهایی با شواهد PASS شدند (53/55؛ 0 FAIL)؛ دو مورد BLOCKED صرفاً ابزاری است و نقص محصول نیست.
- **گوشی فیزیکی:** NOT RUN — فهرست موارد وابسته به سخت‌افزار در `KNOWN_LIMITATIONS.md` ثبت است.
- APK نصب‌شدنی متناظر با commit نهایی، به‌همراه SHA-256، در PR #4 و پوشهٔ artifacts ران `device-qa-final.yml` ثبت شده است.

## ۷. APK تحویلی

- مسیر CI: هر ران از `device-qa-final.yml` فایل `app/build/outputs/apk/debug/app-debug.apk` را به‌عنوان artifact با نام `ava-debug-apk-<github-sha>` آپلود می‌کند (retention ۳۰ روز).
- APK ران مرجع (49116906322) با کد commit `6d32193` بیلد شده؛ commit نهایی این PR فقط `qa/docs/**` اضافه می‌کند و ران گسپچ (workflow_dispatch) روی همان commit نهایی نیز APK را با نام `ava-debug-apk-<final-sha>` تولید می‌کند.
- فایل APK و SHA-256 آن در توضیحات PR #4 ثبت می‌شود.
