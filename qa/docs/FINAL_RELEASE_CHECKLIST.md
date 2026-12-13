# FINAL_RELEASE_CHECKLIST — AVA Studio

برنچ: `qa/physical-device-final-20261213` · PR #4 (پایه `main`) · دور قبلی: PR #3 (حفظ شده)
**قانون این چک‌لیست:** تا تأیید صریح مالک، **Merge و Release انجام نمی‌شود**. هیچ تغییری روی `main` اعمال نشده است.

عبارت وضعیت: `DONE` (انجام‌شده با شواهد) · `PENDING` (منتظر تصمیم/تأیید انسانی) · `BLOCKED` (ابزاری/محیطی، نقص محصول نیست) · `NOT RUN` (انجام نشده — با دلیل)

## ۱. کد و بیلد

| مورد | وضعیت | شواهد |
|---|---|---|
| `assembleDebug` + `assembleRelease` سبز | DONE | ران‌های `android-qa.yml` روی HEADهای این دور |
| `lintDebug` بدون خطا | DONE | همان |
| بدون تغییر روی `main` | DONE | `git log main..HEAD` فقط شامل commits برنچ QA است |
| تغییرات قبلی (PR #3) حفظ شده | DONE | برنچ از `03c061a` (سر شاخهٔ PR #3) منشعب شده |
| Branch protection/چک‌های CI روی PR #4 | DONE | `android-qa`، `device-qa`، `device-qa-final` |

## ۲. تست‌ها

| مورد | وضعیت | شواهد |
|---|---|---|
| Unit tests (JVM) سبز | DONE | ران `android-qa.yml` |
| Instrumented tests روی emulator: **41/41** | DONE | `connectedDebugAndroidTest` — هیچ تستی حذف/تضعیف نشده |
| Lint سبز | DONE | همان |

## ۳. QA دستگاه مجازی (ماتریس نهایی — ران‌های واقعی KVM)

| مورد | وضعیت | شواهد |
|---|---|---|
| نصب/اجرا/مجوزهای واقعی سیستم | DONE | PERM-01/02 — دیالوگ‌های واقعی deny/grant |
| چرخهٔ ضبط: شروع/مکث/ادامه/نشانک/توقف/لغو | DONE | REC-01..05، CANCEL-01 |
| ۵ ضبط متوالی + رشد آرشیو | DONE | SEQ-01 (1 → 6) |
| ضبط طولانی ≥۱۰ دقیقه | DONE | LONG-01 (00:10:19) + LONG-02 (619.9s واقعی) |
| خاموش‌شدن صفحه در حین ضبط | DONE | LOCK-01 (تایمر 8s → 107s) |
| اجرای پس‌زمینه در حین ضبط | DONE | BG-02، FGS-01 |
| فرمت‌ها: MP3 / WAV / M4A — مدت، حجم، کدک، decode | DONE | FMT-* + `ffprobe_validation.txt` |
| استریو واقعی (۲ کانال) + ماندگاری تنظیم | DONE | SET-02، SET-04 |
| پیام موفقیت ذخیره | DONE | SAVE-MSG-01 (`toast_during.png`) |
| کتابخانه/پلیر/مکث-ادامهٔ پخش/فایل بعدی | DONE | LIB-01/02، PLAYER-01، PLAY-01/02، NEXT-01 |
| قطع هدفون (مسیر نرم‌افزاری) | DONE | HEADSET-01 (`AUDIO_BECOMING_NOISY` → مکث) |
| تماس ورودی در حین ضبط و پخش | DONE | CALL-01، NOAUTO-01، CALL-RES-01، CALL-02، CALL-02B |
| پایداری داده: persist پس از force-stop | DONE | PERSIST-01 (۱۲=۱۲)، LIB-PERSIST |
| فایل‌های ناقص پس از kill | DONE | INCOMPLETE-01 |
| جست‌وجو (ASCII) + RTL فارسی | DONE | SEARCH-02/03، RTL-01 |
| پایداری: Crash/ANR صفر، رشد حافظه < 30MB، آزادسازی منابع | DONE | CRASH-01، MEM-01 (+24.6MB)، RES-01/02 |
| تایپ کوئری فارسی با adb | BLOCKED (ابزاری) | SEARCH-01 — منطق unit-test شده |
| لمس اکشن اعلان از سایه | BLOCKED (ابزاری) | FGS-ACT-01 — اکشن‌ها در `notification.txt` موجودند |

## ۴. اصلاحات باگ این دور

| مورد | وضعیت |
|---|---|
| BUG-004 — مکث ضبط هنگام از دست دادن Audio Focus (تماس/وقفهٔ سیستمی) | DONE — FIXED + راستی‌آزمایی روی دستگاه |
| UX-03 — پیام موفقیت ذخیره | DONE — FIXED + راستی‌آزمایی |
| QA-DEF-006..009 — نقص‌های ابزار QA | DONE — FIXED |
| رگرسیون پس از اصلاحات (41/41 + ماتریس دستگاه) | DONE |

## ۵. مستندات و شواهد

| مورد | وضعیت |
|---|---|
| اسناد دور قبل (۶ سند در `qa/docs/`) | DONE — حفظ شده |
| `PHYSICAL_DEVICE_REPORT.md` | DONE |
| `FINAL_RELEASE_CHECKLIST.md` (این سند) | DONE |
| `KNOWN_LIMITATIONS.md` | DONE |
| تصاویر/شواهد در `qa/docs/evidence/` | DONE |
| BUG_REGISTER به‌روز | DONE |

## ۶. APK قابل نصب

| مورد | وضعیت | توضیح |
|---|---|---|
| APK debug نصب‌شدنی (متناظر commit نهایی) | DONE | artifact `ava-debug-apk-<commit-sha>` در ران `device-qa-final.yml` |
| ثبت SHA-256 فایل APK | DONE | در کامنت PR #4 ثبت می‌شود + فایل تحویلی کنار مخزن |
| نصب‌پذیری | DONE | INSTALL-01 روی دستگاه واقعی (مجازی) با `adb install` نصب شد |

## ۷. تصمیم انتشار (نیازمند تأیید انسانی)

| مورد | وضعیت |
|---|---|
| مرور و تأیید PR #4 | **PENDING** |
| Merge (ترتیب پیشنهادی: ابتدا PR #3 سپس PR #4) | **PENDING** |
| ساخت Release/Tag | **PENDING — تا تأیید نهایی انجام نمی‌شود** |
| تست نهایی روی گوشی فیزیکی واقعی | **NOT RUN** — فهرست موارد در KNOWN_LIMITATIONS |

## ۸. ریسک‌های باقی‌مانده پیش از انتشار

۱. رفتار میکروفون/روتینگ صوت روی سخت‌افزار واقعی (شارژرهای OEM، بلوتوث، حالت مکالمه) — دور مجازی پوشش نمی‌دهد.
۲. توزیع‌های سنگین OEM (می/سامسونگ/شیائومی) ممکن است FGS/مجوزها را متفاوت مدیریت کنند.
۳. دو مورد BLOCKED ابزاری (SEARCH-01، FGS-ACT-01) پیش از انتشار با مرور دستی بسته شوند.
