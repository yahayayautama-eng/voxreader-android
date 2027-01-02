#!/usr/bin/env bash
# The quieter parts of the app: text shared from another app, search, bookmarks, a backup restored to an
# emptied phone, and the free hour running out. Fails if one of them does not do its job.
set -uo pipefail
APK=$1
APP=com.tendercrafthq.voxreader.debug
. "$(dirname "$0")/phone-lib.sh"

adb root >/dev/null 2>&1; sleep 3
adb install -g "$APK" || exit 1
adb logcat -c
mkdir -p phone/files
python3 - <<'PY'
import zipfile
parts = {
    'The river': 'The river froze in a single night. The ferryman walked across it with his lantern. He did not look back. Nobody saw him go. By noon there were footprints everywhere. No one could say which were his.',
    'The harbour': 'There was a boat waiting in the harbour. Nobody had seen the captain since the storm. The crew sat on the stones and talked about the price of rope. A gull stole some bread. Then the wind turned. They all stood up at once.',
    'The garden': 'The garden had not been touched for years. Roses had climbed over the wall and down the other side. A marmalade cat slept on the sundial. It opened one eye at the gate. It closed it again. The afternoon went on without them. '
        # Long enough that the book is not over while the next search is typed.
        'Somebody had left a chair under the pear tree. The cushion was still dry. A kettle stood on the step with its lid beside it. Nobody came out to fetch it. The gate moved a little in the wind. It had been painted green once. Beyond it the lane went down to the water. Two children were counting boats there. They had got as far as nine. One of them wanted to start again.'}
with zipfile.ZipFile('phone/files/walk.epub', 'w', zipfile.ZIP_DEFLATED) as f:
    f.writestr('META-INF/container.xml', '<container><rootfiles><rootfile full-path="b.opf" media-type="application/oebps-package+xml"/></rootfiles></container>')
    f.writestr('b.opf', '<package><metadata><dc:title>Three Places</dc:title></metadata><manifest>' + ''.join(f'<item id="c{i}" href="c{i}.xhtml"/>' for i in range(3)) + '</manifest><spine>' + ''.join(f'<itemref idref="c{i}"/>' for i in range(3)) + '</spine></package>')
    for i, (title, text) in enumerate(parts.items()):
        f.writestr(f'c{i}.xhtml', f'<html><body><h1>{title}</h1><p>{text}</p></body></html>')
PY
adb push phone/files/walk.epub /sdcard/Download/ >/dev/null
adb shell content call --uri content://media --method scan_volume --arg external_primary >/dev/null 2>&1

place() { sql "select p.currentChapterIndex || ':' || p.currentPosition from reading_progress p join books b on b.id=p.bookId where b.title='Three Places'"; }
share() { adb shell "am start -W -a android.intent.action.SEND -t text/plain --es android.intent.extra.SUBJECT '$1' --es android.intent.extra.TEXT '$2' -n $APP/com.voxleaf.reader.MainActivity" >/dev/null; }

echo "--- text shared from another app, with the app closed and then open"
share "Ice" "The ice began to sing in the evening. https://example.org/story"; sleep 16
if shown 'text="Start listening"'; then echo "shared text became a book"; shown 'text="Ice"' || fail "its title was lost"; else fail "shared text did not become a book"; shot r1-share; fi
shot r1-shared
adb shell am force-stop "$APP"; start_app
share "Rope" "The crew talked about the price of rope."; sleep 8
shown 'text="Start listening"' && echo "and again while the app was open" || fail "text shared to the open app did not become a book"
adb shell am force-stop "$APP"; start_app
share "A page" "https://example.org/page"; sleep 1; shot r2-link-only; sleep 5
echo "books: $(sql "select group_concat(title, ' / ') from books")"
[ "$(sql 'select count(*) from books')" = 2 ] || fail "a bare link was taken for a book"
[ "$(sql "select count(*) from text_chunks where text like '%example.org%'")" = 0 ] || fail "the page's address is read aloud"

echo "--- search in the library"
open_file walk.epub
adb shell am force-stop "$APP"; start_app
tap "Search your library"; say "three"
shown 'text="Three Places"' || fail "the library search misses the book"
shown 'text="Rope"' && fail "the library search shows other books"
shot r3-library-search
adb shell input keyevent KEYCODE_ESCAPE; adb shell am force-stop "$APP"; start_app
tap "Search library"; tap "Title, author, description, or genre"; say "places"
shown 'text="1 result"' || fail "the full search does not find the book"
shot r4-full-search
adb shell am force-stop "$APP"; start_app

echo "--- search in a book, while it is read"
tap "Three Places"; tap "Start listening"; wait_for PLAYING 90 || fail "the book does not start"
tap "Search in book"; tap "Search in book"; say "marmalade"; sleep 1
shot r5-book-search
tap "A marmalade cat slept on the sundial."
from=$(now); until [ "$(place)" = "2:2" ]; do [ $(($(now) - from)) -gt 60000 ] && break; done
case $(place) in 2:[2-5]) echo "jumped to $(place)" ;; *) fail "the search result opened $(place), not 2:2" ;; esac

echo "--- a bookmark made while the voice goes on"
tap "Search in book"; tap "Search in book"; say "captain"; sleep 1
tap "Nobody had seen the captain since the storm."
wait_for PLAYING 60 || fail "the voice did not go on from the search result"
tap "Add bookmark" >/dev/null; asked=$(place)
tap "Note (optional)"; say "the captain is missing"
from=$(now); while [ "$(place)" = "$asked" ]; do [ $(($(now) - from)) -gt 60000 ] && { fail "the voice stopped for the note"; break; }; done; sleep 2
echo "the voice went on from $asked to $(place) while the note was written"
adb shell input keyevent KEYCODE_ESCAPE; sleep 1
shown 'text="Save"' || shot r6-save-hidden
tap "Save"; sleep 2
marked=$(sql "select chapterIndex || ':' || sentenceIndex || ' ' || textSnippet || ' [' || note || ']' from bookmarks")
echo "bookmark: $marked"
case $marked in "$asked "*"captain is missing"*) ;; *) fail "the bookmark is missing or at the wrong place" ;; esac
adb shell cmd media_session dispatch pause; sleep 2
adb shell am force-stop "$APP"; start_app
tap "Bookmarks"; shot r6-bookmarks
tap "the captain is missing"; sleep 3; shot r7-bookmark-opened
shown "The harbour" || fail "the bookmark does not open its chapter"

echo "--- backup, then an emptied phone"
adb shell am force-stop "$APP"; start_app
before="$(sql 'select count(*) from books') books, $(sql 'select count(*) from bookmarks') bookmark, $(sql 'select count(*) from text_chunks') sentences, place $(place)"
tap "Settings"; find_tap "Back up library"; sleep 2; shot r8-save-where
if shown 'text="SAVE"'; then tap "SAVE"; else tap "Save"; fi
sleep 5; shot r9-backed-up
shown "Backup saved" || fail "the app does not say the backup was saved"
adb shell ls -la /sdcard/Download/ | grep backup || fail "no backup file"
adb shell pm clear "$APP" >/dev/null; adb shell pm grant "$APP" android.permission.POST_NOTIFICATIONS
start_app 15
echo "opened after being emptied"
[ "$(sql 'select count(*) from books')" = 0 ] || fail "the phone was not emptied"
tap "Settings"; find_tap "Restore"; sleep 3; shot r10-pick-backup
tap "vox-reader-backup.json"; sleep 2; shot r11-confirm; tap "Restore"; sleep 6; shot r12-restored
after="$(sql 'select count(*) from books') books, $(sql 'select count(*) from bookmarks') bookmark, $(sql 'select count(*) from text_chunks') sentences, place $(place)"
echo "before: $before"; echo "after:  $after"
[ "$before" = "$after" ] || fail "the restored library differs"

echo "--- the free hour running out"
adb shell am force-stop "$APP"; sleep 1
today=$(adb shell date +%F | tr -d '\r')
# From the first page, so that the book does not end before the hour does.
sql "update reading_progress set currentChapterIndex=0, currentPosition=0"
sql "delete from listening_days where date='$today'; insert into listening_days(date, bookId, seconds) select '$today', id, 3580 from books where title='Three Places'"
start_app
shown 'text="1m left today"' || { shot r13-left; fail "the library does not show the last minute"; }
tap "Three Places"; if shown 'text="Start listening"'; then tap "Start listening"; else tap "Resume · Ch 1"; fi
wait_for PLAYING 90 || fail "the last minute does not play"
wait_for PAUSED 150 || fail "the voice went on after the free hour: $(player)"
sleep 2; shot r14-limit
shown "Daily listening limit reached" && echo "stopped and said why, at $(sql "select sum(seconds) from listening_days where date='$today'") s" || fail "no word about the limit"
held=$(place)
tap "Not now"
adb shell cmd media_session dispatch play; sleep 8
S=$(player); echo "after pressing play again: $S, place $(place), it was $held"
[ "$S" = PLAYING ] && fail "the voice goes on after the limit"
shown "Daily listening limit reached" && tap "Not now"
shot r15-after-limit
tap "Next sentence"; sleep 4; [ "$(player)" = PLAYING ] && fail "Next gets round the limit"
shown "Daily listening limit reached" && tap "Not now"

echo "--- the next morning"
adb shell settings put global auto_time 0
adb shell date "$(date -d "$today + 1 day" +%m%d)0900$(date -d "$today + 1 day" +%Y).00" >/dev/null; sleep 2
adb shell cmd media_session dispatch play
if wait_for PLAYING 90; then echo "reads again the next day"; else fail "still silent the next day: $(player)"; shot r16-next-day; fi

adb logcat -d > phone/logcat.txt
grep -E "FATAL EXCEPTION|ANR in" -A12 phone/logcat.txt | head -60
grep -qE "FATAL EXCEPTION|ANR in $APP" phone/logcat.txt && fail "the app crashed or hung"
if [ -e phone/missing ]; then exit 1; fi
echo "Nothing broke."
