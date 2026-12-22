#!/usr/bin/env bash
# نسخة TEST (release) على المحاكي بجانب التطبيق العادي: تثبيت، إضافة ملف، وانتظار قراءته كله في الخلفية، ولقطات بالمظهرين.
set -ux
OUT=app/build/test-app; mkdir -p $OUT
adb root; sleep 3; adb wait-for-device
adb install app/build/outputs/apk/debug/app-debug.apk
adb install app/build/outputs/apk/release/app-release.apk
adb shell pm list packages | grep hamishnotes | tee $OUT/packages.txt
PK=com.hamishnotes.app.test
shot() { adb exec-out screencap -p > "$OUT/$1.png"; adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml "$OUT/$1.xml" >/dev/null 2>&1; }
tap() { # يضغط أول عنصر نصه مطابق
  python3 - "$OUT/$1.xml" "$2" <<'P'
import re,sys,subprocess
try: s=open(sys.argv[1],encoding='utf8').read()
except OSError: sys.exit(1)
for m in re.finditer(r'<node [^>]*>',s):
    n=m[0]; t=re.search(r' text="([^"]*)"',n)[1]; d=re.search(r'content-desc="([^"]*)"',n)[1]
    if re.fullmatch(sys.argv[2],t) or re.fullmatch(sys.argv[2],d):
        a=list(map(int,re.findall(r'\d+',re.search(r'bounds="([^"]*)"',n)[1]))); subprocess.run(['adb','shell','input','tap',str((a[0]+a[2])//2),str((a[1]+a[3])//2)]); print('tapped',t or d); sys.exit(0)
sys.exit(1)
P
}
adb shell monkey -p $PK -c android.intent.category.LAUNCHER 1; sleep 12; shot start
for i in 1 2 3 4 5 6; do tap start 'ليس الآن|Not now|تخطّي|تخطي|Skip|Allow|السماح|متابعة|Continue|ابدأ|Start|التالي|Next' || break; sleep 4; shot start; cp $OUT/start.png $OUT/start$i.png; done
adb push app/build/reading/all.pdf /data/local/tmp/all.pdf
U=$(adb shell stat -c %u /data/data/$PK | tr -d '\r')
adb shell "cp /data/local/tmp/all.pdf /data/data/$PK/files/all.pdf; chown $U:$U /data/data/$PK/files/all.pdf; restorecon /data/data/$PK/files/all.pdf"
adb logcat -c
adb shell am start -n $PK/com.hamishnotes.app.MainActivity >/dev/null 2>&1
adb shell am start -a android.intent.action.VIEW -t application/pdf -d file:///data/data/$PK/files/all.pdf $PK
sleep 8; shot running
T0=$(date +%s); PAGES=$(pdfinfo app/build/reading/all.pdf | awk '/^Pages/{print $2}'); N=0
for i in $(seq 1 100); do
  N=$(adb shell "ls /data/data/$PK/files/ocr2/*/ 2>/dev/null" | grep -c '\.json')
  [ "$N" -ge "$PAGES" ] && break; sleep 3
done
echo "read=$N/$PAGES seconds=$(( $(date +%s) - T0 + 8 ))" | tee $OUT/times.txt
shot done-light; adb shell cmd uimode night yes; sleep 4; shot done-dark
adb logcat -d > $OUT/logcat.txt
grep -E 'FATAL|UnsatisfiedLink|NoSuchMethod|RichReader' $OUT/logcat.txt | head -20 | tee $OUT/errors.txt
adb shell ls -la /data/data/$PK/files/ocr2/* | tee $OUT/ocr2.txt | tail -5
exit 0
