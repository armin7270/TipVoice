# Native code

TipVoice's on-device speech engine is [tinyasr](https://github.com/dkaraush/tinyasr) by Dmitry Karaush
(GPL-3.0-or-later): a Rust Zipformer2 recognizer with a C API, plus Silero VAD.

- `tinyasr/` holds tinyasr's source, vendored from upstream commit
  `fd5849b95a9bc7512f0c834158451aae219191fe` (only `Cargo.lock` is added, so builds can run `--locked --offline`;
  tinyasr has no dependencies). `app/src/main/java/ir/tipstopnetwork/tipvoice/engine/ModelPacks.kt` pins the model files to the
  same commit, because the library and its model format move together. Update both with `update-tinyasr.sh <commit>`
  and refresh the SHA-256 values in `ModelPacks.kt`.
- One local patch rides on the vendored source: `tinyasr-tipvoice.patch` exports each word's summed token
  log-probability and token count (`lp`/`nt` in the words JSON) so Kotlin can score a whole decode for the
  automatic Persian/Azerbaijani choice (0.1.15). `update-tinyasr.sh` re-applies it after every re-vendor;
  if it stops applying, fix the patch by hand instead of dropping the score export.
- `jni/` is the JNI bridge (`tipvoice_asr.c`) and the CMake build. CMake runs `cargo build --features c-api` for the
  ABI Gradle asks for and links the resulting static library into `libtipvoice_asr.so`.

## Building

You need Rust (stable, 1.85 or newer, edition 2024) with the Android targets, plus the NDK Gradle asks for
(`ndkVersion` in `app/build.gradle.kts`):

```bash
rustup target add aarch64-linux-android armv7-linux-androideabi x86_64-linux-android
./gradlew assembleDebug
```

Without Rust, build with `./gradlew assembleDebug -Ptipvoice.skipNative=true`; the app then works with own-server
profiles only.

## Models

The app downloads model packs only after the user picks one, from tinyasr's repository at the pinned commit, and
checks each file's SHA-256 before unpacking it into app-private storage. The models are GPL-3.0-or-later (tinyasr);
Silero VAD is MIT. TipVoice never uses Telegram's own server-side packs.
