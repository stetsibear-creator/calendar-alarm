#!/bin/bash
# Every kind of alarm with its own settings on a virtual phone, then the moving parts of the app, filmed.
. ci/common.sh
APK=app/build/outputs/apk/ci/app-ci.apk
adb root > /dev/null; sleep 2; adb wait-for-device
adb install -r $APK | tail -1
for p in READ_CALENDAR POST_NOTIFICATIONS; do adb shell pm grant $PKG android.permission.$p; done
adb shell appops set $PKG USE_FULL_SCREEN_INTENT allow; adb shell appops set $PKG SYSTEM_ALERT_WINDOW allow
adb shell dumpsys deviceidle whitelist +$PKG > /dev/null
adb shell svc power stayon true; adb shell input keyevent WAKEUP; adb shell wm dismiss-keyguard
ci --es do still; tab Alarms; ci --es do notomorrow; ci --es do clear; sleep 2

buzz() { adb shell dumpsys vibrator_manager | tr -d '\r'; }
buzzing() { buzz | grep -A3 "CurrentVibration:" | grep -q "status = running"; }
lamp() { adb shell dumpsys media.camera | tr -d '\r' | grep -iE -A1 "torch" | head -20; }
buzz > $OUT/vibrator_idle.txt; lamp > $OUT/torch_idle.txt
MAX=$(maxvol); setvol 3
step() { echo $(( ($MAX * $1 + 99) / 100 )); }
N=0
# kind, loudness, fade, vibration, flashlight, snoozes, not done yet
one() {
  N=$((N+1)); local id="t$N$1"
  ci --es do set --es id $id --es kind $1 --ei s 5 --ei loud $2 --ei fade $3 --es vib "'$4'" --es strobe "'$5'" --ei snoozes $6 --ei again $7
  local what="$1 at $2%, fade $3 s, vibration '$4', light '$5', snoozes $6"
  waitlog "RANG: $id" 25 || { fail "$what: rings"; return; }
  waitsound 8; sleep 2
  check "$what: volume $(vol) of $MAX" '[ "$(vol)" = "$(step '$2')" ]'
  buzz > $OUT/vib_$id.txt; lamp > $OUT/torch_$id.txt
  if [ -n "$4" ]; then check "   vibrates" buzzing; else check "   does not vibrate" '! buzzing'; fi
  dump > $OUT/ui_$id.txt; shot ring_$id
  if [ $6 -gt 0 ]; then check "   Snooze button there" 'grep -q "text=\"Snooze 1 min\"" $OUT/ui_'$id'.txt'
  else check "   no Snooze button" '! grep -q "text=\"Snooze" $OUT/ui_'$id'.txt'; fi
  if [ $7 -gt 0 ]; then check "   Not done yet button there" 'grep -q "Not done yet, ring again" $OUT/ui_'$id'.txt'
  else check "   no Not done yet button" '! grep -q "Not done yet" $OUT/ui_'$id'.txt'; fi
  tap "(Dismiss|Done|I read it|Ask me again.*)"
  check "   goes off by its button" 'waitlog "DISMISSED: '$id'" 8 && silent'
  sleep 1
  check "   all of it is over, phone volume back at 3" '[ "$(vol)" = 3 ] && ! buzzing'
  adb shell input keyevent HOME; sleep 1
}
one own 40 0 heartbeat on 2 0
one own 100 8 "" "" 0 10
one wake 70 0 rapid fast 3 0
one final 90 0 long breathe 0 0
one calendar 20 5 pulse "" 0 0
one timer 60 0 "" on 0 0
one ask 50 0 nonstop double 1 0

ci --es do set --es id soon --es kind chime --ei s 5 --ei loud 50 --es vib long --es strobe on
check "heads-up: comes as a notification" 'waitlog "NOTIFIED: soon" 25 && waitsound 6'
sleep 1; check "heads-up: volume $(vol) of $MAX, vibrates" '[ "$(vol)" = "$(step 50)" ] && buzzing'
check "heads-up: no alarm screen" '! dump | grep -q "text=\"Dismiss\""'
sleep 11; check "heads-up: over by itself, volume back, words stay" '! sounding && [ "$(vol)" = 3 ] && ! buzzing && adb shell dumpsys notification --noredact | grep -q "soon"'

# ---------- the app itself, with movement switched on ----------
for s in window_animation_scale transition_animation_scale animator_duration_scale; do adb shell settings put global $s 1; done
ci --es do dismiss --ez cheat true; sleep 1; ci --es do clear
adb shell input keyevent HOME; ci --es do demo; sleep 2
# Drawn without a graphics card, so small: the same layout, only fewer dots.
adb shell wm size 360x780; adb shell wm density 140; sleep 2
adb shell am force-stop $PKG; sleep 1; ci --es do eyes; sleep 1
W=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1); H=${W#*x}; W=${W%x*}
# $1 name, $2 tag to follow, then the command
film() {
  local name=$1 tag=$2; shift 2
  adb shell "screenrecord --time-limit 6 /sdcard/$name.mp4" > /dev/null 2>&1 &
  local rec=$!
  sleep 1.5
  ci --es do watch --es name $name --es tag "'$tag'" --ei ms 4000
  "$@"
  wait $rec; sleep 1
  adb pull /sdcard/$name.mp4 $OUT/ > /dev/null 2>&1
  adb pull /data/user_de/0/$PKG/files/motion_$name.txt $OUT/ > /dev/null 2>&1
}
where() { dump | grep -E "content-desc=\"$1" | tail -1 | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p'; }
mid() { set -- $(where "$1"); echo "$(( ($1+$3)/2 )) $(( ($2+$4)/2 ))"; }
tab Alarms; shot look_alarms
film swipe "" adb shell input swipe $((W*85/100)) $((H/2)) $((W*20/100)) $((H/2)) 500
film swipeback "" adb shell input swipe $((W*20/100)) $((H/2)) $((W*85/100)) $((H/2)) 500
film flick "" adb shell input swipe $((W*70/100)) $((H/2)) $((W*35/100)) $((H/2)) 80
tab Alarms
film half "" adb shell input swipe $((W*70/100)) $((H/2)) $((W*50/100)) $((H/2)) 700
tab Alarms
film openfolder "fold:folder:work" adb shell input tap $(mid "Work days, folder")
film closefolder "fold:folder:work" adb shell input tap $(mid "Work days, folder")
G=$(dump | grep -oE 'content-desc="Wake-up [^"]*, folder' | head -1 | sed 's/content-desc="//')
film opennight "" adb shell input tap $(mid "$G")
shot look_night
NAME=${G%, folder}
ci --es do scrollto --es what "'Close $NAME'"; sleep 1; shot look_night_end
film closenight "" adb shell input tap $(mid "Close $NAME")
tab Settings
adb shell input tap $(mid "When an alarm rings, "); sleep 2
adb shell input tap $(mid "Default alarm settings, "); sleep 2; adb shell input tap $(mid "Usual sound, "); sleep 2; shot look_sounds
ci --es do scrollto --es what "'Close When an alarm rings'"; sleep 1; shot look_sounds_end
film closelong "fold:When an alarm rings" adb shell input tap $(mid "Close When an alarm rings")
shot look_after_close
adb shell input swipe 180 600 180 250 200; sleep 1
adb shell input tap $(mid "Appearance, "); sleep 2; shot look_appearance
# His own settings on: without them the dropdown is too short to have a close tab.
tap "Custom appearance"; sleep 2
ci --es do scrollto --es what "'Close Appearance'"; sleep 1; shot look_appearance_end
film closelast "fold:Appearance" adb shell input tap $(mid "Close Appearance")
tab Alarms
adb shell input swipe 180 650 180 250 300; sleep 1; shot look_list
DRAG=$(dump | grep 'content-desc="Drag to move"' | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p')
set -- $(echo "$DRAG" | tail -3 | head -1); X=$(( ($1+$3)/2 )); Y=$(( ($2+$4)/2 ))
film drag "drag:" adb shell input swipe $X $Y $X $((Y-200)) 1800
shot look_dragged
set -- $(where "Add alarm")
film sheet "" adb shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 ))
shot look_sheet; adb shell input keyevent BACK; sleep 1
tab Tonight; shot look_tonight
adb shell wm size reset; adb shell wm density reset; sleep 2
for t in Alarms Tonight Calendar Timer Settings; do tab $t; shot full_$t; done
adb shell dumpsys gfxinfo $PKG | head -40 > $OUT/gfx.txt
check "the app did not crash" '! adb logcat -d | grep -A3 "FATAL EXCEPTION" | grep -v "CI crash" | grep -q "fatherman.calendaralarm"'
adb logcat -d | grep -B2 -A20 "FATAL EXCEPTION" >> $OUT/fatal.txt
alog > $OUT/alarm_log_play.txt
adb logcat -d -t 3000 | grep -E "AndroidRuntime|ForegroundService" >> $OUT/logcat.txt
echo "FAILED CHECKS IN PLAY TEST: $FAILS" | tee -a $R
