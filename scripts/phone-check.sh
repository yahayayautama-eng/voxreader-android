#!/usr/bin/env bash
# Installs the test app on a running emulator, walks the main screens, plays a voice sample and reads
# a pasted passage, and fails if the app crashes. Pictures go to phone/.
set -uo pipefail
APK=$1
APP=com.tendercrafthq.voxreader.debug
mkdir -p phone
shot() { adb exec-out screencap -p > "phone/$1.png"; }
# Taps the first thing on screen whose text or description is exactly $1.
tap() {
  adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
  adb pull -q /sdcard/ui.xml phone/ui.xml >/dev/null 2>&1
  local at
  at=$(python3 - "$1" <<'PY'
import re, sys, xml.etree.ElementTree as ET
for n in ET.parse('phone/ui.xml').iter('node'):
    if sys.argv[1] in (n.get('text'), n.get('content-desc')):
        a, b, c, d = map(int, re.findall(r'\d+', n.get('bounds')))
        print((a + c) // 2, (b + d) // 2)
        break
PY
)
  if [ -z "$at" ]; then echo "NOT FOUND: $1"; touch phone/missing; return 1; fi
  echo "tap $1 at $at"
  adb shell input tap $at
  sleep 3
}
adb install -g "$APK" || exit 1
adb logcat -c
adb shell am start -W -n "$APP/com.voxleaf.reader.MainActivity"
sleep 15; shot 1-library
tap "Voice"; shot 2-voice
tap "Play sample"; sleep 25; shot 3-sample
adb shell dumpsys audio | grep -iE "started|AudioPlaybackConfiguration" | tail -5
tap "Bookmarks"; shot 4-bookmarks
tap "Settings"; shot 5-settings
tap "Library"
tap "Paste text"; shot 6-paste
tap "Text to read"
# Word by word, as a person types: one long burst from adb outruns the slow emulator.
SAY="This is the first sentence of the test. Here is a second one. The third one ends it."
for word in $SAY; do adb shell input text "'$word%s'"; done
sleep 5; shot 6-pasted
adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1
if adb shell cat /sdcard/ui.xml | grep -q "$SAY"; then echo "all the text arrived"; else echo "TEXT LOST"; touch phone/missing; fi
tap "Add to library"; sleep 8; shot 7-book
tap "Start listening"
# An emulator translates the voice engine's phone code, so the first sentence takes far longer here
# than on a phone. Wait for real playback, then keep a copy of what was spoken.
FROM=$SECONDS
until adb shell dumpsys media_session | grep -q "state=PLAYING(3)"; do
  if [ $((SECONDS - FROM)) -gt 180 ]; then echo "The voice never started"; touch phone/missing; break; fi
  sleep 2
done
echo "voice started after $((SECONDS - FROM)) s"
shot 8-reading
for i in $(seq 1 14); do
  for f in $(adb shell run-as "$APP" find . -name "'audio-*.wav'" | tr -d '\r'); do
    adb exec-out run-as "$APP" cat "$f" > "phone/$(basename "$f")"
  done
  sleep 5
done
shot 9-reading-later
python3 - <<'PY'
import array, glob, sys, wave
files = sorted(glob.glob('phone/audio-*.wav'), key=lambda f: int(f.split('-')[1][:-4]))
heard = 0
for f in files:
    try:
        w = wave.open(f); a = array.array('h', w.readframes(w.getnframes()))
    except Exception as e:
        print(f, 'incomplete copy', e); continue
    loud = (sum(x * x for x in a) / max(1, len(a))) ** 0.5
    heard += loud > 200
    print(f"{f}: {len(a) / w.getframerate():.1f} s at {w.getframerate()} Hz, loudness {loud:.0f}")
if not heard: print('No speech was made'); open('phone/missing', 'w').close()
PY
adb shell input keyevent KEYCODE_BACK; sleep 2; adb shell input keyevent KEYCODE_BACK; sleep 3; shot 10-library-after
adb logcat -d > phone/logcat.txt
echo "--- app log"
PID=$(adb shell pidof "$APP" | tr -d '\r')
grep -E "FATAL EXCEPTION|E AndroidRuntime|UnsatisfiedLink|SherpaTts|Synthesis" phone/logcat.txt | tail -60
echo "running as: ${PID:-NOT RUNNING}"
if [ -z "$PID" ] || grep -q "FATAL EXCEPTION" phone/logcat.txt; then echo "The app crashed"; exit 1; fi
if [ -e phone/missing ]; then echo "A button was missing"; exit 1; fi
