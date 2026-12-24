#!/bin/bash
# يشغّل ملف IPA نفسه (بناء الجهاز بكل مكتباته) داخل محاكي iPad، ويفشل إن أُغلق البرنامج عند الفتح.
# الاستعمال: ios-launch.sh <Hamish-iPad.ipa> <إصدار iOS الرئيسي>
set -eo pipefail
shopt -s nullglob
IPA=$(cd "$(dirname "$1")" && pwd)/$(basename "$1"); OS=$2
mkdir -p "launch-$OS"; cd "launch-$OS"
DIAG=~/Library/Logs/DiagnosticReports
rm -f $DIAG/*Hamish*
unzip -q "$IPA"
APP=Payload/Hamish.app
# غلاف فارغ تضيفه Xcode للمكتبة المدموجة في البرنامج، ولا يرتبط به البرنامج؛ محاكي iOS 26 يرفض تثبيته بعد التحويل
if ! otool -L $APP/Hamish | grep -q onnxruntime; then rm -rf $APP/Frameworks/onnxruntime.framework; fi
for f in $APP/Hamish $APP/PlugIns/*.appex/HamishWidget $APP/Frameworks/*.framework/*; do
  if file "$f" | grep -q Mach-O; then
    xcrun vtool -set-build-version 7 17.4 18.5 -replace -output "$f.sim" "$f" && mv "$f.sim" "$f" && chmod +x "$f"
    codesign -f -s - "$f"
  fi
done
for d in $APP/Frameworks/*.framework $APP/PlugIns/*.appex; do codesign -f -s - "$d"; done
plutil -replace CFBundleSupportedPlatforms -json '["iPhoneSimulator"]' $APP/Info.plist
codesign -f -s - $APP
xcrun simctl list runtimes
RT=$(xcrun simctl list runtimes -j | python3 -c "
import json,sys
r=[x for x in json.load(sys.stdin)['runtimes'] if x['isAvailable'] and x['platform']=='iOS' and x['version'].split('.')[0]=='$OS']
r.sort(key=lambda x:[int(v) for v in x['version'].split('.')]); print(r[-1]['identifier'])")
DT=$(xcrun simctl list runtimes -j | python3 -c "
import json,sys
r=[x for x in json.load(sys.stdin)['runtimes'] if x['identifier']=='$RT'][0]
print([d['identifier'] for d in r['supportedDeviceTypes'] if 'iPad-Air' in d['identifier']][-1])")
ID=$(xcrun simctl create chk "$DT" "$RT")
xcrun simctl boot $ID; xcrun simctl bootstatus $ID
xcrun simctl install $ID $APP
mkdir -p out
(xcrun simctl launch --console --terminate-running-process $ID com.specialnotebooks.app > out/console.txt 2>&1 &)
# المحاكي البطيء قد يتأخر في بدء البرنامج: ننتظر رقم العملية (حتى 3 دقائق)، ثم نراقب 25 ثانية بعد البدء
for i in $(seq 90); do grep -q "com.specialnotebooks.app: [0-9]" out/console.txt && break; sleep 2; done
grep -q "com.specialnotebooks.app: [0-9]" out/console.txt || echo "::warning::the simulator never started the app"
sleep 25
cat out/console.txt
xcrun simctl io $ID screenshot out/shot.png
ALIVE=$(xcrun simctl spawn $ID launchctl list | grep -c "com.specialnotebooks.app" || true)
xcrun simctl spawn $ID launchctl list | grep specialnotebooks || true
xcrun simctl spawn $ID log show --last 2m --predicate 'process == "Hamish" OR eventMessage CONTAINS "specialnotebooks"' --style compact > out/log.txt 2>&1 || true
sleep 5
cp $DIAG/*Hamish* out/ 2>/dev/null || true
ls -la out
for c in out/*.ips; do echo "::error::crashed: $c"; head -c 1500 "$c"; exit 1; done
test "$ALIVE" -ge 1 || { echo "::error::app is not running"; exit 1; }
# محرك الترجمة الحقيقي (ML Kit): ينزّل حزمة اللغة ويترجم جملتين
(xcrun simctl launch --console --terminate-running-process $ID com.specialnotebooks.app -translateCheck > out/translate.txt 2>&1 &)
for i in $(seq 60); do grep -q "TRANSLATE-CHECK end" out/translate.txt && break; sleep 3; done
grep "TRANSLATE-CHECK" out/translate.txt || echo "::warning::no translation result"
test "$(grep -c "TRANSLATE-CHECK.* ok: ." out/translate.txt)" = 2 || echo "::error::translation engine failed"
xcrun simctl shutdown $ID
