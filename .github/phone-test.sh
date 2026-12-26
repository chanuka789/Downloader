#!/usr/bin/env bash
# Runs inside the emulator job: device tests, then a fresh install of the real (shrunk) release app.
set -uo pipefail
mkdir -p shots
fail=0
adb shell settings put global hide_error_dialogs 1
./gradlew --no-daemon connectedDebugAndroidTest || fail=1
adb uninstall com.chanuka.fitch >/dev/null 2>&1

APK=app/build/outputs/apk/release/app-x86_64-release.apk
adb logcat -b crash -c
adb install -r "$APK" || exit 1
adb shell pm grant com.chanuka.fitch android.permission.POST_NOTIFICATIONS 2>/dev/null
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
# The emulator's own apps (its home screen) sometimes freeze and cover the screen with a message.
# Fitch's own crashes and freezes are still found, in the logs below.
adb shell settings put global hide_error_dialogs 1
adb logcat -c
shot() { ui >/dev/null; sleep "${2:-2}"; adb exec-out screencap -p > "shots/$1.png"; }
dump() { adb shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; adb shell cat /sdcard/ui.xml 2>/dev/null; }
# What is on the screen. A "… isn't responding" message about another app (the emulator's home screen) is closed first;
# one about Fitch stays and fails the test.
ui() {
  local x; x=$(dump)
  if grep -q "isn.*t responding" <<< "$x" && ! grep -q "Fitch isn.*t responding" <<< "$x"; then
    local b; b=$(grep -o 'text="Close app"[^>]*bounds="[^"]*"' <<< "$x" | grep -o '\[[0-9]*,[0-9]*\]\[[0-9]*,[0-9]*\]' | tr '[],' '   ')
    read -r x1 y1 x2 y2 <<< "$b"; [ -n "$x1" ] && adb shell input tap $(((x1+x2)/2)) $(((y1+y2)/2)); sleep 2; x=$(dump)
  fi
  echo "$x"
}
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
adb shell input keyevent BACK
# A whole download: share a video file, save it, find it in the gallery.
adb shell am start -W -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "https://raw.githubusercontent.com/${GITHUB_REPOSITORY}/${GITHUB_SHA}/app/src/androidTest/assets/h264.mp4" -n com.chanuka.fitch/.share.ShareActivity
# "Download" appears once the link is read ("Download now" is there before that).
for _ in $(seq 1 45); do ui | grep -q 'text="Download"' && break; sleep 2; done
shot ready 1
tap Download || { echo "::error::The link was not read"; fail=1; }
sleep 5
adb shell am start -W -n com.chanuka.fitch/.MainActivity
tap Downloads
for _ in $(seq 1 30); do ui | grep -q "Done 1" && break; sleep 2; done
shot gallery 3
ui | grep -q "Done 1" || { echo "::error::The shared video was not saved"; fail=1; b=$(ui | grep -o 'text="Running[^"]*"' | sed 's/text="//;s/"$//'); tap "$b"; shot notsaved; }
ui | grep -q "M4A" && { echo "::error::A video was saved as sound"; fail=1; }
adb shell am start -W -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "https://www.youtube.com/watch?v=jNQXAC9IVRw" -n com.chanuka.fitch/.share.ShareActivity
shot youtube 25
if ui | grep -q "Quality"; then tap "Download" >/dev/null || adb shell input swipe 500 1500 500 600; shot youtube2 3; fi
# A real Facebook share link. Facebook may ask GitHub's computers to sign in, so this one only reports.
adb shell input keyevent BACK
adb shell am start -W -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "https://www.facebook.com/share/v/1Z2MX1HGLn/" -n com.chanuka.fitch/.share.ShareActivity
for _ in $(seq 1 20); do ui | grep -qE 'text="(Download|Download · [^"]*|Try again|Sign in)"' && break; sleep 2; done
shot facebook 1
x=$(ui)
b=$(grep -oE 'text="Download( · [^"]*)?"' <<< "$x" | head -1 | sed 's/text="//;s/"$//')
if [ -n "$b" ]; then
  echo "facebook button: $b"
  adb shell input swipe 500 1500 500 300; sleep 1  # the button is below a long list of choices
  echo "facebook qualities: $(grep -oE 'text="([0-9]+p|HD file)"' <<< "$x" | sort -u | tr '\n' ' ')"
  tap "$b"; sleep 4
  # The popup closes by itself when done, so the list is watched instead.
  adb shell am start -W -n com.chanuka.fitch/.MainActivity >/dev/null; tap Downloads
  for _ in $(seq 1 60); do ui | grep -qE 'text="(Done 2|Failed 1)"' && break; sleep 3; done
  shot facebook-saved 2
  echo "facebook result: $(ui | grep -oE 'text="(Done|Failed|Running) [0-9]+"' | tr '\n' ' ')"
  # What was saved: a joined file must hold both a picture and a sound track.
  f=$(adb shell 'ls /sdcard/Download/Fitch/Facebook/* 2>/dev/null' | tr -d '\r' | head -1)
  [ -n "$f" ] && adb exec-out "cat '$f'" > shots/facebook.media && (ffprobe -v error -show_entries stream=codec_type,codec_name,width,height,duration -show_entries format=duration,size -of compact shots/facebook.media || file shots/facebook.media); rm -f shots/facebook.media
  adb shell 'ls -la /sdcard/Download/Fitch/Facebook' 2>/dev/null
else echo "facebook: $(grep -oE 'text="[^"]{12,}"' <<< "$x" | tail -4 | tr '\n' ' ')"; fi
adb logcat -b crash -d > shots/crash.txt
adb logcat -d | grep "ANR in com.chanuka.fitch" >> shots/crash.txt
if grep -q "com.chanuka.fitch" shots/crash.txt; then echo "::error::Fitch crashed"; cat shots/crash.txt; fail=1; fi
exit $fail
