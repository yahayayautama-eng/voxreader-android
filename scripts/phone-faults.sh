#!/usr/bin/env bash
# The three faults found on a real phone: a slow start, a deleted book that is still read, and a
# player that loads for ever at the end of a book. Prints times; fails if a fault is there.
# Its times are an emulator's on a server, not a phone's: they compare one build with another.
set -uo pipefail
APK=$1
APP=com.tendercrafthq.voxreader.debug
. "$(dirname "$0")/phone-lib.sh"

# Taps $1 and prints how long until the voice is heard.
time_to_sound() {
  local from=$(now)
  # The tap itself waits 3 s for the screen to settle; the clock runs through it.
  tap "$1" >/dev/null &
  until [ "$(player)" = PLAYING ]; do
    if [ $(($(now) - from)) -gt 240000 ]; then echo "$2: no sound in 240 s"; touch phone/missing; wait; return; fi
  done
  echo "$2: $(($(now) - from)) ms"
  wait
}

adb install -g "$APK" || exit 1
adb logcat -c
adb shell am start -W -n "$APP/com.voxleaf.reader.MainActivity" | grep TotalTime
sleep 15
add_text "It was the coldest morning that anyone in the village could remember and the river had frozen from one bank to the other in a single night, so the old ferryman walked across it with his lantern before the sun was up. He did not look back. Nobody saw him go. The lantern was still burning on the far side at noon. By then there were footprints everywhere and no one could say which were his. The children ran out to look. Their mothers called them in again. In the evening the ice began to sing. It was a low sound like a great door closing. Everyone in the village stood still to hear it. Nobody spoke for a long time after that."
shot 1-book

echo "--- slow start"
time_to_sound "Start listening" "first start after opening the app"
shot 2-speaking
for i in 1 2; do
  adb shell cmd media_session dispatch stop; sleep 2
  adb shell input keyevent KEYCODE_BACK; sleep 2
  time_to_sound "Start listening" "later start $i"
done

echo "--- Next, five times quickly"
tap "Next sentence"
adb shell "input tap $AT; input tap $AT; input tap $AT; input tap $AT"
from=$(now)
until [ "$(player)" = PLAYING ]; do [ $(($(now) - from)) -gt 240000 ] && { fail "nothing is heard after Next"; break; }; done
echo "heard again after: $(($(now) - from)) ms"

echo "--- another book started while this one is read"
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell input keyevent KEYCODE_BACK; sleep 2
add_text "This is the second book and it begins with a sentence of its own. It has a few more after that. The road went over the hill and down to the sea. There was a boat waiting. Nobody had seen the captain since the storm. The crew sat on the stones and talked about the price of rope. A gull stole somebody's bread. Then the wind turned and they all stood up at once."
time_to_sound "Start listening" "second book"
shot 2b-second-book

echo "--- deleted while it is read"
adb shell input keyevent KEYCODE_BACK; sleep 2
tap "Delete"; tap "Remove"; sleep 2
S=$(player); echo "player after the delete: $S"
case $S in PLAYING|BUFFERING|PAUSED) fail "the deleted book is still held by the player" ;; esac
shot 3-deleted
adb shell cmd media_session dispatch play; sleep 5
S=$(player); echo "after pressing play on a headset: $S"
case $S in PLAYING|BUFFERING) fail "the deleted book came back" ;; esac
adb shell dumpsys notification --noredact | grep -c "pkg=$APP" | sed 's/^/notifications left: /'

echo "--- end of a book"
adb shell am force-stop "$APP"; sleep 1
adb shell am start -W -n "$APP/com.voxleaf.reader.MainActivity" >/dev/null; sleep 12
# Dotted lines, as in the contents page of a PDF, have nothing in them to say.
add_text "This one is short. . . . . The end is here. . . ."
tap "Start listening"
# Waits until the player is neither speaking nor getting ready, or gives up after two minutes.
settle() {
  local from=$(now) s
  while s=$(player); [ "$s" = PLAYING ] || [ "$s" = BUFFERING ]; do
    [ $(($(now) - from)) -gt 120000 ] && break
  done
  echo "$s"
}
S=$(settle); echo "after the last words: $S"
[ "$S" = BUFFERING ] && fail "loading for ever after the last words"
shot 4-end
for i in 1 2 3; do tap "Next sentence" || true; done
S=$(settle); echo "after Next at the end: $S"
[ "$S" = BUFFERING ] && fail "Next at the end of the book loads for ever"
shot 5-next-at-end

adb logcat -d > phone/logcat.txt
grep -E "FATAL EXCEPTION|First sound|SherpaTts|TtsManager" phone/logcat.txt | tail -30
grep -q "FATAL EXCEPTION" phone/logcat.txt && fail "the app crashed"
if [ -e phone/missing ]; then exit 1; fi
echo "None of the three faults is there."
