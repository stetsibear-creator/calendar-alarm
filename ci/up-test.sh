#!/bin/bash
# Runs the alarm core on a virtual phone and tries to break it. Writes out/results.txt.
. ci/common.sh

adb root > /dev/null; sleep 2; adb wait-for-device
adb shell getprop ro.build.version.release_or_codename | tee $OUT/android.txt

adb install -r app/build/outputs/apk/ci/app-ci.apk | tail -1
for p in READ_CALENDAR POST_NOTIFICATIONS; do adb shell pm grant $PKG android.permission.$p; done
adb shell appops set $PKG USE_FULL_SCREEN_INTENT allow; adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell dumpsys deviceidle whitelist +$PKG > /dev/null
ci --es do still; tab Tonight; ci --es do clear; ci --es do notomorrow; sleep 3
# --- "Are you up?" on one of his own alarms: asks, rings again unanswered, ends with "I'm up"
dark
ci --es do set --es id upme --ei s 5 --ei up 1; waitlog "RANG: upme" 20; sleep 3
ci --es do dismiss; check "it is off first" 'waitlog "DISMISSED: upme" 8 && silent'
check "Are you up? is asked after a minute" 'waitlog "ASKED: Are you up?" 90'
sleep 4; shot are_you_up; check "the question fills the screen, also over the app itself" 'dump | grep -q "I.m up"'
check "without an answer it rings again" 'for i in $(seq 230); do [ $(alog | grep -c "RANG: upme") -ge 2 ] && break; sleep 1; done; [ $(alog | grep -c "RANG: upme") -ge 2 ] && waitsound 10'
ci --es do dismiss; sleep 1; silent
check "and asks again" 'for i in $(seq 90); do [ $(alog | grep -c "ASKED: Are you up?") -ge 2 ] && break; sleep 1; done; [ $(alog | grep -c "ASKED: Are you up?") -ge 2 ]'
sleep 4; check "I'm up ends it" '{ sleep 1; tap "I.m up"; } && waitlog "ANSWERED: I" 8 && ! have | grep "upme" | grep -q " on$"'
adb shell input keyevent HOME; sleep 1

# --- a whole planned morning
ci --es do plan
check "planner set the morning" 'waitlog "CI PLAN 8" 5'
check "first wake-up alarm rings" 'waitlog "RANG: Wake-up warning 1/2 (on time)" 60 && waitsound 10'
sleep 2; shot wake_early
ci --es do dismiss
check "second wake-up alarm rings" 'waitlog "RANG: Wake-up warning 2/2 (on time)" 90'
ci --es do snooze; waitlog "SNOOZED 1 min: Wake-up warning" 5
dark
# record what the screen was doing just before and after it rang
state() { echo "== $1"; adb shell dumpsys power | grep -m1 'mWakefulness='; adb shell dumpsys window | grep -E 'mCurrentFocus|KeyguardShowing|mDreamingLockscreen' | head -4; }
sleep 30; state before >> $OUT/wake_state.txt
check "last wake-up alarm rings" 'waitlog "RANG: WAKE UP NOW" 90 && waitsound 10'
sleep 3; state after >> $OUT/wake_state.txt; shot wake_final
adb shell dumpsys notification --noredact | grep -iE "fullscreen|flags=|pkg=com.fatherman" | head -12 >> $OUT/wake_state.txt
check "last wake-up alarm fills the dark screen" 'dump | grep -q "Dismiss: Math"'
ci --es do snooze; sleep 3
check "no snooze on the last wake-up alarm" '! alog | grep -q "SNOOZED 1 min: WAKE UP NOW" && sounding'
check "solving turns the last alarm off" '(solvemath || solvemath) && waitlog "DISMISSED: WAKE UP NOW" 8 && silent'
check "snoozed early alarm is dropped after the last one" '! have | grep "| wake |" | grep -q " on$"'
check "heads-up before leaving is a notification" 'waitlog "NOTIFIED: Heads-up before leaving" 100 && ! dump | grep -q "text=\"Dismiss"'
check "leave alarm is waiting" 'have | grep "| leave |" | grep -q " on$"'


adb logcat -d | grep -A30 "FATAL EXCEPTION" > $OUT/fatal.txt
check "the app did not crash" '[ ! -s $OUT/fatal.txt ]'
alog > $OUT/alarm_log.txt
echo "FAILED CHECKS IN UP TEST: $FAILS" | tee -a $R
