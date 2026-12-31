#!/usr/bin/env bash
# What a listener does beyond pressing Play: locks the screen, lets chapters pass, leaves the reader, pulls
# the headphones out, closes the app and comes back, opens files of every kind. Fails on a crash or a lost place.
set -uo pipefail
APK=$1
APP=com.tendercrafthq.voxreader.debug
. "$(dirname "$0")/phone-lib.sh"

adb root >/dev/null 2>&1; sleep 3
adb install -g "$APK" || exit 1
adb logcat -c

# Files of every kind, good and bad, opened as a file manager would.
python3 - <<'PY'
import os, zipfile
os.makedirs('phone/files', exist_ok=True)
def z(name, parts):
    with zipfile.ZipFile('phone/files/' + name, 'w', zipfile.ZIP_DEFLATED) as f:
        for k, v in parts.items(): f.writestr(k, v)
def chapter(n): return f"<html><body><h1>Part {n}</h1><p>This is part {n}&nbsp;of the book.</p><p>It is short.</p></body></html>"
ids = range(1, 7)
z('good.epub', {
    'META-INF/container.xml': '<container><rootfiles><rootfile full-path="b.opf" media-type="application/oebps-package+xml"/></rootfiles></container>',
    'b.opf': '<package><metadata><dc:title>Six Parts</dc:title></metadata><manifest>' + ''.join(f'<item id="c{i}" href="part%20{i}.xhtml"/>' for i in ids) + '</manifest><spine>' + ''.join(f'<itemref idref="c{i}"/>' for i in ids) + '</spine></package>',
    **{f'part {i}.xhtml': chapter(i) for i in ids}})
z('good.docx', {'word/document.xml': '<w:document><w:body><w:p><w:r><w:t>A letter</w:t><w:br/><w:t>on two lines.</w:t></w:r></w:p></w:body></w:document>'})
open('phone/files/good.txt', 'wb').write(b'\xff\xfe' + 'A note saved by Notepad. “Fine,” it said.'.encode('utf-16-le'))
open('phone/files/long.txt', 'w').write('\n'.join(f'Line {i} of a very long file that never leaves a blank line.' for i in range(60000)))
open('phone/files/bad.pdf', 'w').write('%PDF-1.4 nothing after this')
open('phone/files/bad.epub', 'wb').write(open('phone/files/good.epub', 'rb').read()[:900])
open('phone/files/empty.txt', 'w').close()
def pdf(name, text):
    objs = ['<< /Type /Catalog /Pages 2 0 R >>', '<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
            '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Contents 4 0 R /Resources << /Font << /F1 5 0 R >> >> >>',
            None, '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>']
    s = f'BT /F1 14 Tf 72 700 Td ({text}) Tj ET'; objs[3] = f'<< /Length {len(s)} >>\nstream\n{s}\nendstream'
    out, at = '%PDF-1.4\n', []
    for i, o in enumerate(objs, 1): at.append(len(out)); out += f'{i} 0 obj\n{o}\nendobj\n'
    x = len(out); out += f'xref\n0 {len(objs)+1}\n0000000000 65535 f \n' + ''.join(f'{a:010d} 00000 n \n' for a in at)
    out += f'trailer << /Size {len(objs)+1} /Root 1 0 R >>\nstartxref\n{x}\n%%EOF'
    open('phone/files/' + name, 'w').write(out)
pdf('good.pdf', 'A short page in a real PDF file.')
PY
for f in phone/files/*; do adb push "$f" /sdcard/Download/ >/dev/null; done
adb shell content call --uri content://media --method scan_volume --arg external_primary >/dev/null 2>&1
adb shell am start -W -n "$APP/com.voxleaf.reader.MainActivity" | grep TotalTime; sleep 12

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
echo "--- files"
for f in good.txt good.pdf good.docx bad.pdf bad.epub empty.txt long.txt good.epub; do
  open_file $f
  case $f in bad*) shown "Choose a document" || fail "no way to choose another file after $f" ;; esac
  adb shell am force-stop "$APP"; sleep 1
  adb shell am start -W -n "$APP/com.voxleaf.reader.MainActivity" >/dev/null; sleep 6
done
shot w1-library

place() { adb shell "run-as $APP sqlite3 databases/voxleaf_db 'select p.currentChapterIndex, p.currentPosition from reading_progress p join books b on b.id=p.bookId where b.title=\"Six Parts\"'" 2>/dev/null | tr -d '\r'; }
until_chapter() { # number, seconds: waits for the media controls to name the part
  local from=$(now)
  while [ $(($(now) - from)) -lt $(($2 * 1000)) ]; do
    adb shell dumpsys media_session 2>/dev/null | grep -A60 VoxLeafPlayback | grep -q "Part $1" && return 0; sleep 1
  done; return 1
}
echo "--- chapters passing with the screen locked"
tap "Six Parts"; tap "Start listening"
from=$(now); until [ "$(player)" = PLAYING ]; do [ $(($(now) - from)) -gt 90000 ] && { fail "the book does not start"; break; }; done
adb shell input keyevent KEYCODE_HOME; adb shell input keyevent KEYCODE_SLEEP; sleep 1
adb shell cmd deviceidle force-idle >/dev/null 2>&1
if until_chapter 4 240; then echo "reached part 4 with the screen locked"; else fail "stopped before part 4: $(player)"; fi

echo "--- headphones pulled out"
adb shell am broadcast -a android.media.AUDIO_BECOMING_NOISY >/dev/null 2>&1; sleep 2
S=$(player); echo "after the headphones: $S"; [ "$S" = PAUSED ] || fail "went on reading aloud: $S"

echo "--- the place after closing the app"
adb shell cmd deviceidle unforce >/dev/null 2>&1
adb shell input keyevent KEYCODE_WAKEUP; adb shell wm dismiss-keyguard; sleep 2
echo "saved place: $(place)"
adb shell am force-stop "$APP"; sleep 1
adb shell am start -W -n "$APP/com.voxleaf.reader.MainActivity" >/dev/null; sleep 8
shot w2-reopened
tap "Six Parts"; shot w3-details
adb logcat -d > phone/logcat.txt
grep -E "FATAL EXCEPTION|ANR in|ForegroundServiceStartNotAllowed|Playing without" -A12 phone/logcat.txt | head -60
grep -qE "FATAL EXCEPTION|ANR in $APP" phone/logcat.txt && fail "the app crashed or hung"

echo "--- large text, both themes"
adb shell settings put system font_scale 1.6; adb shell cmd uimode night yes; sleep 3
adb shell am force-stop "$APP"; adb shell am start -W -n "$APP/com.voxleaf.reader.MainActivity" >/dev/null; sleep 8
shot w4-large-dark-library; tap "Six Parts"; shot w5-large-dark-details; tap "Resume · Ch 4"; sleep 8; shot w6-large-dark-reader
adb shell cmd uimode night no; sleep 4; shot w7-large-light-reader
echo "--- going on where it stopped"
from=$(now); until [ "$(player)" = PLAYING ]; do [ $(($(now) - from)) -gt 90000 ] && { fail "Resume does not start"; break; }; done
echo "place after resuming: $(place)"
adb shell settings put system font_scale 1.0; adb shell input keyevent KEYCODE_BACK; sleep 2; adb shell input keyevent KEYCODE_BACK; sleep 2
shot w8-library-while-reading
adb logcat -d | grep -q "FATAL EXCEPTION" && fail "the app crashed with large text"
if [ -e phone/missing ]; then exit 1; fi
echo "Nothing broke."
