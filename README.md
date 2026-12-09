# Audio Switch

One gesture moves phone media between the phone speaker and the connected Bluetooth
headset, without disconnecting the headset.

**[Download the APK](https://github.com/KendyNhim/AudioSwitch/releases/latest/download/app-debug.apk)** ·
[Install](#install) · Android 12+, no root.

## Requirements

- Android 12+ (built and tested on vivo V2366GA, OriginOS 7.0, Android 17).
- **Shizuku** running. Started once over wireless debugging; no root.
- No accessibility service and no notification permission are needed.

## Install

**On the phone, no PC.** Tap
[**download app-debug.apk**](https://github.com/KendyNhim/AudioSwitch/releases/latest/download/app-debug.apk)
(2.4 MB), or open the [latest release](https://github.com/KendyNhim/AudioSwitch/releases/latest)
page and pick the APK there. When the download finishes, tap it in the notification shade.
If Android blocks it, allow your browser under Settings > Apps > special access >
Install unknown apps, then tap the file again.

**From a PC.** Build the APK as described under [Build](#build), plug the phone in with USB
debugging on, then:

```powershell
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

The release APK is debug-signed. Installing a build signed with a different key over it will
be refused; uninstall first.

**Once, before the chord works**

1. Install **Shizuku** from the Play Store, open *Start via wireless debugging* and pair it
   with the phone's own debugging port. No root, no PC needed after this.
2. Open **Audio Switch** and allow Shizuku access when it asks.

Shizuku must be started again after each reboot; the app itself needs nothing further.

## Use

1. Open the app once and grant Shizuku access.
2. Connect the Bluetooth headset and press **Volume Up and Volume Down together**.
3. Media moves to the phone speaker. There is no on-screen confirmation — the change is
   audible, and the volume panel is unchanged.
4. Press both again to move media back to the headset.

The chord works **on the lock screen and with the screen off**, because the keys are read by the
shell process and nothing in the path needs an unlocked UI. Pressing a volume key wakes the
device, so the first press after a long sleep can wake the screen as well as switch.

The chord does nothing while no Bluetooth headset is connected. The Quick Settings tile
(app name: Audio Switch) does the same thing with one tap.

## Limits

- **Media only.** Calls, ringtone and alarms are never touched: only strategy 0 (media) is
  pinned. Call audio stays on the headset for the same reason.
- Shizuku must be running, and the app opened once after each Shizuku start so the shell service
  exists. After that the chord keeps working even when Android kills the app — measured with
  `am force-stop`: the shell process (uid 2000) and its key readers survive. With Shizuku off
  the chord does nothing at all and says nothing — there is no service left to report it.
- There is no on-screen confirmation: the switch is audible only.
- No accessibility service and no overlay are used: the volume keys are read from `/dev/input`
  by the shell process Shizuku already runs for the audio switch.
- Shizuku will show up in the system's *Running services* list while it is running. The
  minutes shown there are uptime, not battery used; stopping Shizuku disables the switch.
- The first switch after a reboot, a reinstall or a Shizuku restart is slower (the shell
  service has to start). Later switches take roughly 0.7–1 s.

## Build

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

The APK lands in `app\build\outputs\apk\debug\app-debug.apk`. See [Install](#install).

## Fallback without the app

`probe/Route.java` is the shell-side probe used to prove the routing calls. Build it with
`javac`/`d8` and run it through `app_process` as the shell user; commands include
`status`, `speaker`, `clear`, `call-on`, `call-off`, `telecom-speaker`.

## Licence

MIT — see [LICENSE](LICENSE).
