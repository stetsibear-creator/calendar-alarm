#!/bin/bash
# Runs the alarm core on a virtual phone and tries to break it. Writes out/results.txt.
. ci/common.sh

adb root > /dev/null; sleep 2; adb wait-for-device
adb shell getprop ro.build.version.release_or_codename | tee $OUT/android.txt

# --- calendar-only build 5 -> released build -> this build, with real data in it
D=/data/user/0/$PKG; DE=/data/user_de/0/$PKG
addcal() { adb shell "content insert --uri 'content://com.android.calendar/calendars?caller_is_syncadapter=true&account_name=$1&account_type=LOCAL' --bind account_name:s:$1 --bind account_type:s:LOCAL --bind name:s:$1 --bind calendar_displayName:s:$1 --bind calendar_access_level:i:700 --bind ownerAccount:s:$1 --bind visible:i:1 --bind sync_events:i:1"
  adb shell content query --uri content://com.android.calendar/calendars --projection _id:account_name | tr -d '\r' | grep "account_name=$1" | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | head -1; }
addevent() { adb shell "content insert --uri content://com.android.calendar/events --bind calendar_id:i:$1 --bind title:s:$2 --bind dtstart:l:$3 --bind dtend:l:$(($3+600000)) --bind eventTimezone:s:UTC"; }
savedids() { adb shell cat $DE/shared_prefs/alarms.xml | tr -d '\r' | grep -oE '&quot;id&quot;:&quot;[^&]*' | sort; }
saved() { adb shell cat $DE/shared_prefs/$1.xml | tr -d '\r'; }
handed() { adb shell dumpsys alarm | tr -d '\r' | grep -E "RTC_WAKEUP.*$PKG" | wc -l; }

adb install -r old5.apk > /dev/null
adb shell pm grant $PKG android.permission.READ_CALENDAR
MINE=$(addcal mine); OTHER=$(addcal other)
S=$(( ($(adb shell date +%s | tr -d '\r') + 6*3600) * 1000 ))
addevent $MINE hookup $S; addevent $OTHER notmine $S
adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 4; adb shell am force-stop $PKG
adb shell "cat > $D/shared_prefs/settings.xml" <<XML
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
<boolean name="calendarsChosen" value="true" />
<set name="calendarIds"><string>$MINE</string></set>
<int name="snoozeMinutes" value="7" />
<int name="allDayMinutes" value="555" />
<string name="soundKey">gentle_pulse</string>
</map>
XML
adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 5
echo "build 5: calendars $MINE $OTHER, alarms with Android: $(handed)" | tee -a $R
check "build 5 has the calendar alarm set" '[ $(handed) -ge 1 ]'
adb shell input keyevent HOME

adb install -r released.apk | tail -1; sleep 12
adb shell dumpsys package $PKG | grep -m1 versionCode | tee -a $R
check "update from build 5, app not opened: calendar alarm still there" 'saved alarms | grep -q hookup && [ $(handed) -ge 1 ]'
check "only the ticked calendar rings" '! saved alarms | grep -q notmine'
kept() { saved settings | grep -A1 'name="calendarIds"' | grep -q "<string>$MINE</string>" && saved settings | grep -q 'snoozeMinutes" value="7"' && saved settings | grep -q 'allDayMinutes" value="555"' && saved settings | grep -q '>gentle_pulse<'; }
check "ticked calendar, snooze, all-day time and sound were kept" 'kept && ! adb shell ls $D/shared_prefs/settings.xml > /dev/null 2>&1'
check "calendar permission was kept" 'adb shell dumpsys package $PKG | grep "READ_CALENDAR: granted=true"'
tab Tonight
adb shell input swipe 500 1800 500 700 300; sleep 1
for _ in 1 2 3; do taptwice "Set these [0-9]+ alarms" && break; adb shell input swipe 500 1500 500 900 300; sleep 1; done; sleep 4; savedids > $OUT/before.txt; adb shell input keyevent HOME
check "a night of alarms is set in the released build" '[ $(wc -l < $OUT/before.txt) -ge 5 ]'

adb install -r app/build/outputs/apk/ci/app-ci.apk | tee $OUT/install.txt; sleep 12
savedids > $OUT/after.txt
check "update to this build, app not opened: every saved alarm is identical" 'diff $OUT/before.txt $OUT/after.txt'
check "and all of them are handed to Android again" '[ $(handed) -ge $(wc -l < $OUT/after.txt) ]'
check "calendar and settings still kept" 'kept && saved alarms | grep -q hookup'
adb shell am start -W -n $PKG/.MainActivity > /dev/null; sleep 4
ci --es do add --es id keepme --ei s 7200 --ei repeat 1; sleep 2; savedids > $OUT/before.txt; adb shell input keyevent HOME
adb install -r app/build/outputs/apk/ci/app-ci.apk > /dev/null; sleep 12; savedids > $OUT/after.txt
check "a repeating reminder survives an update too" 'grep -q keepme $OUT/after.txt && diff $OUT/before.txt $OUT/after.txt'

# --- the red banner: one problem at a time, and its Fix button
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb shell appops set $PKG USE_FULL_SCREEN_INTENT allow
adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell dumpsys deviceidle whitelist +$PKG > /dev/null
front() { adb shell dumpsys window | tr -d '\r' | grep -m1 mCurrentFocus; }
tab Tonight; shot main
check "no red banner when everything is fine" '! dump | grep -q "Alarms may not work right"'
banner() { # name, text shown
  for t in Tonight Alarms Calendar Settings; do tab $t; dump | grep -q "text=\"$2" || { echo "missing on $t" >> $R; return 1; }; done
  tab Tonight; [ $1 = battery ] && shot banner_one
  tap Fix || return 1
  sleep 4; echo "      $1 -> $(front)" | tee -a $R; shot fix_$1
  ! front | grep -q "$PKG/$PKG.MainActivity"
}
back() { adb shell input keyevent BACK; sleep 1; adb shell input keyevent HOME; sleep 1; }
adb shell dumpsys deviceidle whitelist -$PKG > /dev/null
check "banner and Fix: battery" 'banner battery "Battery saving can stop alarms"'; back
adb shell dumpsys deviceidle whitelist +$PKG > /dev/null
adb shell appops set $PKG USE_FULL_SCREEN_INTENT deny
check "banner and Fix: full screen" 'banner fullscreen "Full-screen alarms are off"'
adb shell appops set $PKG USE_FULL_SCREEN_INTENT allow; adb shell input keyevent BACK; sleep 4
check "banner goes away by itself after fixing" 'front | grep -q MainActivity && ! dump | grep -q "Alarms may not work right"'; back
adb shell cmd notification set_dnd none
check "banner and Fix: Do Not Disturb" 'banner dnd "Do Not Disturb is silencing alarms"'; back
adb shell cmd notification set_dnd off
ci --es do sync --ez on false; sleep 2
check "banner and Fix: account sync" 'banner sync "Account sync is off"'; back
ci --es do sync --ez on true; sleep 2
adb shell pm revoke $PKG android.permission.POST_NOTIFICATIONS
check "banner and Fix: notifications" 'banner notifications "Notifications are off"'; back
adb shell pm revoke $PKG android.permission.READ_CALENDAR
adb shell dumpsys deviceidle whitelist -$PKG > /dev/null; adb shell appops set $PKG USE_FULL_SCREEN_INTENT deny
tab Tonight; shot banner_many
adb shell pm grant $PKG android.permission.POST_NOTIFICATIONS
adb shell dumpsys deviceidle whitelist +$PKG > /dev/null; adb shell appops set $PKG USE_FULL_SCREEN_INTENT allow
check "calendar access off does not delete the calendar alarm" 'saved alarms | grep -q hookup'
check "banner and Fix: calendar access" 'banner calendar "Calendar access is off"'; back
adb shell pm grant $PKG android.permission.READ_CALENDAR

adb shell "content delete --uri content://com.android.calendar/events --where \"title='hookup' or title='notmine'\""
ci --es do still; tab Tonight; ci --es do clear; ci --es do notomorrow; sleep 3
check "the app is named Clock" '"$(ls $ANDROID_HOME/build-tools/*/aapt | tail -1)" dump badging app/build/outputs/apk/ci/app-ci.apk | grep -q "^application-label:.Clock.$"'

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

sleep 6; shot plain_screen
check "after a crash with the alarm screen up, a plain screen with Dismiss" 'dump | grep -q "text=\"Dismiss\""'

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
ci --es do dismiss; ci --es do health; sleep 2
check "no false warning for a normal Do Not Disturb" 'alog | grep "CI HEALTH" | tail -1 | grep -vq DND'
adb shell cmd notification set_dnd none; sleep 1; ci --es do health; sleep 2
check "warns when Do Not Disturb would silence alarms" 'alog | grep "CI HEALTH" | tail -1 | grep -q DND'
adb shell cmd notification set_dnd off; sleep 2

# --- a second alarm starts just as Dismiss is tapped for the first
ci --es do add --es id early --ei s 5; ci --es do add --es id late --ei s 7 --es puzzle math
waitlog "RANG: late" 20
ci --es do dismiss --ez cheat true --es only early
check "turning off one alarm leaves one that just started ringing" 'waitlog "DISMISSED: early" 5 && sleep 2 && sounding && ! alog | grep -q "DISMISSED: late"'
ci --es do dismiss --ez cheat true; sleep 2

# --- calendar event
adb shell "content insert --uri 'content://com.android.calendar/calendars?caller_is_syncadapter=true&account_name=ci@example.com&account_type=com.google' --bind account_name:s:ci@example.com --bind account_type:s:com.google --bind name:s:ci --bind calendar_displayName:s:ci@example.com --bind calendar_access_level:i:700 --bind ownerAccount:s:ci@example.com --bind visible:i:1 --bind sync_events:i:1"
CAL=$(adb shell content query --uri content://com.android.calendar/calendars --projection _id:account_name | grep ci@example.com | sed -n 's/.*_id=\([0-9]*\).*/\1/p' | head -1)
S=$(( ($(adb shell date +%s | tr -d '\r') + 75) * 1000 ))
adb shell "content insert --uri content://com.android.calendar/events --bind calendar_id:i:$CAL --bind title:s:calevent --bind dtstart:l:$S --bind dtend:l:$((S+600000)) --bind eventTimezone:s:UTC"
check "new calendar event rings by itself, app closed" 'waitlog "RANG: calevent (on time)" 88 && waitsound 10'
ci --es do refresh; waitlog "CI LIST END" 10; alog | grep "CI LIST" > $OUT/list.txt
ci --es do dismiss; sleep 2

# --- puzzle alarm cannot be turned off without solving it
adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard; sleep 1
ci --es do add --es id mathp --ei s 5 --es puzzle math
check "puzzle alarm rings" 'waitlog "RANG: mathp" 20 && waitsound 10'
ci --es do dismiss
check "a plain Dismiss is refused for a puzzle alarm" 'waitlog "Not turned off" 5 && sounding'
# phone in use: with "Appear on top" allowed the alarm screen comes up by itself
check "phone in use: the alarm screen comes up by itself" 'for i in 1 2 3 4 5 6; do dump | grep -q "Dismiss: Math" && break; sleep 1; done; dump | grep -q "Dismiss: Math"'
shot in_use
check "solving the math puzzle on screen turns it off" 'solvemath && waitlog "DISMISSED: mathp" 8 && silent'
shot after_puzzle

# power button while the banner is up
adb shell input keyevent HOME; sleep 1
ci --es do add --es id power --ei s 5 --es puzzle math; waitlog "RANG: power" 20; sleep 4
adb shell input keyevent POWER; sleep 6; shot power_button
check "power button does not stop a ringing alarm" 'sounding'
adb shell input keyevent WAKEUP; adb shell input keyevent HOME; sleep 2; tab Tonight
check "opening the app while an alarm rings shows the alarm screen" 'dump | grep -q "Dismiss: Math"'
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

