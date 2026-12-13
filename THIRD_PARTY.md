# Third-party components

| Component | Version | License | Location | Notes |
| --- | --- | --- | --- | --- |
| LAME (libmp3lame) | 3.100 | LGPL-2.0 | `app/src/main/cpp/lame/` | Vendored C sources compiled with the Android NDK into `libava_mp3.so`. Only the encoder is built (`mpglib` decoder excluded). LGPL compliance: sources are provided in this public repository; relinking is possible by rebuilding the shared library. |
| libogg | 1.3.5 | BSD-3-Clause (Xiph) | `app/src/main/cpp/ogg/` | Vendored C sources (bitwise/framing) compiled with the Android NDK into `libava_ogg.so`. Provides the OGG container stream layer. `config_types.h` hand-instantiated for Android NDK (stdint-based). Upstream: https://github.com/xiph/ogg — official release tarball SHA-256 `0eb4b4b9420a0f51db142ba3f9c64b333f826532dc0f48c6410ae51f4799b664`. |
| libvorbis | 1.3.7 | BSD-3-Clause (Xiph) | `app/src/main/cpp/vorbis/` | Vendored C sources (encoder core + `vorbisenc`) compiled with the Android NDK into `libava_ogg.so`. Real Vorbis encoding — the app never writes `.ogg` without actual Vorbis compression. `vorbisfile.c` ships in the tree but is excluded from the APK build (playback decoding is handled by Media3/ExoPlayer; the host smoke test `scripts/ogg_host_smoke.c` links it for decode verification). Upstream: https://github.com/xiph/vorbis — official release tarball SHA-256 `0e982409a9c3fc82ee06e08205b1355e5c6aa4c36bca58146ef399621b0ce5ab`. |
| Vazirmatn font | latest | SIL OFL 1.1 | `app/src/main/res/font/` | Persian UI typeface (Regular/Medium/SemiBold/Bold). |
| AndroidX (Compose, Material 3, Room, Media3, DataStore, WorkManager, Hilt) | per `gradle/libs.versions.toml` | Apache-2.0 | Gradle dependencies | Official Google libraries. |
| Kotlin / KSP / Coroutines | 2.0.21 | Apache-2.0 | Gradle dependencies | JetBrains. |
| FFT | — | project code | `audio/processing/FftProcessor.kt` | In-house iterative radix-2 implementation (no external dependency). |

LGPL notice: libmp3lame is linked as a separate shared library (`libava_mp3.so`) and its
sources are publicly available in this repository and at the upstream project
(https://github.com/lameproject/lame). Any modification must remain LGPL-licensed and
sources must be published.

BSD notice: libogg and libvorbis are linked inside the separate shared library
`libava_ogg.so`; their full sources and BSD license texts are preserved under
`app/src/main/cpp/ogg/COPYING` and `app/src/main/cpp/vorbis/COPYING`. BSD-3-Clause
permits redistribution in binary form with attribution preserved in this file.
