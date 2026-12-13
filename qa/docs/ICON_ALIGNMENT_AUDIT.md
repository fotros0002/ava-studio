# ICON_ALIGNMENT_AUDIT — AVA Studio

Scope: alignment between the user-visible UI and the accessibility layer (contentDescription / Text) that TalkBack, uiautomator and the QA driver rely on. Evidence: accessibility-tree snapshots (`tree_*.txt`), screenshots (PNG bundle in the `ava-deviceqa-evidence` artifacts) and the source of each screen.

## Method

1. Static sweep: `contentDescription = "…"` inventory across `app/src/main` (22 unique labels).
2. Runtime check: `qa/ui_tap.py dumptree` snapshots of the record tab, recording state and player screen taken by the QA driver inside the emulator.
3. Interaction test: every control the driver taps is located by `content-desc` (icon-only controls) or `text` (text-labelled controls) and the tap is verified by a state change.

## Inventory and verdict

| Screen | Control | Accessibility exposure | Verdict |
|---|---|---|---|
| Record tab | RecordingOrb (primary start/stop) | contentDescription + `Role.Button` added in 60744c4 («شروع ضبط» / «توقف ضبط و ذخیره» / «پایان ضبط و ذخیره») | FIXED (was invisible — BUG-002) |
| Record tab | «ثبت نشانک»، «مکث» / «ادامه ضبط» secondary circle buttons | `CircleIconButton(contentDescription=…)` | OK |
| Record tab | «لغو ضبط» | TextButton with visible Text (icon desc = null — correct, the label IS the text) | OK (driver taps by text) |
| Save dialog | «ذخیره در آرشیو» / «ضبط مجدد» / «حذف» | Text on Button/OutlinedButton/TextButton | OK |
| Save dialog | PlayArrow/Save icons | `contentDescription = null` (decorative, text label present) | OK |
| Bottom nav | خانه / ضبط / فایل‌ها / ویرایش / بیشتر | Text labels (RTL order verified on screenshots) | OK |
| Player | بازگشت / پخش / مکث / فایل قبلی / فایل بعدی / تکرار / صدا / نشانک در این نقطه / حذف نشانک / ۵ ثانیه عقب / ۵ ثانیه جلو | CircleIconButton / IconButton descs | OK |
| Library | جست‌وجو / حالت نمایش / واردکردن فایل / مرتب‌سازی / حذف گروهی / حذف / لغو انتخاب / علاقه‌مندی / خروجی گروهی | IconButton descs | OK |
| Library items | title + `duration • size` + `date • format • source • bookmarks` | visible Text | OK |
| Settings | AvaSwitchRow «ضبط استریو» / «کاهش نویز» | **only the Switch is clickable; the label is not** | DOCUMENTED (row-level click is a small a11y/usability improvement candidate) |
| More screen | تنظیمات / راهنما / … | MoreItem title Text | OK |
| FGS notification | pause / stop / resume actions | localized action strings + `ic_stat_mic` | OK (RecordingService foreground verified via dumpsys) |

## Findings

1. **BUG-002 (fixed):** the orb had no accessibility exposure at all — this was the single most important icon/alignment defect: screen-reader users could not start or stop a recording, and no automation could target the primary control.
2. **Text-vs-desc conventions are consistent** after the audit: icon-only controls expose a Persian `contentDescription`; text-bearing buttons expose Text. The driver now follows the same convention (`--desc` for icons, `--text` for labelled buttons).
3. **RTL correctness:** verified on screenshots (nav order خانه→بیشتر from right, item rows right-to-left, timer LTR via `LocalLayoutDirection`). The switch position in `AvaSwitchRow` (left edge under RTL) tripped coordinate-based automation (SET-02) — a human check and/or a row-level clickable would fix it.
4. **UX-01:** pause/resume/bookmark controls sit below the live-spectrum panel (below the fold). The orb handles start/stop so no functionality is unreachable, but a compact controls row above the fold is a reasonable polish item.
