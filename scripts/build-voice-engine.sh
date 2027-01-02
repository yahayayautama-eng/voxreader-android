#!/usr/bin/env bash
# Puts a newer ONNX Runtime under the sherpa-onnx voice engine and packs both as one AAR in app/libs.
#
# The engine as released carries ONNX Runtime 1.27.1, which computes one step of the Kokoro voice (ConvInteger) on
# one core of an ARM processor however many it is given. That barely kept up with reading, and the voice paused
# after each sentence. 1.32.0 makes the same voice three to four times as fast (scripts/voice-speed.py measures it).
# Drop this script and use the released AAR again once sherpa-onnx ships with 1.32 or later.
set -euo pipefail
ENGINE=1.13.5
RUNTIME=1.32.0
cd "$(dirname "$0")/.."
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT
curl -fsSL --retry 5 -o "$work/engine.aar" "https://github.com/k2-fsa/sherpa-onnx/releases/download/v$ENGINE/sherpa-onnx-$ENGINE.aar"
curl -fsSL --retry 5 -o "$work/runtime.aar" "https://repo1.maven.org/maven2/com/microsoft/onnxruntime/onnxruntime-android/$RUNTIME/onnxruntime-android-$RUNTIME.aar"
sha256sum -c - <<SUMS
6419cd8bc983e0c4fab06067f0fe0313fdc0f7103818ac1e7a08d50787b7a82b  $work/engine.aar
8e8dbb412ed4939675a157702f0c1e3621b436a645af7f7244536ac20bfad628  $work/runtime.aar
SUMS
mkdir "$work/aar"
unzip -q "$work/engine.aar" -d "$work/aar"
unzip -q "$work/runtime.aar" 'jni/*/libonnxruntime.so' -d "$work/runtime"
# Phones, and the emulated phone the checks run on.
for abi in arm64-v8a x86_64; do
  mkdir -p "$work/jni/$abi"
  cp "$work/aar/jni/$abi/libsherpa-onnx-jni.so" "$work/runtime/jni/$abi/libonnxruntime.so" "$work/jni/$abi/"
  python3 scripts/use-onnxruntime.py "$work/jni/$abi/libsherpa-onnx-jni.so" "$RUNTIME"
done
rm -r "$work/aar/jni"
mv "$work/jni" "$work/aar/jni"
out="$PWD/app/libs/sherpa-onnx-$ENGINE-onnxruntime-$RUNTIME.aar"
rm -f "$out"
# The same bytes each time it is built.
find "$work/aar" -exec touch -d 1980-02-01T00:00:00Z {} +
(cd "$work/aar" && find . -type f | LC_ALL=C sort | TZ=UTC zip -X -q "$out" -@)
sha256sum "$out"
