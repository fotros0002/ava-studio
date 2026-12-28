# Third-party components

| Component | Version | License | Location | Notes |
| --- | --- | --- | --- | --- |
| LAME (libmp3lame) | 3.100 | LGPL-2.0 | `app/src/main/cpp/lame/` | Vendored C sources compiled with the Android NDK into `libava_mp3.so`. Only the encoder is built (`mpglib` decoder excluded). LGPL compliance: sources are provided in this public repository; relinking is possible by rebuilding the shared library. |
| Vazirmatn font | latest | SIL OFL 1.1 | `app/src/main/res/font/` | Persian UI typeface (Regular/Medium/SemiBold/Bold). |
| AndroidX (Compose, Material 3, Room, Media3, DataStore, WorkManager, Hilt) | per `gradle/libs.versions.toml` | Apache-2.0 | Gradle dependencies | Official Google libraries. |
| Kotlin / KSP / Coroutines | 2.0.21 | Apache-2.0 | Gradle dependencies | JetBrains. |
| FFT | — | project code | `audio/processing/FftProcessor.kt` | In-house iterative radix-2 implementation (no external dependency). |
| TinyASR | `39021c5372df3d311c9968583c60331e03ab097b` | GPL-3.0-or-later | `third_party/tinyasr/` Git submodule | Offline ASR engine; C API compiled for Android ABIs through cargo-ndk. |
| TinyASR Persian model (`fa.tzf.gz`) | `39021c5372df3d311c9968583c60331e03ab097b` | GPL-3.0-or-later | downloaded on demand; not committed to Git | 35,815,700-byte compressed artifact; Git blob SHA-1 is pinned in `TinyAsrModelManager`. |
| Silero VAD | same TinyASR upstream revision | MIT | downloaded with ASR runtime assets | Compressed artifact size and Git blob SHA-1 are pinned in `TinyAsrModelManager`. |
| Shenava Rizeh v1.5 (experimental) | v1.5 | GPL-3.0 (per model card) | optional external model pack; not committed to Git | Persian fine-tune candidate; must be validated against the pinned TinyASR runtime before enabling. |
| espeak-ng (test fixtures only) | 1.5x (system build) | GPL-3.0-or-later | `app/src/androidTest/assets/fa_espeak_clip*.wav` | Synthesized Persian speech used solely as instrumented-test fixtures. eSpeak-ng output audio is generated speech, not a copy of the program; the fixtures carry no eSpeak source code. Not shipped in production APKs. |
| org.json (JVM) | 20240303 | JSON License (MIT-style, no-nonsense) | Gradle `testImplementation` | Test-only: real JSON parser for JVM unit tests (the android.jar stub throws). Not bundled in APKs. |
| kotlinx-coroutines-test | 1.8.1 | Apache-2.0 | Gradle `testImplementation` | Test-only coroutine testing utilities. Not bundled in APKs. |
| DOCX export builder | — | project code | `core/export/TextExportBuilder.kt` | In-house minimal OOXML writer (`java.util.zip`); deliberately NO third-party document library to keep the GPL dependency footprint unchanged. Output validated against LibreOffice. |
| Playwright (CI only) | 1.57.0 | Apache-2.0 | `scripts/picofile_download.py` | CI-time browser automation for the Picofile Voice.zip download and upload flows. Test/release infrastructure only; not part of the app. |

## License and distribution notes

TinyASR, including its official model files, is GPL-3.0-or-later. If the engine or its model weights are distributed as part of AVA, the release must comply with the applicable GPL terms, including providing the Corresponding Source for the distributed combined work and preserving third-party notices. The previous Apache-2.0 license file and existing file-level notices must not be silently deleted; maintainers must complete a documented licensing review and publish a coherent top-level license/NOTICE strategy before distributing builds containing TinyASR.

LGPL notice: libmp3lame is linked as a separate shared library (`libava_mp3.so`) and its sources are publicly available in this repository and at the upstream project (https://github.com/lameproject/lame). Any modification must remain LGPL-licensed and sources must be published.
