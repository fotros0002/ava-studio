# Third-party components

| Component | Version | License | Location | Notes |
| --- | --- | --- | --- | --- |
| LAME (libmp3lame) | 3.100 | LGPL-2.0 | `app/src/main/cpp/lame/` | Vendored C sources compiled with the Android NDK into `libava_mp3.so`. Only the encoder is built (`mpglib` decoder excluded). LGPL compliance: sources are provided in this public repository; relinking is possible by rebuilding the shared library. |
| Vazirmatn font | latest | SIL OFL 1.1 | `app/src/main/res/font/` | Persian UI typeface (Regular/Medium/SemiBold/Bold). |
| AndroidX (Compose, Material 3, Room, Media3, DataStore, WorkManager, Hilt) | per `gradle/libs.versions.toml` | Apache-2.0 | Gradle dependencies | Official Google libraries. |
| Kotlin / KSP / Coroutines | 2.0.21 | Apache-2.0 | Gradle dependencies | JetBrains. |
| FFT | — | project code | `audio/processing/FftProcessor.kt` | In-house iterative radix-2 implementation (no external dependency). |

LGPL notice: libmp3lame is linked as a separate shared library (`libava_mp3.so`) and its
sources are publicly available in this repository and at the upstream project
(https://github.com/lameproject/lame). Any modification must remain LGPL-licensed and
sources must be published.
