# What both tests of the virtual phone use.
PKG=com.fatherman.calendaralarm
OUT=out; mkdir -p $OUT; R=$OUT/results.txt; touch $R
FAILS=0
pass() { echo "PASS  $1" | tee -a $R; }
fail() { echo "FAIL  $1" | tee -a $R; FAILS=$((FAILS+1)); shot "fail_$FAILS"; echo "      $(adb shell dumpsys window | tr -d "\r" | grep -m1 mCurrentFocus)" | tee -a $R; }
check() { if eval "$2"; then pass "$1"; else fail "$1"; fi; }
ci() { adb shell am broadcast --receiver-foreground -n $PKG/.CiReceiver "$@" > /dev/null; }
alog() { adb shell cat /data/user_de/0/$PKG/files/alarm_log.txt 2>/dev/null | tr -d '\r'; }
dark() { sleep 4; adb shell input keyevent SLEEP; sleep 3; }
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
dump() { adb shell rm -f /sdcard/ui.xml; for _ in 1 2 3; do adb shell uiautomator dump /sdcard/ui.xml 2>&1 | grep -q "dumped to" && break; sleep 1; done; adb shell cat /sdcard/ui.xml | tr '>' '\n'; }
# taps the first on-screen item whose text matches the regex $1
tap() {
  local xy=$(dump | grep -E "text=\"$1\"" | head -1 | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p')
  [ -n "$xy" ] || return 1
  set -- $xy
  adb shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 ))
}
# taps it twice, for buttons that ask "Confirm"
taptwice() {
  local xy=$(dump | grep -E "text=\"$1\"" | head -1 | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p')
  [ -n "$xy" ] || return 1
  set -- $xy
  adb shell "input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 )); sleep 0.5; input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 ))"
}
# taps the item whose description matches the regex $1
tapdesc() {
  local xy=$(dump | grep -E "content-desc=\"$1\"" | head -1 | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p')
  [ -n "$xy" ] || return 1
  set -- $xy
  adb shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 ))
}
# opens the puzzle behind Dismiss
puzzleopen() { dump | grep -q "Math [0-9] of" || { tap "Dismiss: Math"; sleep 2; }; dump | grep -q "Math 1 of 3"; }
solvemath() {
  local q a i page
  puzzleopen || return 1
  for round in 1 2 3; do
    page=$(dump)
    q=$(echo "$page" | grep -oE 'text="[0-9][^"]* = \?"' | head -1)
    a=$(python3 -c "import sys,re; t=re.sub('[^0-9+*-]','',sys.argv[1].replace('\u00d7','*').replace('\u2212','-')); print(eval(t))" "$q") || return 1
    for (( i=0; i<${#a}; i++ )); do taptext "$page" "${a:$i:1}"; done
    tapdesc "Check answer"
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
have() { ci --es do list; sleep 3; alog | tac | awk '/CI HAVE END/{n++} n==1' | grep "CI HAVE" ; }

