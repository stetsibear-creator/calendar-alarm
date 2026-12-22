#!/bin/bash
# Runs the alarm core on a virtual phone and tries to break it. Writes out/results.txt.
PKG=com.fatherman.calendaralarm
OUT=out; mkdir -p $OUT; R=$OUT/results.txt; : > $R
FAILS=0
pass() { echo "PASS  $1" | tee -a $R; }
fail() { echo "FAIL  $1" | tee -a $R; FAILS=$((FAILS+1)); }
check() { if eval "$2"; then pass "$1"; else fail "$1"; fi; }
ci() { adb shell am broadcast --receiver-foreground -n $PKG/.CiReceiver "$@" > /dev/null; }
alog() { adb shell cat /data/user_de/0/$PKG/files/alarm_log.txt 2>/dev/null | tr -d '\r'; }
# waits up to $2 seconds for text $1 to show up in the alarm log
waitlog() { for _ in $(seq 1 "$2"); do alog | grep -qF "$1" && return 0; sleep 1; done; return 1; }
vol() { adb shell cmd media_session volume --stream 4 --get | tr -d '\r' | sed -n 's/.*volume is \([0-9]*\) in range.*/\1/p'; }
setvol() { adb shell cmd media_session volume --stream 4 --set "$1" > /dev/null; }
maxvol() { adb shell cmd media_session volume --stream 4 --get | tr -d '\r' | sed -n 's/.*\.\.\([0-9]*\)\].*/\1/p'; }
sounding() { adb shell dumpsys audio | tr -d '\r' | grep 'AudioPlaybackConfiguration' | grep 'USAGE_ALARM' | grep -q 'state:started'; }
# started AND not silenced by Android
audible() { adb shell dumpsys audio | tr -d '\r' | grep 'AudioPlaybackConfiguration' | grep 'USAGE_ALARM' | grep 'state:started' | tee -a $OUT/players.txt | grep -qvE 'mutedState:.*(op|Op|master|stream|volume|vol|Shaper|port)' ; }
waitsound() { for _ in $(seq 1 "$1"); do sounding && return 0; sleep 1; done; return 1; }
silent() { for _ in 1 2 3 4 5; do sounding || return 0; sleep 1; done; return 1; }
pid() { adb shell pidof $PKG | tr -d '\r'; }
shot() { adb exec-out screencap -p > "$OUT/$1.png"; }
waitboot() {
  adb wait-for-device
  for _ in $(seq 1 85); do [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ] && break; sleep 1; done
  adb root > /dev/null; sleep 2; adb wait-for-device
}

# ---------- screen reading ----------
dump() { adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1; adb shell cat /sdcard/ui.xml | tr '>' '\n'; }
# taps the first on-screen item whose text matches the regex $1
tap() {
  local xy=$(dump | grep -E "text=\"$1\"" | head -1 | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p')
  [ -n "$xy" ] || return 1
  set -- $xy
  adb shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 ))
}
solvemath() {
  local q a i ch
  for round in 1 2 3; do
    q=$(dump | grep -oE 'text="[0-9]+ x [0-9]+ \+ [0-9]+ = \?"' | head -1 | grep -oE '[0-9]+' | tr '\n' ' ')
    [ -n "$q" ] || return 1
    set -- $q; a=$(( $1*$2+$3 ))
    local page=$(dump)
    for (( i=0; i<${#a}; i++ )); do taptext "$page" "${a:$i:1}"; done
    taptext "$page" OK
    sleep 1
  done
}
taptext() {
  local xy=$(echo "$1" | grep -F "text=\"$2\"" | head -1 | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p')
  [ -n "$xy" ] || return 1
  set -- $xy
  adb shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 ))
}
tab() { adb shell am start -W -f 0x10008000 -n $PKG/.MainActivity --es tab "$1" > /dev/null; sleep 3; }
have() { ci --es do list; sleep 3; alog | grep "CI HAVE" ; }

adb root > /dev/null; sleep 2; adb wait-for-device
adb shell getprop ro.build.version.release_or_codename | tee $OUT/android.txt

# --- update from the build that is on the phone now
if [ -f build5.apk ]; then
  adb install -r build5.apk > /dev/null
  adb shell pm grant $PKG android.permission.READ_CALENDAR
  adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 5
  adb shell "ls /data/user/0/$PKG/shared_prefs/settings.xml" > /dev/null 2>&1 || echo "note: old settings file not found" | tee -a $R
fi
adb install -r app/build/outputs/apk/ci/app-ci.apk | tee $OUT/install.txt
adb shell pm grant $PKG android.permission.READ_CALENDAR
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb shell appops set $PKG USE_FULL_SCREEN_INTENT allow
adb shell dumpsys deviceidle whitelist +$PKG > /dev/null
adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 5
check "old settings moved over after the update" 'adb shell ls /data/user_de/0/$PKG/shared_prefs/ | grep -q settings.xml && ! adb shell ls /data/user/0/$PKG/shared_prefs/settings.xml > /dev/null 2>&1'
shot main


adb logcat -G 16M
for n in 1 2 3 4 5 6 7 8; do
  adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard; adb shell input keyevent HOME; sleep 2
  adb logcat -c
  ci --es do add --es id d$n --ei s 3
  waitlog "RANG: d$n" 20; sleep 3
  if [ $((n%2)) = 1 ]; then ci --es do snooze; waitlog "SNOOZED 1 min: d$n" 5; else ci --es do snooze; waitlog "SNOOZED 1 min: d$n" 5; sleep 3; fi
  adb shell input keyevent SLEEP; sleep 12
  W=$(adb shell dumpsys power | grep -m1 'mWakefulness=' | tr -d '\r')
  echo "round $n ($([ $((n%2)) = 1 ] && echo fast || echo slow)) $W" | tee -a $R
  adb logcat -d | grep -E "PowerManagerService|START u|AlarmCore|FullScreen|WindowManager.*(leep|ake)" | tail -40 > $OUT/diag$n.txt
  waitlog "zzz" 45; ci --es do dismiss; sleep 2
done
alog > $OUT/alarm_log.txt
adb logcat -d -t 3000 | grep -E "AlarmCore|AndroidRuntime|AudioHardening|ForegroundService" > $OUT/logcat.txt
echo "FAILED CHECKS: $FAILS" | tee -a $R
exit 0
