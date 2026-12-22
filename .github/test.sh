set -x
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
P=com.antisaint65.pdfbatch
adb shell am instrument -w $P.test/$P.BigBatchTest | tee result.txt
echo "::notice title=device test::$(grep -E 'PASS|FAIL|Crash|crash|shortMsg|longMsg' result.txt | tr '\n' ' ' | cut -c1-3000)"
mkdir -p shots; for s in working done; do adb exec-out run-as $P cat files/$s.png > shots/$s.png; done
adb pull "/sdcard/Documents/PDF Batches" out >/dev/null

find out -name '*_a.pdf' | sort | head -1 | while read f; do pdftoppm -r 60 -png -f 1 -l 1 "$f" shots/word; echo "::notice title=word text::$(pdftotext -layout "$f" - | tr '\n' '~' | cut -c1-900)"; done
for n in b c h; do f=$(find out -name "*_$n.pdf" | sort | head -1); pdftoppm -r 60 -png -f 1 -l 1 "$f" shots/$n; done
f=$(find out -name long.pdf | head -1); g=$(find out -name 'long (2).pdf' | head -1); pdftoppm -r 60 -png -f 2 -l 2 "$f" shots/long
echo "::notice title=row check::table rows $(pdftotext -layout "$f" - | grep -oE 'Person [0-9]+' | sort -u | wc -l) of 5000 (total $(pdftotext -layout "$f" - | grep -oE 'Person [0-9]+' | wc -l)); words $(pdftotext "$g" - | grep -oE 'word[0-9]+' | sort -u | wc -l) of 40000 (total $(pdftotext "$g" - | grep -oE 'word[0-9]+' | wc -l))"
echo "::notice title=folder::$(find out -type f | sed "s/.*\.//" | sort | uniq -c | tr "\n" " ") in $(find out -mindepth 1 -type d | wc -l) folder"
montage shots/*.png -tile 4x -geometry 480x+8+8 -background gray test-report.png || true
grep -q PASS result.txt
