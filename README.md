# Calendar Alarm

Android app that turns calendar events (including Google Calendar events synced to the phone) into real, persistent alarms.

- Rings at event start and at each reminder set on the event (10 min, 1 hour, 72 hours, and so on).
- All-day events ring at a time you choose.
- Full-screen alarm over the lock screen, with Dismiss and Snooze (length and count adjustable).
- 5 built-in calm sounds, or import your own audio or mp4 file.
- Follows the phone's time zone and re-plans alarms when it changes.
- Alarms are saved on the phone and keep ringing until Dismiss or Snooze, even if Android stops the app or the phone restarts.
- Raises the phone's alarm volume while ringing, then puts it back.
- New events get alarms within seconds of syncing, plus a check about every 30 minutes.

## Install

1. Open the **Releases** page of this repo on your phone.
2. Download `CalendarAlarm.apk` from the newest release and open it. Allow "install unknown apps" for your browser if asked.
3. Open the app and make every row in "1. Setup" say OK.

The APK is signed with a fixed debug key (committed in `app/debug.keystore`) so new builds update over old ones.
