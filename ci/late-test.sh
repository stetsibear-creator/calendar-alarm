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
# power button while the banner is up
adb shell input keyevent HOME; sleep 1
ci --es do add --es id power --ei s 5 --es puzzle math; waitlog "RANG: power" 20; sleep 4
adb shell input keyevent POWER; sleep 6; shot power_button
check "power button does not stop a ringing alarm" 'sounding'
adb shell input keyevent WAKEUP; adb shell input keyevent HOME; sleep 2; tab Tonight
check "opening the app while an alarm rings shows the alarm screen" 'dump | grep -q "Dismiss: Math"'
ci --es do dismiss --ez cheat true; silent; sleep 3

# --- a second alarm while the first still rings on a phone that was put to sleep
ci --es do set --es id first --ei s 5; waitlog "RANG: first" 20; sleep 5
adb shell input keyevent SLEEP; sleep 5
check "put to sleep: the first goes on ringing" 'sounding'
ci --es do set --es id second --ei s 5; waitlog "RANG: second" 20; sleep 10
check "the second one lights the dark screen again" 'adb shell dumpsys power | grep -q "mWakefulness=Awake" && dump | grep -q "first + second"'
shot second_dark; adb shell dumpsys power | grep -m1 mWakefulness= | tee -a $R
ci --es do dismiss --ez cheat true; silent; sleep 3

# the rest ring with the screen off, as at night
# (a banner that is still closing would light the screen again, so give it time to go)
ci --es do sentence; dark; ci --es do add --es id typep --ei s 5 --es puzzle type
waitlog "RANG: typep" 20; sleep 4; tap "Dismiss: Type reminders"; sleep 3; shot puzzle_type
for w in feet%s on%s the%s floor%s lights%s on; do adb shell input text $w; sleep 3; done; sleep 2; shot puzzle_typed; dump > $OUT/typed_ui.txt
check "it is quiet while typing" 'waitlog "QUIET 15 s" 3'
tap "Dismiss"
check "typing the sentence turns it off" 'waitlog "DISMISSED: typep" 10 && silent'

for p in memory tiles; do
  dark
  ci --es do add --es id ${p}p --ei s 5 --es puzzle $p
  waitlog "RANG: ${p}p" 20; sleep 3; tap "Dismiss: .*"; sleep 1; shot puzzle_$p
  check "$p puzzle shows on the alarm screen" 'dump | grep -qE "Round 1 of 3|Put 1 to 8"'
  ci --es do dismiss --ez cheat true; silent; sleep 1
done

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

# --- a repeating reminder sets the next one as soon as it rings
ci --es do add --es id daily --ei s 5 --ei repeat 1
waitlog "RANG: daily" 20; ci --es do dismiss; sleep 3
check "daily reminder has tomorrow's alarm waiting" 'have | grep -E "daily \| +\| daily@" | grep -qE "\| 23 on$"'

# --- time zone change: the clock time stays, so the wait grows by 2 hours
daily() { have | grep "| daily@" | tail -1 | sed 's/.*| //; s/ .*//'; }
Z=$(adb shell getprop persist.sys.timezone | tr -d '\r'); H1=$(daily)
adb shell cmd alarm set-timezone Etc/GMT+2 > /dev/null; sleep 4; H2=$(daily)
echo "zone was '$Z', hours before $H1, after $H2" | tee -a $R
check "reminder keeps its clock time in a new time zone" 'waitlog "Time zone changed to Etc/GMT+2" 5 && [ "$Z" = GMT -o "$Z" = UTC -o "$Z" = Etc/UTC ] && [ $H2 = $((H1+2)) ]'
adb shell cmd alarm set-timezone "${Z:-GMT}" > /dev/null; sleep 4
check "and moves back with the phone" '[ "$(daily)" = "$H1" ]'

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


# --- "Set alarm reminder" keeps asking until answered
ci --es do clear; sleep 2; dark; ci --es do ask --ei s 5
check "tomorrow question rings" 'waitlog "RANG: Set tomorrow" 20 && waitsound 10'
adb shell input keyevent WAKEUP; sleep 3; shot ask_screen
check "it can be put off" 'tap "Ask me again in 1 min" && waitlog "DISMISSED: Set tomorrow" 8 && silent'
adb shell input keyevent HOME
check "and asks again by itself" 'for i in $(seq 90); do [ $(alog | grep -c "RANG: Set tomorrow") -ge 2 ] && break; sleep 1; done; [ $(alog | grep -c "RANG: Set tomorrow") -ge 2 ] && waitsound 10'
adb shell input keyevent WAKEUP; sleep 3
# "No wake-up alarm" left the ringing screen in v 17.0; "Set alarm" puts it off and opens the generator.
check "Set alarm puts it off" 'tap "Set alarm" && waitlog "DISMISSED: Set tomorrow" 8 && silent && sleep 2 && have | grep -q "nag:"'
adb shell input keyevent HOME; sleep 1
adb logcat -d | grep -A30 "FATAL EXCEPTION" > $OUT/fatal.txt
echo "crashes: $(grep -c 'FATAL EXCEPTION' $OUT/fatal.txt), of them on purpose: $(grep -c 'CI crash' $OUT/fatal.txt)" | tee -a $R; grep -E "Exception|at com.fatherman" $OUT/fatal.txt | head -20
check "the app did not crash" '[ $(grep -c "FATAL EXCEPTION" $OUT/fatal.txt) = $(grep -c "java.lang.IllegalStateException: CI crash" $OUT/fatal.txt) ]'
echo "FAILED CHECKS IN LATE TEST: $FAILS" | tee -a $R
exit 0
