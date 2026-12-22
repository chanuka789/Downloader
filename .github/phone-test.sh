#!/usr/bin/env bash
# Runs inside the emulator job: device tests, then a fresh install of the real (shrunk) release app.
set -uo pipefail
mkdir -p shots
fail=0
./gradlew --no-daemon connectedDebugAndroidTest || fail=1
adb uninstall com.chanuka.fitch >/dev/null 2>&1

APK=app/build/outputs/apk/release/app-x86_64-release.apk
adb logcat -b crash -c
adb install -r "$APK" || exit 1
adb shell pm grant com.chanuka.fitch android.permission.POST_NOTIFICATIONS 2>/dev/null
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
shot() { sleep "${2:-2}"; adb exec-out screencap -p > "shots/$1.png"; }
ui() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml 2>/dev/null; }
tap() { # taps the middle of the element with this text
  local b; b=$(ui | grep -o "text=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]' | tr '[],' '   ')
  [ -n "$b" ] || { echo "not on screen: $1"; return 1; }
  read -r x1 y1 x2 y2 <<< "$b"; adb shell input tap $(((x1+x2)/2)) $(((y1+y2)/2))
}
adb shell am start -W -n com.chanuka.fitch/.MainActivity
ready=0
for _ in $(seq 1 40); do if ui | grep -q "Engine ready"; then ready=1; break; fi; sleep 3; done
shot home
[ $ready = 1 ] || { echo "::error::The engine did not start after a fresh install"; fail=1; }
tap Downloads && shot downloads
adb shell am start -W -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "'https://youtu.be/jNQXAC9IVRw https://www.instagram.com/p/C1/'" -n com.chanuka.fitch/.share.ShareActivity
sleep 3
ui | grep -q "2 links" || { echo "::error::The share popup did not list the links"; fail=1; }
shot several
adb shell input keyevent BACK
adb shell am start -W -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "https://www.youtube.com/watch?v=jNQXAC9IVRw" -n com.chanuka.fitch/.share.ShareActivity
shot youtube 25
if ui | grep -q "Quality"; then tap "Download" >/dev/null || adb shell input swipe 500 1500 500 600; shot youtube2 3; fi
adb logcat -b crash -d > shots/crash.txt
if grep -q "com.chanuka.fitch" shots/crash.txt; then echo "::error::Fitch crashed"; cat shots/crash.txt; fail=1; fi
exit $fail
