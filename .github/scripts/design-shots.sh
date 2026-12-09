#!/usr/bin/env bash
# يلتقط لقطات المحرر على محاكي لوحي أفقي (1280×800dp) ويسحبها إلى app/build/design-shots.
set -u
OUT=app/build/design-shots
mkdir -p "$OUT"
adb shell settings put global sysui_demo_allowed 1
demo() { adb shell am broadcast -a com.android.systemui.demo -e command "$@" >/dev/null; }
demo enter
demo clock -e hhmm 0930
demo battery -e level 100 -e plugged false
demo network -e wifi show -e level 4
demo notifications -e visible false
adb shell wm size
adb shell wm density
./gradlew --no-daemon connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.hamishnotes.app.DesignScreenshotsTest \
  -Pandroid.testInstrumentationRunnerArguments.designShots=true \
  -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true
status=$?
adb pull /sdcard/Android/data/com.hamishnotes.hamish2/files/test-reports/design/. "$OUT/" || true
adb logcat -d -s AndroidRuntime:E TestRunner:V > "$OUT/logcat.txt" || true
exit $status
