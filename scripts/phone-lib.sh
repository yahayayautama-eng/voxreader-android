# Shared by the emulated-phone checks. Expects APP to be set.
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
  AT=$at
  adb shell input tap $at
  sleep 3
}

# Types word by word, as a person does: one long burst from adb outruns the slow emulator.
say() {
  local word
  set -f # a word may be an asterisk
  for word in $1; do adb shell input text "'$word%s'"; done
  set +f; sleep 3
}

# What the system's media controls show for the app: PLAYING, BUFFERING, PAUSED, STOPPED or NONE.
player() {
  local s
  adb shell dumpsys media_session > phone/session.txt 2>/dev/null
  s=$(tr -d '\r' < phone/session.txt | awk -v app="$APP" '
    /VoxLeafPlayback/ { mine = 1 }
    mine && /state=PlaybackState/ { match($0, /state=[A-Z]+\(/); print substr($0, RSTART + 6, RLENGTH - 7); exit }')
  echo "${s:-NONE}"
}
now() { date +%s%3N; }
fail() { echo "FAULT: $1"; touch phone/missing; }
add_text() { tap "Paste text"; tap "Text to read"; say "$1"; tap "Add to library"; sleep 5; }
