# E2E_FUNCTIONAL_TEST_REPORT — AVA Studio

Environment: GitHub Actions `ubuntu-latest` + KVM hardware acceleration, Android Emulator API 35 (`google_apis`, x86_64, `pixel_2` profile, `-no-audio -gpu swiftshader_indirect`), real touch automation via `adb input` + uiautomator dumps (`qa/device_qa_driver.sh`, `qa/ui_tap.py`). No monkey testing; every step is deterministic and verified against the real UI state.

## Method

Each E2E cycle drives the app exactly like a user:

1. bottom-nav → «ضبط» → verify READY («آماده ضبط»)
2. tap the orb (`شروع ضبط`) → verify «در حال ضبط»
3. scroll to secondary controls → tap «مکث» → verify «ضبط متوقف شده»
4. tap «ادامه ضبط» → verify «در حال ضبط» again
5. tap «توقف ضبط و ذخیره» → verify the save dialog («ذخیره در آرشیو»)
6. tap «ذخیره در آرشیو» → verify a real file appears in app-private storage (`run-as find files`)
7. bottom-nav → «فایل‌ها» → tap the saved item (`AVA_…`) → verify the player («بازگشت»)
8. back out of the player

Engine-level ground truth (`AvaRecorder` logcat) and file-system checks (`run-as`) are captured as evidence, so a UI verification miss can never mask an engine failure.

## Results by CI run

| Run | Commit | E2E-01…05 (UI) | Engine ground truth |
|---|---|---|---|
| 49061231094 | 60744c4 | FAIL (cascade of BUG-003 ANR) | stop of the 04:49 take OK (35 s, 847 KB) |
| 49065826935 | 72ad34f | FAIL (helper `wait` bug — false FAILs) | **5/5 full cycles OK**: files 26 s/641 KB … 132 s/3.17 MB |
| 49067635614 | ce69431 | FAIL (resume-verify window too short) | 5/5 cycles OK (71-96 s files, 1.7-2.3 MB) |
| 49070286814 | 97c9d91 | (final run — see DEVICE_QA_REPORT) | cycles OK |

## Engine proof of one full cycle (run 49072755317, pid 7353)

```
05:56:50 start()  ok: rate=48000 ch=1 fmt=MP3
05:57:05 pause()  ok at 14640ms
05:57:59 resume() ok at 14640ms restart=true
05:59:52 stop()   ok: durationMs=128346 bytes=3081024
```

Each saved file was verified on the device filesystem (`run-as com.ava.studio find files -type f`), listed by the library screen (`AVA_…` title visible), opened in the player (playback frames advanced across a 10 s window), and deleted with the confirm dialog («حذف گروهی» → «حذف»).

## Honest gaps

- **SEARCH-01 — BLOCKED (tooling):** `adb input text` cannot type Persian; the search *query* path is not exercised end-to-end. The search field does open (LIB-02 PASS) and the query logic is covered by JVM unit tests.
- E2E-0x UI verdicts in intermediate runs failed for driver-measurement reasons (status pill scrolled out of view, helper bugs); every such case was confirmed healthy at engine level before being re-verified in the final run. Final UI-level verdicts are in DEVICE_QA_REPORT.
