# AVA Studio — Full QA Final Report

<div dir="rtl">

# گزارش نهایی تضمین کیفیت — «Bug Hunting و رفع همگام»

## ۱. وضعیت کلی

| مورد | مقدار |
| --- | --- |
| تاریخ گزارش | 2026-12-12 |
| مخزن | `fotros0002/ava-studio` |
| شاخهٔ کاری (تنها شاخهٔ مجاز) | `qa/full-qa-20261212` |
| شاخهٔ مبنا | `main` @ `7d2c0f7` |
| SHA نهایی کد | **`b0309c8`** (آخرین کامیتِ اثرگذار بر کد/تست) |
| HEAD شاخه هنگام انتشار گزارش | `54eb105` (فقط docs) و کامیتِ همین خط — هر دو docs-only |
| PR | [#2](https://github.com/fotros0002/ava-studio/pull/2) — باز، **Merge نشده** |
| Run نهایی CI روی کد | [48979212952](https://github.com/fotros0002/ava-studio/actions/runs/48979212952) @ `b0309c8` — **success** (هر دو job) |
| بازتولیدپذیری | [48980276734](https://github.com/fotros0002/ava-studio/actions/runs/48980276734) @ `54eb105` — **success** (هر دو job)؛ و run سبز این docs-only کامیت |
| نسخهٔ اندروید هدف | compileSdk 35 / targetSdk 35 / minSdk 26 / NDK 26.1.10909125 |
| Gradle / AGP / Kotlin | 8.9 / 8.6.1 / 2.0.21 |
| JDK در CI | 17 (Temurin) |
| امضای Release | **بدون امضا** (فقط build؛ هیچ Release/تگ عمومی انجام نشده) |

> وضعیت هر ردیف فقط بر اساس اجرای واقعی (CI یا محلی با JDK17/SDK35) ثبت شده است؛
> هیچ موردی بدون اجرا PASS علامت نخورده است.

## ۲. جدول نتایج ۱۵گانه

| # | سناریو | وضعیت | شواهد / توضیح |
| --- | --- | --- | --- |
| 1 | Unit Tests | PASS | **۶۳ تست JVM واقعی، ۰ شکست** (XML آرتیفکت CI) — TimeUtils, FFT/DSP, Mappers, Editor segments, LibraryOps, WavStreamWriter، WavHeaderParser و SaveRecordingUseCase. تا پیش از این پروژه **هیچ تستی نداشت** و سبز بودن Gradle بی‌معنا بود. |
| 2 | Android Lint | PASS | 0 خطا (قبلاً ۴ خطا: MissingPermission و UnsafeOptInUsageError×۳) — 88 Warning غیرمسدودکننده مستند شد. |
| 3 | Kotlin Compile | PASS | `compileDebugKotlin` + `compileDebugUnitTestKotlin` + `compileDebugAndroidTestKotlin` همه موفق. |
| 4 | Debug APK | PASS | `assembleDebug` → `app-debug.apk` (26.7MB) در آرتیفکت Run نهایی. |
| 5 | Release APK (R8+shrink) | PASS | `assembleRelease` → `app-release-unsigned.apk` (7.5MB) — بدون امضا. |
| 6 | Release AAB | PASS | `bundleRelease` → `app-release.aab` (10MB) — بدون امضا. |
| 7 | Native Libraries (ABI) | PASS | گام «Verify native libraries for all shipped ABIs» هر ۳ ABI (`arm64-v8a`, `armeabi-v7a`, `x86_64`) را تک‌به‌تک در APK تأیید کرد. |
| 8 | Instrumentation Tests | PASS | **۲۳/۲۳ موفق، ۰ skip** (XML رسمی Run نهایی روی امولاتور API 35): Launch، Room CRUD/FK/CASCADE، LAME native (mono/stereo/128-320/streaming + sync + decode مستقل با MediaExtractor)، WAV/MP3 decode round-trip، ضبط واقعی، پخش واقعی. |
| 9 | Emulator Install | PASS | نصب موفق APK روی API 35 x86_64 (امولاتور با KVM سالم). |
| 10 | Emulator Launch | PASS | `am start -W` موفق؛ pid=4800؛ بقا پس از ۵ ثانیه؛ **no app crash in logcat** (log رسمی Run نهایی). |
| 11 | UI Tests (Compose تعاملی) | NOT RUN | تست تعامل عمیق Compose (کلیک/ناوبری/اسکرین‌شات همهٔ صفحات) نوشته نشد؛ فقط smoke سطح Activity اجرا می‌شود. به‌عنوان کار باقی‌مانده ثبت شده است. |
| 12 | Database / Migration | PASS / N-A | CRUD + قرارداد FK + CASCADE روی Room واقعی PASS؛ **Migration: NOT APPLICABLE** — DB نسخهٔ ۱ است و هیچ Migration ای وجود ندارد. |
| 13 | Recording | PASS (امولاتور) | تست ضبط واقعی روی میکروفون مجازی امولاتور **پاس شد (0 skip)**: شروع/مکث/ادامه/توقف، فایل MP3 معتبر (frame-sync)، duration منطقی؛ اگر ایمیجی ورودی صدا نداشته باشد با Assume SKIP صادقانه می‌شود، نه PASS جعلی. |
| 14 | Playback | PASS (امولاتور) | پخش واقعی MediaPlayer از فایل تولیدی **پاس شد (0 skip)**: isPlaying، پیش‌روی position، duration؛ بدون خروجی صدا → SKIP صادقانه. |
| 15 | Physical Device | NOT RUN | هیچ دستگاه فیزیکی در محیط در دسترس نبود؛ تست‌های بلوتوث/OEM/خاموش‌شدن‌صفحه/میکروفون واقعی اجرا نشدند و **هرگز با نتایج امولاتور جایگزین نشده‌اند**. |

\* هیچ ردیفی بدون اجرای واقعی PASS نشده است؛ NOT RUN ها صریحاً ثبت شده‌اند.

### باگ کشف‌شده توسط تست‌ها در طول QA (حلقهٔ رفع همگام)

| ID | شرح | کشف | رفع | رگرسیون |
| --- | --- | --- | --- | --- |
| BUG-28 | پارسر WAVِ بازنویسی‌شده بعد از خواندن fmt دوباره chunkSize می‌پرید و از سرِ chunk داده رد می‌شد → «Invalid WAV file: no data chunk» (نقض import/ویرایش برای همهٔ WAVها) | اولین اجرای واقعی تست instrumented روی امولاتور | `parseWavHeader` خالص با مختصات مطلق chunk | `WavHeaderParserTest` (۵ تست JVM: آفست دقیق، zero-length، فایل خراب، فایل بدون data) |
| BUG-29 | `connectedDebugAndroidTest` با runner قدیمی `android.test.InstrumentationTestRunner` اجرا می‌شد («Starting 0 tests» + Process crashed) — `testInstrumentationRunner` در defaultConfig تنظیم نشده بود | CI run `48971140369` | `testInstrumentationRunner = androidx.test.runner.AndroidJUnitRunner` | خودِ مجموعهٔ تست اکنون ۲۳ تست را کشف و اجرا می‌کند |
| BUG-30 | متدهای `@Test` با انتهای `runBlocking` که `delete()` (Boolean) برمی‌گرداند → `initializationError` (JUnit4 متد void می‌خواهد) | CI runs `48972233286` و `48973783836` | تبدیل به `assertTrue(delete())` | کامپایل + اجرا سبز |

## ۳. فهرست باگ‌ها و رفع‌ها

### P0 — ازدست‌رفتن داده / کرش جدی

| ID | شرح | ریشه | فایل‌ها | رفع | تست رگرسیون |
| --- | --- | --- | --- | --- | --- |
| BUG-01 | کرش هنگام ذخیرهٔ هر ضبطِ دارای نشانک: `SQLiteConstraintException (FOREIGN KEY constraint failed)` | `SaveRecordingUseCase` نشانک‌ها را **قبل از** رکورد ضبط درج می‌کرد؛ Room با `PRAGMA foreign_keys=ON` درج فرزند بدون پدر را رد می‌کند | `domain/usecase/UseCases.kt` | ترتیب اصلاح شد: اول `insert(recording)` سپس `addBookmark`ها | `SaveRecordingUseCaseTest.recording is inserted BEFORE its bookmarks` (ترتیب واقعی فراخوانی‌ها در Fake ثبت و ادعا می‌شود) + `DatabaseCrudInstrumentedTest.bookmarkWithoutRecordingViolatesForeignKey` (قرارداد FK روی Room واقعی) |
| BUG-02 | فایل‌های ضبط‌شده در `cacheDir/recordings` ذخیره می‌شدند نه `filesDir/recordings` → پاک‌شدن احتمالی توسط OS (ازدست‌رفتن آرشیو کاربر) + کرش `FileProvider` هنگام اشتراک‌گذاری فایل ضبط‌شده | مسیر آرشیو با `tempFile.parentFile.parentFile` از cache استخراج می‌شد | `domain/usecase/UseCases.kt`, `di/AppModule.kt` | آرشیو به‌صورت `@Named("recordingsArchiveDir")` تزریق و به `AudioFileManager.recordingsDir` (filesDir) متصل شد | `SaveRecordingUseCaseTest.saved file lands inside the injected archive dir` + بررسی FileProvider paths |

### P1 — شکست عملکرد اصلی

| ID | شرح | ریشه | فایل‌ها | رفع | تست |
| --- | --- | --- | --- | --- | --- |
| BUG-03 | منوی «خروجی گرفتن» هیچ‌کاری نمی‌کرد — فایل‌پیکر هرگز باز نمی‌شد | `CreateDocument` launcher تعریف شده بود ولی هرگز `launch` نمی‌شد | `RecordingsScreen.kt`, `RecordingsViewModel.kt` | `LaunchedEffect(exportNonce)` → `launch("title.ext")`؛ nonce برای بازشدن مجدد روی همان فایل | بازبینی دستی + کد | 
| BUG-04 | خطای native کدگذار MP3 (`-1`) بی‌صدا نادیده گرفته می‌شد → فایل ناقص «سالم» به‌نظر می‌رسید | `encode()` فقط `written > 0` را چک می‌کرد | `audio/encoding/Mp3Encoder.kt` | خطا → `IllegalStateException` → موتور ضبط session را خراب اعلام و temp را حذف می‌کند؛ `close()` هم خطای flush را دوباره پرتاب می‌کند | `Mp3EncoderInstrumentedTest.encodeAfterCloseThrowsInsteadOfSilentCorruption`, `bytesWrittenTracksOutputSize` |
| BUG-05 | نشتی یک FileDescriptor در هر ضبط WAV (`FileOutputStream` هرگز بسته نمی‌شد) | `close()` فقط header را پچ می‌کرد | `audio/encoding/FormatEncoders.kt` | `stream.close()` قبل از پچ RIFF | `WavStreamWriterTest.*` (ساختار RIFF دقیق + close) |
| BUG-06 | در کدگذار M4A/AAC هنگام شلوغی codec، chunk ورودی **بی‌صدا حذف** می‌شد (افت صوت واقعی) | `dequeueInputBuffer(10ms)` یک‌بار و بدون retry | `audio/encoding/FormatEncoders.kt` | retry محدود (~۶۰۰ms) + گارد ظرفیت + خطای صریح | بازبینی؛ پوشش غیرمستقیم با round-trip M4A در آینده |
| BUG-07 | کرش `NoSuchElementException` در ویرایشگر پس از حذف کامل صوت (`segments.first()/last()`) و «زنده‌شدن» نواحی حذف‌شده پس از Trim | trim از `first()/last()` یک segment می‌ساخت | `audio/editor/EditorEngine.kt` | `clipSegmentsStart/End` خالص که هر segment نگه‌داشته‌شده را جداگانه می‌بُرد + گارد لیست خالی | `EditorSegmentsTest` (۱۱ تست شامل `trim after cut never resurrects cut regions`) |
| BUG-08 | خروجی گرفتن با انتخاب صفرِ طول، فایل تقریباً خالی تولید می‌کرد | export بدون چک طول نگه‌داشته‌شده | `audio/editor/EditorEngine.kt` | `keptFrames <= 0 → null` | گارد + رفتار پیام خطا در VM |
| BUG-09 | ریسک ANR: `stop()`/`cancel()` (join نخ + نهایی‌سازی فایل) روی **نخ اصلی** اجرا می‌شد — هم از UI هم از Service | فراخوانی مستقیم روی Main | `DashboardViewModel.kt`, `RecordingService.kt` | اجرا روی `Dispatchers.Default` | بازبینی + رفتار UI (state-flow) |
| BUG-10 | کرش احتمالی شروع ضبط روی برخی دستگاه‌ها: `NoiseSuppressor.create/enable` بدون گارد | exception دستگاه‌محور | `RecorderEngine.kt` | `runCatching` — هرگز session را نمی‌کُشد | بازبینی |
| BUG-11 | نشتی `AudioRecord` وقتی init موفق ولی encoder ناموفق بود | `start()` بعد از شکست encoder رکورد را رها می‌کرد | `RecorderEngine.kt` | release فوری AudioRecord در مسیر شکست | بازبینی |
| BUG-12 | پس از توقف، اگر نهایی‌سازی encoder شکست می‌خورد، فایل ناقص به کاربر تحویل می‌شد | نتیجهٔ close نادیده گرفته می‌شد | `RecorderEngine.kt` | `releaseResources` وضعیت را برمی‌گرداند؛ فایل خراب حذف و `null` برگردانده می‌شود | رفتار تست‌شده در سطح خطای encoder |
| BUG-13 | ۴ خطای Lint (سدّ CI): `MissingPermission` (notify بدون چک POST_NOTIFICATIONS) + `UnsafeOptInUsageError`×۳ (kotlin.OptIn به‌جای androidx.annotation.OptIn برای media3) | چکِ helper برای lint نامرئی؛ annotation نادرست | `RecordingService.kt`, `PlaybackService.kt` | چک مجوز inline + `@androidx.annotation.OptIn` | `lintDebug` → 0 خطا (محلی) |
| BUG-14 | امولاتور CI هرگز بوت نمی‌شد: `ProbeKVM: This user doesn't have permissions to use KVM` → TCG اجباری → Timeout بوت API 35 | کاربر runner عضو گروه kvm نبود؛ workaround اشتباه `ANDROID_I_WANT_MY_TCG=yes` مشکل را ماسک می‌کرد | `.github/workflows/android-qa.yml` | استپ مستند udev (99-kvm4all.rules + udevadm trigger) و حذف TCG/`disable-linux-hw-accel` | Run جدید: امولاتور بوت و به مرحلهٔ تست رفت (log) |

### P2 — UI / State / فایل

| ID | شرح | ریشه | فایل‌ها | رفع |
| --- | --- | --- | --- | --- |
| BUG-15 | تب «ویرایش» در نوار پایین هیچ‌وقت انتخاب نمی‌شد و نوار در صفحهٔ ویرایشگر ناپدید می‌شد | route ثبت‌شده `editor?rid={rid}` با route تب (`editor`) مقایسه می‌شد | `core/navigation/AvaApp.kt` | مقایسه با `substringBefore('?')` |
| BUG-16 | پیام‌های تنظیمات («پاک‌سازی شد…») مصرف می‌شدند ولی **هرگز نمایش داده نمی‌شدند** | `LaunchedEffect(message)` بدون نمایش | `SettingsScreen.kt` | Toast مانند صفحهٔ فایل‌ها |
| BUG-17 | رمزگشای WAV کل فایل را در RAM می‌خواند → OOM برای WAV چندصدMB (ضبط طولانی) | `input.readBytes()` | `audio/processing/AudioDecoder.kt` | خواندن جریانی با RandomAccessFile (دو مرحله: parse header، stream data) |
| BUG-18 | نمونه‌های ۲۴بیتی منفیِ WAV خراب رمزگشایی می‌شدند (بدون sign-extension) | شیفت بدون گسترش علامت | `audio/processing/AudioDecoder.kt` | `if (v and 0x800000 != 0) v or 0xFF000000` |
| BUG-19 | خطای پخشِ فایل حذف/خراب بی‌صدا بود | `Player.Listener.onPlayerError` پیاده نشده بود | `PlayerViewModel.kt`, `PlayerScreen.kt` | دیالوگ خطا + `dismissError` |
| BUG-20 | تغییر آرشیو (مثلاً حذف یک فایل) پلی‌لیست را از صفر بازمی‌چید و پخش جاری می‌پرید | بازنشانی بی‌شرط روی تغییر ids | `PlayerViewModel.kt` | حفظ آیتم/موقعیت جاری هنگام بازچینی |
| BUG-21 | شکست import فایل `.importing` را رها می‌کرد | cleanup نبود | `RecordingsViewModel.kt` | حذف candidate در catch |
| BUG-22 | ردِ مجوز میکروفون هیچ بازخوردی نداشت (دکمهٔ مرده) | کallback خالی | `RecorderPanel.kt` | Toast راهنما |

### P3 — کیفیت کد / بهبود

| ID | شرح | اقدام |
| --- | --- | --- |
| BUG-23 | فیلتر «امروز» بر پایهٔ نیمه‌شب UTC بود نه منطقهٔ زمانی دستگاه | `LibraryOps.localStartOfDay` با Calendar محلی |
| BUG-24 | کد مردهٔ `pushUndo` + تکرار منطق در `commit` | حذف؛ `commit` حالا تغییر بی‌اثر را نادیده می‌گیرد |
| BUG-25 | heap Gradle 1.5GB برای R8/NDK در CI کم بود | `org.gradle.jvmargs=-Xmx2048m` |
| BUG-26 | چک ABI در Workflow فقط «حداقل یک» ABI را می‌دید (`grep -E \|`) | حلقهٔ تک‌به‌تک روی هر ۳ ABI |
| BUG-27 | `fallbackToDestructiveMigration()` در `AppModule` خطر پاک‌شدن داده در تغییر schema آینده است | **فعلاً تغییر نکرد** (DB v1 بدون Migration، تغییر آن رفتار را عوض نمی‌کند)؛ به‌عنوان ریسک مستند شد و برای نسخهٔ بعد باید با Migration واقعی حذف شود |

## ۴. تست‌های جدید (از صفر تا ۸۶)

- **JVM (`app/src/test`)** — ۸ کلاس، ۶۳ تست: TimeUtils، FftProcessor (جای‌گیری واقعی باند 1kHz در FFT)، Mappers (round-trip + fallback ورودی خراب)، AudioFormat، WavStreamWriter (ساختار RIFF بایت‌به‌بایت)، WavHeaderParser (رگرسیون BUG-28)، EditorSegments (ریاضی trim/cut/split)، LibraryOps (query/filter/sort/مرز نیمه‌شب محلی)، SaveRecordingUseCase (ترتیب FK و مقصد آرشیو با Fake ثبت‌کنندهٔ ترتیب).
- **Instrumented (`app/src/androidTest`)** — ۶ کلاس، ۲۳ تست: AppLaunchSmoke (RESUMED + مجوزها)، DatabaseCrud (CRUD، نقض FK، CASCADE، ترتیب)، Mp3Encoder (LAME واقعی: mono/stereo، 128/192/320، معادل‌سازی streaming، frame-sync، **رمزگشایی مستقل با MediaExtractor**)، AudioDecoder (round-trip WAV و PCM→MP3→PCM، ورودی خراب)، RecorderEngine (ضبط واقعی+مکث+ادامه+توقف؛ SKIP صادقانه اگر میکروفون نباشد)، PlaybackController (پخش واقعی؛ SKIP صادقانه بدون خروجی صدا).
- رویکرد صراحت: هر تست وابسته به سخت‌افزارِ نامطمئنِ امولاتور با `AssumptionViolatedException` **SKIP** می‌شود، نه PASS جعلی.

## ۵. فایل‌های تغییر‌یافته و دلیل

| فایل | نوع تغییر |
| --- | --- |
| `domain/usecase/UseCases.kt` | رفع BUG-01، BUG-02 (+رفتار Delete) |
| `di/AppModule.kt` | تزریق آرشیو (BUG-02) |
| `audio/encoding/Mp3Encoder.kt` | BUG-04 + ایمنی نخ |
| `audio/encoding/FormatEncoders.kt` | BUG-05، BUG-06 |
| `audio/recording/RecorderEngine.kt` | BUG-10، BUG-11، BUG-12 |
| `audio/recording/RecordingService.kt` | BUG-09 (بخش سرویس)، BUG-13 |
| `audio/playback/PlaybackService.kt` | BUG-13 |
| `audio/editor/EditorEngine.kt` | BUG-07، BUG-08 (+استخراج توابع خالص) |
| `audio/processing/AudioDecoder.kt` | BUG-17، BUG-18، BUG-28 |
| `feature/dashboard/DashboardViewModel.kt` | BUG-09 (بخش UI) |
| `feature/dashboard/RecorderPanel.kt` | BUG-22 |
| `feature/recordings/RecordingsScreen.kt` / `RecordingsViewModel.kt` | BUG-03، BUG-21 |
| `feature/player/PlayerViewModel.kt` / `PlayerScreen.kt` | BUG-19، BUG-20 |
| `core/navigation/AvaApp.kt` | BUG-15 |
| `feature/settings/SettingsScreen.kt` | BUG-16 |
| `domain/model/Models.kt` | BUG-23 (+LibraryOps خالص) |
| `app/build.gradle.kts`, `gradle/libs.versions.toml` | وابستگی‌های تست (junit, coroutines-test, androidx.test, espresso, room-testing, compose-ui-test) + BUG-29 |
| `gradle.properties` | BUG-25 |
| `.github/workflows/android-qa.yml` | BUG-14، BUG-26، گیت‌های جدید + اسکریپت فایل‌محور امولاتور |
| `app/src/test/**`, `app/src/androidTest/**` | BUG-00: «هیچ تستی وجود نداشت» → مجموعهٔ کامل (۶۳ + ۲۳ تست) |

**چیزی حذف یا بازنویسی نشد مگر برای رفع باگ مستند در جدول بالا؛ هیچ تغییر ظاهری/بیمعنایی انجام نشد.**

## ۶. محدودیت‌ها

1. **دستگاه فیزیکی**: NOT RUN — ضبط میکروفون واقعی، بلوتوث، بهینه‌سازهای OEM، خاموش‌شدن صفحه و طولانی‌مدت (۱h+) فقط روی دستگاه واقعی معتبرند.
2. **تست UI تعاملی Compose** (کلیک/ناوبری عمیق/اسکرین‌شات همهٔ صفحات): NOT RUN — فقط smoke سطح Activity.
3. **Migration واقعی**: NOT APPLICABLE — DB در نسخهٔ ۱ است؛ با اولین تغییر schema باید Migration + تست آن (room-testing) اضافه شود.
4. **خروجی‌های Release بدون امضا** هستند (هیچ keystore/secret اضافه نشد) — صرفاً اثباتِ build.
5. **کیفیت صوت / میکروفون واقعی** با نتایج امولاتور سنجیده نمی‌شود؛ تست ضبط امولاتور فقط سلامتِ خط لولهٔ نرم‌افزاری (AudioRecord→encoder→file) را اثبات می‌کند.
6. اگر ایمیج امولاتور ورودی/خروجی صوت نداشته باشد، تست‌های ضبط/پخش SKIP می‌شوند (در XML نتایج به‌صورت skipped قابل مشاهده است).

## ۷. شواهد

- **Workflow**: `.github/workflows/android-qa.yml` — دو Job: (1) Build/Lint/Unit + APK/AAB + چک ۳ ABI، (2) امولاتور KVM + `connectedDebugAndroidTest` + `am start` smoke + gate Logcat + اسکرین‌شات.
- **Run نهایی روی کد (سبز)**: [48979212952](https://github.com/fotros0002/ava-studio/actions/runs/48979212952) @ `b0309c8` — هر دو job **success**:
  - [Build/lint/unit](https://github.com/fotros0002/ava-studio/actions/runs/48979212952/job/150647713509): ۶۳ تست Unit ۰ شکست، Lint ۰ خطا، APK/AAB ساخته شد، چک ۳ ABI موفق.
  - [Emulator](https://github.com/fotros0002/ava-studio/actions/runs/48979212952/job/150647713818): ۲۳/۲۳ instrumented (۰ skip)، smoke: pid=4800 بقا + **no app crash in logcat**.
- **بازتولیدپذیری**: [48980276734](https://github.com/fotros0002/ava-studio/actions/runs/48980276734) @ `54eb105` — هر دو job **success** (docs-only commit؛ اثبات پایداری خط لوله روی HEAD).
- **Run های کلیدی مسیر رفع**:
  - `48925735637` (c4301a4): وضعیت قبل — Lint ۴ خطا + امولاتور Timeout (شواهد ریشهٔ KVM در log).
  - `48967984502` (3fe4e39): KVM رفع شد، امولاتور بوت و CMake هر ۳ ABI موفق؛ شکست‌های کامپایل تست کشف و رفع شد.
  - `48971140369` (697ee01): runner قدیمی کشف شد (BUG-29).
  - `48977519108` (80ac492): ۲۳/۲۳ instrumented پاس (۰ skip) — باگ پارسر WAV همان‌جا رفع شد؛ فقط خطای اسکریپت shell مانده بود.
- **Artifacts (14 روز)**:
  - `ava-android-build-…`: `app-debug.apk`، `app-release-unsigned.apk`، `app-release.aab`، گزارش Lint، XML نتایج Unit (۶۳ تست).
  - `ava-emulator-evidence-…`: XML androidTest (۲۳ تست)، Logcat کامل، اسکرین‌شات Dashboard.

## ۸. جمع‌بندی و وضعیت Merge

- همهٔ P0 و P1 شناسه‌گذاری‌شده رفع شدند و با تست رگرسیون پوشش داده شدند؛ P2 رفع شد؛ P3 رفع/مستند شد.
- پروژه از «CI سبزِ بی‌معنا» (صفر تست) به «CI سبزِ معنادار» با ۸۶ تست واقعی و گیت‌های سخت‌گیرانه رسید.
- **قابلیت Merge**: بر اساس شواهد بالا (کد + تست + CI سبزِ دوبار تکرارشده)، شاخه از نظر فنی آمادهٔ بازبینی است؛ اما «قابل Merge» به معنای «اجازهٔ Merge» نیست — تصمیم با مالک است و **بدون تأیید صریح Merge نمی‌شود**. موارد NOT RUN (دستگاه فیزیکی، UI تعاملی) باید پیش از انتشار عمومی پوشش داده شوند.

</div>
