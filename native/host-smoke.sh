#!/usr/bin/env bash
# Builds the JNI bridge and tinyasr for this computer (Linux x86_64 or arm64) and runs TinyAsrHostSmokeTest
# against a real pack: ./native/host-smoke.sh <dir with en-fa.tzf (or another pack) and silero_vad.onnx> <audio.wav>
# The audio must be 16 kHz mono 16-bit PCM WAV.
set -euo pipefail
models="${1:?models dir}"; wav="${2:?16 kHz mono wav}"
root="$(cd "$(dirname "$0")/.." && pwd)"
out="$root/native/tinyasr/target/host-jni"
mkdir -p "$out"
(cd "$root/native/tinyasr" && cargo build --release --locked --offline --features c-api)
jdk="${JAVA_HOME:?set JAVA_HOME}"
cc -O2 -shared -fPIC -I"$jdk/include" -I"$jdk/include/linux" -I"$root/native/tinyasr/include" \
  "$root/native/jni/tipvoice_asr.c" "$root/native/tinyasr/target/release/libtinyasr.a" -lm -lpthread -ldl \
  -o "$out/libtipvoice_asr.so"
cd "$root"
./gradlew :app:testDebugUnitTest --tests 'ir.tipstopnetwork.tipvoice.TinyAsrHostSmokeTest' \
  -Dtipvoice.asr.hostLibDir="$out" -Dtipvoice.asr.models="$models" -Dtipvoice.asr.wav="$wav" "${@:3}"
