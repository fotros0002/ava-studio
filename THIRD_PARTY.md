# Third-party components

| Component | Version | License | Location | Notes |
| --- | --- | --- | --- | --- |
| LAME (libmp3lame) | 3.100 | LGPL-2.0 | `app/src/main/cpp/lame/` | Vendored C sources compiled with the Android NDK into `libava_mp3.so`. Only the encoder is built (`mpglib` decoder excluded). LGPL compliance: sources are provided in this public repository; relinking is possible by rebuilding the shared library. |
| Vazirmatn font | latest | SIL OFL 1.1 | `app/src/main/res/font/` | Persian UI typeface (Regular/Medium/SemiBold/Bold). |
| AndroidX (Compose, Material 3, Room, Media3, DataStore, WorkManager, Hilt) | per `gradle/libs.versions.toml` | Apache-2.0 | Gradle dependencies | Official Google libraries. |
| Kotlin / KSP / Coroutines | 2.0.21 | Apache-2.0 | Gradle dependencies | JetBrains. |
| FFT | — | project code | `audio/processing/FftProcessor.kt` | In-house iterative radix-2 implementation (no external dependency). |
| TinyASR | pinned upstream revision required | GPL-3.0-or-later | planned `native/tinyasr/` integration | Offline multilingual ASR engine and model packs. Do not ship until source revision, dependency notices, model hashes, corresponding source and GPL distribution plan are recorded. |
| TinyASR Persian model | pinned model revision/hash required | GPL-3.0-or-later | downloaded on demand; not committed to Git | Persian model pack (~34.2 MiB in upstream benchmark table). |
| Silero VAD | version/hash required | MIT | downloaded with ASR runtime assets | Required runtime asset; preserve upstream notice. |
| Shenava Rizeh v1.5 (experimental) | v1.5 | GPL-3.0 (per model card) | optional external model pack; not committed to Git | Persian fine-tune candidate; must be validated against the pinned TinyASR runtime before enabling. |

## License and distribution notes

TinyASR, including its official model files, is GPL-3.0-or-later. If the engine or its model weights are distributed as part of AVA, the release must comply with the applicable GPL terms, including providing the Corresponding Source for the distributed combined work and preserving third-party notices. The previous Apache-2.0 license file and existing file-level notices must not be silently deleted; maintainers must complete a documented licensing review and publish a coherent top-level license/NOTICE strategy before distributing builds containing TinyASR.

LGPL notice: libmp3lame is linked as a separate shared library (`libava_mp3.so`) and its sources are publicly available in this repository and at the upstream project (https://github.com/lameproject/lame). Any modification must remain LGPL-licensed and sources must be published.
