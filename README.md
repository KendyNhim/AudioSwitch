# Audio Switch

One gesture moves phone media between the phone speaker and the connected Bluetooth
headset, without disconnecting the headset.

## Requirements

- Android 12+ (built and tested on vivo V2366GA, OriginOS 7.0, Android 17).
- **Shizuku** running. Started once over wireless debugging; no root.
- The **Audio switch keys** accessibility service enabled
  (Settings > Accessibility > Downloaded services > Audio switch keys).

## Use

1. Open the app once and grant Shizuku access.
2. Connect the Bluetooth headset and press **Volume Up and Volume Down together**.
3. Media moves to the phone speaker and a dark pill above the navigation bar says where
   it went and shows a speaker or headset icon for two seconds.
4. Press both again to move media back to the headset.

The chord does nothing while no Bluetooth headset is connected. The Quick Settings tile
(app name: Audio Switch) does the same thing with one tap.

## Limits

- **Media only.** Calls, ringtone and alarms are never touched: only strategy 0 (media) is
  pinned. Call audio stays on the headset for the same reason.
- Shizuku must be running; otherwise the pill says "Not switched / Shizuku is not running".
- OriginOS' Origin Island has no public API for third-party apps, so the pill is an
  accessibility overlay drawn in the island's style, not the island itself.
- Shizuku will show up in the system's *Running services* list while it is running. The
  minutes shown there are uptime, not battery used; stopping Shizuku disables the switch.
- The first switch after a reboot, a reinstall or a Shizuku restart is slower (the shell
  service has to start). Later switches take roughly 0.7–1 s.

## Build

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

The APK lands in `app\build\outputs\apk\debug\app-debug.apk`, then
`adb install -r app\build\outputs\apk\debug\app-debug.apk`.

## Fallback without the app

`probe/Route.java` is the shell-side probe used to prove the routing calls. Build it with
`javac`/`d8` and run it through `app_process` as the shell user; commands include
`status`, `speaker`, `clear`, `call-on`, `call-off`, `telecom-speaker`.

## Licence

MIT — see [LICENSE](LICENSE).
