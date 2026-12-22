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

# --- locked phone, deep sleep, volume turned right down
MAX=$(maxvol); setvol 1; V0=$(vol)
adb shell input keyevent HOME
adb shell dumpsys battery unplug > /dev/null
adb shell input keyevent SLEEP; sleep 2
adb shell dumpsys deviceidle force-idle | tee $OUT/idle.txt
ci --es do add --es id doze --ei s 40
adb shell dumpsys deviceidle get deep | tee -a $OUT/idle.txt
# Older versions wake up as soon as a near alarm is set, so only the moment before it counts.
check "test phone was in deep sleep when the alarm was set" 'grep -q "Now forced in to deep idle" $OUT/idle.txt'
check "rings on time in deep sleep" 'waitlog "RANG: doze (on time)" 75'
check "sound is really playing" 'waitsound 15'
sleep 2
check "phone volume raised from $V0 to the top ($MAX)" '[ "$(vol)" = "$MAX" ]'
check "alarm screen opened over the locked phone" 'adb shell dumpsys activity activities | grep -E "ResumedActivity" | grep -q AlarmActivity'
shot ringing
adb shell input keyevent VOLUME_DOWN; adb shell input keyevent VOLUME_DOWN; adb shell input keyevent BACK; sleep 3
check "volume keys and Back do not quiet or hide it" '[ "$(vol)" = "$MAX" ] && adb shell dumpsys activity activities | grep -E "ResumedActivity" | grep -q AlarmActivity'
adb shell dumpsys audio | grep -i hardening | grep $PKG > $OUT/hardening.txt
check "Android did not mute the alarm sound" 'audible && ! grep -v "would be" $OUT/hardening.txt | grep -q .'
adb shell dumpsys deviceidle unforce > /dev/null; adb shell dumpsys battery reset > /dev/null

# --- kill the app in the middle of ringing
adb shell kill -9 $(pid); sleep 1
check "app killed while ringing: rings again by itself" 'waitlog "RESTARTED ringing" 75 && waitsound 15'
N=$(alog | grep -c "RESTARTED ringing")
ci --es do crash; sleep 1
check "app crashed while ringing: rings again by itself" 'for i in $(seq 75); do [ $(alog | grep -c "RESTARTED ringing") -gt $N ] && break; sleep 1; done; [ $(alog | grep -c "RESTARTED ringing") -gt $N ] && waitsound 15'

# --- snooze, dismiss
ci --es do snooze
check "snooze goes quiet" 'waitlog "SNOOZED 1 min: doze" 5 && silent'
check "volume put back after ringing" 'sleep 1; [ "$(vol)" = "$V0" ]'
check "rings again after the snooze" 'for i in $(seq 80); do [ $(alog | grep -c "RANG: doze") -ge 2 ] && break; sleep 1; done; [ $(alog | grep -c "RANG: doze") -ge 2 ] && waitsound 10'
ci --es do dismiss
check "dismiss stops it" 'waitlog "DISMISSED: doze" 5 && silent'
sleep 65
check "stays off after dismiss" '! sounding && [ $(alog | grep -c "RANG: doze") = 2 ]'

# --- broken sound file
ci --es do badsound; ci --es do add --es id badsound --ei s 5
check "broken sound file: another sound plays" 'waitlog "RANG: badsound" 20 && waitsound 10'
ci --es do dismiss; ci --es do goodsound; sleep 2

# --- the real alarm never arrives, only the backup is left
ci --es do addlost --es id lost --ei s 10
check "real alarm lost: the backup rings it" 'waitlog "BACKUP used, first try did not ring: lost" 60 && waitlog "RANG: lost" 10 && waitsound 10'
ci --es do dismiss; sleep 2

# --- Do Not Disturb on
adb shell cmd notification set_dnd priority; ci --es do add --es id dnd --ei s 5
check "rings with Do Not Disturb on" 'waitlog "RANG: dnd (on time)" 20 && waitsound 10 && audible'
ci --es do dismiss; adb shell cmd notification set_dnd off; sleep 2

# --- calendar event
adb shell "content insert --uri 'content://com.android.calendar/calendars?caller_is_syncadapter=true&account_name=ci@example.com&account_type=com.google' --bind account_name:s:ci@example.com --bind account_type:s:com.google --bind name:s:ci --bind calendar_displayName:s:ci@example.com --bind calendar_access_level:i:700 --bind ownerAccount:s:ci@example.com --bind visible:i:1 --bind sync_events:i:1"
CAL=$(adb shell content query --uri content://com.android.calendar/calendars --projection _id:account_name | grep ci@example.com | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | head -1)
S=$(( ($(adb shell date +%s | tr -d '\r') + 75) * 1000 ))
adb shell "content insert --uri content://com.android.calendar/events --bind calendar_id:i:$CAL --bind title:s:calevent --bind dtstart:l:$S --bind dtend:l:$((S+600000)) --bind eventTimezone:s:UTC"
check "new calendar event rings by itself, app closed" 'waitlog "RANG: calevent (on time)" 88 && waitsound 10'
ci --es do refresh; waitlog "CI LIST END" 10; alog | grep "CI LIST" > $OUT/list.txt
ci --es do dismiss; sleep 2

# --- phone restarts and stays locked; alarm is due while locked
adb shell locksettings set-pin 1234 > /dev/null
ci --es do add --es id lockedboot --ei s 200
T0=$(date +%s); sleep 2; adb reboot; sleep 5; waitboot
adb shell dumpsys user | grep -m1 'State:' | tee $OUT/userstate.txt
check "test phone really is locked after the restart" 'grep -q RUNNING_LOCKED $OUT/userstate.txt'
check "alarms set again after a restart, before unlocking" 'waitlog "Phone restarted" 60'
LEFT=$(( 200 - ($(date +%s) - T0) )); [ $LEFT -gt 0 ] && sleep $LEFT
check "rings on a restarted phone that was never unlocked" 'waitlog "RANG: lockedboot" 30 && waitsound 15'
sleep 2; shot lockedboot
ci --es do dismiss; sleep 3

# --- alarm time passes while the phone is off
ci --es do add --es id whileoff --ei s 12
sleep 2; adb reboot; sleep 5; waitboot
check "time passed while off: rings late once back on" 'waitlog "RANG: whileoff" 80 && waitsound 15'
ci --es do dismiss
adb shell locksettings clear --old 1234 > /dev/null

alog > $OUT/alarm_log.txt
adb logcat -d -t 3000 | grep -E "AlarmCore|AndroidRuntime|AudioHardening|ForegroundService" > $OUT/logcat.txt
echo "FAILED CHECKS: $FAILS" | tee -a $R
exit 0
