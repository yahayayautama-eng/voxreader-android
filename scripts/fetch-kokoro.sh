#!/usr/bin/env bash
# Downloads the Kokoro voices into the voice asset pack. The files are kept out of git because the
# model is over GitHub's 100 MB file limit. Run from the repository root, once per checkout and again
# when switching between the two store builds, since both packs use the same folder:
#   bash scripts/fetch-kokoro.sh       v1.1, English + Mandarin, for the huawei build
#   bash scripts/fetch-kokoro.sh en    v0.19, the Windows app's eleven English voices, for the google build
set -euo pipefail

case "${1:-multi}" in
  multi)
    NAME="kokoro-int8-multi-lang-v1_1"
    SHA256="259c9c8bc906d6078e4e0570421885dabb68b539c2f970fcbb890a58eeaf3e9c"
    EXTRA="lexicon-us-en.txt lexicon-zh.txt phone-zh.fst date-zh.fst number-zh.fst"
    ;;
  en)
    NAME="kokoro-int8-en-v0_19"
    # Same archive and checksum as the Windows app's THIRD-PARTY-NOTICES.
    SHA256="c9f0dd393615805b0bab050c340834d5e684e732aec91c0e860cd30e982c08bd"
    EXTRA=""
    ;;
  *) echo "usage: fetch-kokoro.sh [multi|en]" >&2; exit 2 ;;
esac
URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/$NAME.tar.bz2"
DEST="offlinevoices/src/main/assets/sherpa/kokoro"

work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

# -C - resumes a dropped transfer; an archive over 100 MB often needs it on slow links.
until curl -fSL --retry 5 -C - -o "$work/kokoro.tar.bz2" "$URL"; do echo "retrying download"; done
echo "$SHA256  $work/kokoro.tar.bz2" | sha256sum -c -
tar -xjf "$work/kokoro.tar.bz2" -C "$work"

src="$work/$NAME"
# Leftovers of the other pack would be shipped, and would make the app take this pack for that one.
rm -rf offlinevoices/src/main/assets/sherpa/kokoro
mkdir -p "$DEST"
cp "$src/model.int8.onnx" "$DEST/model.onnx"
# The espeak data and jieba dict in the archive are not copied: the app shares the espeak data
# already bundled for the English voice, and sherpa-onnx 1.13+ no longer reads the jieba dict.
for file in voices.bin tokens.txt LICENSE $EXTRA; do cp "$src/$file" "$DEST/"; done
echo "Kokoro voices ($NAME) installed in $DEST"
