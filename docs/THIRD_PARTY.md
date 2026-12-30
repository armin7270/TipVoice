# Third-party components and licenses

TipVoice is GPL-3.0-or-later. Every component below is compatible with it. MIT, BSD and Apache-2.0 code can be
combined into a GPL-3 work (Apache-2.0 is compatible with GPL-3, not GPL-2). Nothing here is GPLv2-only.
Audit date: 2026-12-05 (release runtime classpath plus test tooling, bundled resources and vendored code).

## App runtime (in the APK)

| Component | Version | License |
|---|---|---|
| AndroidX (core, lifecycle, activity, savedstate, datastore, security-crypto, collection, annotation, emoji2, startup, profileinstaller, tracing, arch-core, concurrent, autofill, customview, interpolator, graphics, versionedparcelable) | via Compose BOM 2024.12.01 and the versions in `gradle/libs.versions.toml` | Apache-2.0 |
| Jetpack Compose (ui, foundation, animation, runtime, material, material3, material-icons-extended) | BOM 2024.12.01 | Apache-2.0 |
| Kotlin standard library | 2.0.21 | Apache-2.0 |
| kotlinx.coroutines | 1.9.0 | Apache-2.0 |
| kotlinx.serialization | 1.7.3 | Apache-2.0 |
| OkHttp | 4.12.0 | Apache-2.0 |
| Okio | 3.6.0 | Apache-2.0 |
| Tink (Android), pulled in by security-crypto | 1.8.0 | Apache-2.0 |
| Gson, pulled in by Tink | 2.8.9 | Apache-2.0 |
| Guava listenablefuture | 1.0 | Apache-2.0 |
| JetBrains annotations | 23.0.0 | Apache-2.0 |

## On-device speech engine

| Component | Where | License |
|---|---|---|
| [tinyasr](https://github.com/dkaraush/tinyasr) by Dmitry Karaush, commit `c2e03f2` (library v10) | Source vendored in `native/tinyasr`, built into `libtipvoice_asr.so` | Apache-2.0 |
| tinyasr model packs (12 `.tzf` files) | Downloaded at run time only when the user picks a pack, from the tinyasr repository; tr-az, en-fa and the VAD are also mirrored byte-identical (same SHA-256) on the maintainer's Google Drive for networks where raw.githubusercontent.com is slow | Apache-2.0 (tinyasr) |
| tinylid language-identification model (`tinylid.bin`) | Downloaded only when the user turns on automatic fa/az detection, from the tinyasr repository, SHA-256 pinned | Apache-2.0 (tinyasr) |
| Silero VAD (`silero_vad.onnx`, as shipped in the tinyasr repository) | Downloaded with the first pack | MIT |
| Training data of the models: YODAS v3 (ESPnet) | Not distributed; attribution only | CC BY 3.0 |
| JNI bridge `native/jni/tipvoice_asr.c` | TipVoice | GPL-3.0-or-later |

TipVoice never uses Telegram's own (server-side, MTProto) model packs.

## File transcription and export (v0.6)

Decoding uses Android's own MediaExtractor and MediaCodec. The TXT, Markdown and DOCX exporters (`files/TranscriptExport.kt`) are TipVoice code with no third-party library: the DOCX file is a zip, written with `java.util.zip`, of a few WordprocessingML parts. Apache POI is not used.

The export tests read the DOCX back with a trimmed port of the DOCX reader from [Scrollback](https://github.com/PouryaFA81/Scrollback) (`app/src/main/java/app/scrollback/office/Office.kt`, GPL-3.0-or-later, by the same author). It is in `app/src/test/.../files/ScrollbackDocxReader.kt`, is used only by the tests and is not shipped in the APK. Scrollback's office code depends only on Android's XmlPullParser and `java.util.zip`.

## Build and test only (not shipped)

| Component | License |
|---|---|
| Android Gradle Plugin 8.7.3, Kotlin Gradle plugins 2.0.21 | Apache-2.0 |
| JUnit 4.13.2 | EPL-1.0 (test only, not distributed in the APK) |
| Robolectric 4.14.1 | MIT |
| Roborazzi 1.32.0 | Apache-2.0 |
| Rust toolchain, Android NDK and CMake (build the native library) | Apache-2.0 / MIT |
| OkHttp MockWebServer 4.12.0, kotlinx-coroutines-test 1.9.0, Compose ui-test | Apache-2.0 |

## Resources and design

| Item | Source | License |
|---|---|---|
| Launcher icon (TipsTopNetwork double peak), droplet artwork, website images | Made for TipsTopNetwork / TipVoice | Project license |
| Material icons | Google, via material-icons-extended | Apache-2.0 |
| Rubik (Latin, 400/500/600/700) | Bundled in `res/font` | SIL OFL-1.1 |
| Vazirmatn UI FD (Persian, 400/500/600/700) | Bundled in `res/font` | SIL OFL-1.1 |
| Pipeline design and cleanup prompt structure | Inspired by [Handy](https://github.com/cjpais/Handy) by CJ Pais | MIT, notice kept in NOTICE |

## Contributors

All commits and merged pull requests up to 0.4.0 are by the project owner, so the relicense needs no outside consent.
Outside MIT code can still be included later, keeping its notice in NOTICE.
