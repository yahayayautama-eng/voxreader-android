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
adb shell input text "'This%sis%sthe%sfirst%ssentence%sof%sthe%stest.%sHere%sis%sa%ssecond%sone,%sa%slittle%slonger%sthan%sthe%sfirst.%sThe%sthird%sone%sends%sit.%sA%sfourth%sis%shere%stoo.'"
sleep 2
tap "Add to library"; sleep 8; shot 7-book
tap "Start listening"; sleep 12; shot 8-reading
sleep 12; shot 9-reading-later
adb shell dumpsys media_session | grep -E "state=PlaybackState|description=" | head -4
adb shell input keyevent KEYCODE_BACK; sleep 2; adb shell input keyevent KEYCODE_BACK; sleep 3; shot 10-library-after
adb logcat -d > phone/logcat.txt
echo "--- app log"
PID=$(adb shell pidof "$APP" | tr -d '\r')
grep -E "FATAL EXCEPTION|E AndroidRuntime|UnsatisfiedLink|SherpaTts|Synthesis" phone/logcat.txt | tail -60
echo "running as: ${PID:-NOT RUNNING}"
if [ -z "$PID" ] || grep -q "FATAL EXCEPTION" phone/logcat.txt; then echo "The app crashed"; exit 1; fi
if [ -e phone/missing ]; then echo "A button was missing"; exit 1; fi
