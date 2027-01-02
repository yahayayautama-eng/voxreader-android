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
    if sys.argv[1] in ((n.get('text') or '').strip(), (n.get('content-desc') or '').strip()):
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
shown() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb pull /sdcard/ui.xml phone/ui.xml >/dev/null 2>&1; grep -q "$1" phone/ui.xml; }
# Picks a file in the phone's own file picker, as a person does, and says what the app makes of it.
open_file() {
  if shown 'text="Import a document"'; then tap "Import a document"; else tap "Import book"; fi
  tap "Choose a document"
  local i
  for i in 1 2 3 4 5; do shown "text=\"$1\"" && break; sleep 2; done
  if ! shown "text=\"$1\""; then echo "$1: not shown by the picker"; shot "picker-$1"; fail "could not pick $1"; return; fi
  tap "$1" >/dev/null
  local from=$(now)
  while [ $(($(now) - from)) -lt 90000 ]; do
    if shown "Start listening"; then echo "$1: opened as a book after $(($(now) - from)) ms"; return; fi
    if shown "damaged\|No readable\|is empty\|Could not"; then echo "$1: refused with a message"; return; fi
    sleep 1
  done
  echo "$1: neither opened nor refused in 90 s"; shot "stuck-$1"; fail "$1 got stuck"
}

# The same as tap, for something further down the page.
find_tap() {
  local i
  for i in 1 2 3 4 5 6; do
    shown "\(text\|content-desc\)=\"$1\"" && break
    adb shell input swipe 540 1700 540 900 400; sleep 1
  done
  tap "$1"
}
wait_for() { # player state, seconds
  local from=$(now)
  until [ "$(player)" = "$1" ]; do [ $(($(now) - from)) -gt $(($2 * 1000)) ] && return 1; done
  return 0
}
start_app() {
  timeout 90 adb shell am start -W -n "$APP/com.voxleaf.reader.MainActivity" >/dev/null || {
    fail "the app did not open in 90 s"; adb shell dumpsys activity activities 2>/dev/null | grep -i "resumed\|$APP" | head -8
    adb logcat -d | grep -i " E \|ANR\|$APP" | tail -40; }
  sleep "${1:-8}"
}
sql() { timeout 60 adb shell "run-as $APP sqlite3 databases/voxleaf_db \"$1\"" 2>&1 | tr -d '\r'; }
