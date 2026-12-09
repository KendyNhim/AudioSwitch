# Sound Assistant Clone — Specification & Architecture

Status: draft for approval
Scope: **per-app / dual-app volume, media keys, manner mode, custom vibration**
Approach: clean-room reimplementation (no Samsung code, assets, or signatures)

---

## 1. What the original app is

Evidence from the APK (`inspect_android_package` unavailable — no JADX — so facts below come
from the binary manifest, DEX string/class inventory, resources, and signing records).

| Fact | Value |
|---|---|
| Package | `com.samsung.android.soundassistant` |
| Version | 8.5.00.2 (850000002), built 2026-04-22 |
| min / target / compile SDK | 36 / 36 / 36 (Android 16 only) |
| Size | 28,224,449 bytes, 2,236 archive entries |
| Code | `classes.dex` 9.3 MB + `classes2.dex` 1.0 MB, no readable app source |
| Native | `libvoicechangercore.so` (arm64-v8a, armeabi-v7a, x86, x86_64) |
| Signing | Samsung certificate, v1+v2+v3, self-consistent, no rotation |
| Special | Registers `com.samsung.systemui.volumestar.VolumeStarImpl` as a SystemUI volume-panel plugin |

Privileged permissions it declares (not obtainable by a normal app):

```
MODIFY_AUDIO_ROUTING      MODIFY_PHONE_STATE       DEVICE_POWER
INTERACT_ACROSS_USERS_FULL MEDIA_CONTENT_CONTROL   WRITE_SETTINGS
com.samsung.systemui.permission.SPLUGIN
com.samsung.android.permission.MODIFY_THEME
com.samsung.android.settings.personalvibration.WRITE_PERSONAL_VIBRATION_PROVIDER
```

Relevant original components (names are not obfuscated):

```
activities/MainActivity              services/FloatingButtonService
vc/VoiceChangerService               vc/VoiceChangerCore
receivers/VolumeKeyLongPressedReceiver
receivers/MuteChangedReceiver        receivers/ActiveBluetoothReceiver
volumepanel/themepark/...            volumestar/customlook/...
widget/StepVolumeSeekBar             widget/AvSyncSeekBarPreference
```

Relevant preference keys found in DEX:

```
soundassistant_enabled                     soundassistant_ignore_audio_focus_enabled
soundassistant_media_vol                   soundassistant_media_key_receiver_settings
soundassistant_mute_media_by_vibrate_or_silent_mode
soundassistant_volumekey_longpress_option  soundassistant_volumekey_longpress_settings
soundassistant_volume_step_progress
```

Conclusion: this is a One UI **system/privileged** app. Several headline features are implemented
inside Samsung's `AudioService` / SystemUI, not in the app process. A normal APK cannot reproduce
them. The spec below is explicit about that boundary.

---

## 2. Feasibility matrix (focused features first)

| Feature | Public API, no root | Root / privileged | Decision |
|---|---|---|---|
| **Per-app volume** | ❌ No API. `MediaSession` remote volume covers only apps that publish a `VolumeProvider` (some media players). | ✅ `SemSoundAssistantManager.setAppVolume` / hidden `AudioService` call | Ship MediaSession strategy + optional root strategy |
| **Dual app sound** (one app → BT, rest → speaker) | ❌ No public API. `AudioTrack.setPreferredDevice` only affects our own audio. | ✅ hidden `SemSoundAssistantManager` calls (captured in §4.5) | Root-only; mechanism captured, no fake UI |
| **Media key shortcuts** (long-press volume) | ⚠️ Accessibility service key filtering | ✅ system service | Ship accessibility strategy |
| **Manner mode** (mute media in silent/vibrate) | ✅ `RINGER_MODE_CHANGED` + `setStreamVolume` (DND caveat) | ✅ | Ship |
| **Custom vibration patterns** | ✅ `VibrationEffect.createWaveform` for our own use; ❌ system-wide | ✅ personal vibration provider | Ship pattern editor/player; no system-wide apply |
| Volume step count | ❌ fixed by `ro.config.media_vol_steps` | ✅ | Out of scope |
| Volume panel theming | ❌ SystemUI plugin | ✅ | Out of scope |
| Equalizer / effects | ⚠️ only for our own `AudioTrack`/session | ✅ global | Out of scope (later) |
| Voice changer | ✅ with `RECORD_AUDIO` + DSP | ✅ | Out of scope (later) |
| Floating button | ✅ overlay permission | ✅ | Out of scope (later) |

Anything marked ❌/⚠️ must be surfaced in the UI as a limitation, not silently faked.

---

## 3. Architecture

### 3.1 Stack

- Kotlin 2.1.x, Jetpack Compose (Material 3), single `app` module.
- `minSdk 26`, `targetSdk 36`, `compileSdk 36`.
- AGP 8.9+ (8.11.x recommended for API 36), Gradle 8.11.1+, JDK 21.
- DataStore (Preferences) for settings; no database.
- Manual dependency container (`AppContainer`) — no Hilt/Koin.
- Coroutines + `StateFlow`; ViewModel per screen.

### 3.2 Package layout

```
app/src/main/java/dev/local/soundassist/
  App.kt                     Application + AppContainer
  data/
    SettingsRepository.kt    DataStore-backed settings
    AppVolumeStore.kt        desired per-app volumes + presets
    VibrationPatternStore.kt patterns as JSON
  audio/
    AudioGateway.kt          thin wrapper over AudioManager (testable)
    MannerModeController.kt  state machine
    MediaSessionVolume.kt    MediaSession strategy
    RootVolume.kt            root strategy
    MultiSoundRouter.kt      SemSoundAssistantManager calls (root only, §4.5)
    MediaRouteSwitch.kt      Shizuku/root global speaker ⇄ BT (§4.5)
    PerAppVolumeController.kt strategy selector
  keys/
    VolumeKeyAccessibilityService.kt
    KeyGestureDetector.kt    long-press/double-press detection
  vibration/
    VibrationPlayer.kt
  service/
    AudioGuardService.kt     foreground service hosting ringer observer
  ui/
    MainScreen.kt  PerAppVolumeScreen.kt  MannerModeScreen.kt
    MediaKeysScreen.kt  VibrationScreen.kt  SettingsScreen.kt
    components/…
  receiver/
    BootReceiver.kt
```

### 3.3 Runtime composition

```
MainActivity ──> AppContainer
                   ├── SettingsRepository (DataStore)
                   ├── AudioGateway ──> AudioManager
                   ├── MannerModeController ──> AudioGateway
                   ├── PerAppVolumeController
                   │      ├── MediaSessionVolume (default)
                   │      └── RootVolume (if su available)
                   └── VibrationPlayer ──> VibratorManager

AudioGuardService (foreground, specialUse)
   ├── ContentObserver(Settings.System "mode_ringer")
   ├── BroadcastReceiver(ACTION_INTERRUPTION_FILTER_CHANGED)
   └── MannerModeController

VolumeKeyAccessibilityService
   └── KeyGestureDetector ──> action dispatcher
```

No service starts itself. Manner mode and key shortcuts are opt-in toggles that start/stop their
component.

---

## 4. Per-app volume

### 4.1 Contract

```kotlin
interface PerAppVolumeStrategy {
    val kind: StrategyKind            // MEDIA_SESSION | ROOT | UNSUPPORTED
    suspend fun isAvailable(): Boolean
    suspend fun setVolume(packageName: String, percent: Int): Result<Unit>
    suspend fun getVolume(packageName: String): Int?   // null = unknown
}
```

`PerAppVolumeController` picks `RootVolume` when `su` is present and the Samsung API probe
succeeds, otherwise `MediaSessionVolume`, otherwise `UNSUPPORTED`.

### 4.2 MediaSession strategy (no root)

- Enumerate sessions with `MediaSessionManager.getActiveSessions(componentName)`.
  This requires the app to hold an enabled `NotificationListenerService`
  (`MEDIA_CONTENT_CONTROL` is not available to normal apps).
- Match `MediaController.packageName` to the selected app.
- Call `MediaController.setVolumeTo(value, 0)` / `adjustVolume`.
- Works **only** when the target session uses `setPlaybackToRemote(VolumeProvider)`.
  Spotify/YouTube Music and some podcast apps do; many apps do not.
- No persistence guarantee: the target may reset on its own. Re-apply on demand only.

UI must label this "Works with media apps that support remote volume".

### 4.3 Root strategy (optional, off by default)

- `RootChecker`: `Runtime.exec("su -c id")` with timeout; cache result per boot.
- Helper process: `su -c app_process /system/bin --nice-name=sa_volume <dex/jar> <args>`.
  A small Java entry point calls the hidden API reflectively.
- Hidden-API enforcement: call `VMRuntime.setHiddenApiExemptions` from the helper before
  reflection; if that fails, fall back to direct binder transaction.
- Probe order:
  1. `android.media.AudioManager#setAppVolume(String, int)` (if present)
  2. `com.samsung.android.media.SemSoundAssistantManager#setAppVolume(...)`
  3. `IAudioService` binder transaction (last resort; transaction code is version-specific)
- Every probe is guarded; a version mismatch returns `UNSUPPORTED`, never crashes.
- Security: never store root state in prefs; validate package names against installed packages;
  no shell string interpolation of user input.

`shortcut: root helper only supports One UI builds where the probe succeeds; add a
version→method table when a second device family is supported.`

### 4.4 UI

- App list from `PackageManager` via `<queries>` (launcher intent), no `QUERY_ALL_PACKAGES`.
- Per-app slider 0–100 with mute button; presets ("Music", "Games", "Night").
- Status banner showing active strategy and its limits.
- Persist *desired* values; show "applied" vs "unsupported".

### 4.5 Dual app sound — captured mechanism

The original does **not** route audio itself. It flips Samsung's system audio-policy flags through
`com.samsung.android.media.SemSoundAssistantManager`, a hidden framework class that lives in the
device's `/system/framework` (not in the APK). Evidence: `f6/x.java` wraps it; `w5/g.java`
(`MultiSoundStateManager`) and `t4/v.java` drive it from the volume panel.

Calls, all in `f6/x.java`:

| Wrapper | Framework call | Effect |
|---|---|---|
| `m(z)` | `setMultiSoundOn(z)` | enable/disable per-app routing |
| `n(uid, dev, force)` | hidden `AudioManager.setAppDevice(uid, dev, force)` via reflection, else `setMultiSoundTargetDevice(uid, dev)` | pin one UID to a device |
| `j(dev)` | `semSetFineVolume(STREAM_MUSIC, cur, FLAG_MULTI_SOUND\|1)` then `setDefaultSoundOutputDevice(dev)` | choose where everything else plays |
| `k(stream, dev)` / `b(stream)` | `setDeviceForStream` / `getDeviceForStream` | per-stream device |
| `i(uid, vol)` / `a(uid)` | `setApplicationVolume` / `getApplicationVolume` | per-app volume, 0–100 |

Device IDs are `AudioDeviceInfo` types: `2` = built-in speaker, `8` = Bluetooth A2DP
(`f6/a.java` treats `semGetCurrentDeviceType() == 8` as BT; `w5/b.java` maps side 1 → 8 and sets
`IS_MULTI_SOUND_BT`). A virtual stream exists as well (`STREAM_MULTI_SOUND = 21`,
`FLAG_MULTI_SOUND`), so the panel can move the BT side's volume without touching the speaker side.

Bookkeeping in `Settings.System` (readable/writable by the app):

- `multisound_app` — colon-separated package list assigned to the non-default device
- `multisound_devicetype` — `1` when that device is Bluetooth

Written in `w5/g.b(uid, device)`; `setMultiSoundTargetDevice` adds/removes entries as apps toggle.

UI path: the app's own screen only links out — `b2/j0.java` launches
`com.samsung.android.setting.multisound/.MultiSoundSettingsActivity` (Samsung Settings); the
in-panel UI is the SystemUI plugin (`VolumeInfraMediator.setStreamVolumeDualAudio`,
`getMultiSoundDevice`, `IS_MULTI_SOUND_BT`).

Why a clone cannot just call it:

- The class is not in the public SDK; it is a Samsung framework class.
- `AudioService` enforces `MODIFY_AUDIO_ROUTING` (signature|privileged) on these calls; the APK is
  a Samsung priv-app granted it by allowlist.
- Reflection without the permission throws `SecurityException`. Writing the settings keys alone
  does nothing — only Samsung's audio stack reads them.

What a clone can do:

- **Shizuku (no root)**: the shell UID holds `MODIFY_AUDIO_ROUTING` — AOSP's Shell package requests it and
  is allowlisted for it. A helper run through Shizuku calls the AOSP hidden API
  `AudioManager.setPreferredDeviceForStrategy(STRATEGY_MEDIA, speakerAttrs)` to force media to the phone
  speaker, and `removePreferredDeviceForStrategy(STRATEGY_MEDIA)` to hand it back to Bluetooth. Calls
  (`STRATEGY_PHONE`) are untouched and the A2DP link stays connected. OEM-agnostic; verify on the target
  device with `getPreferredDeviceForStrategy`.
- **Root**: the same call as uid 0; on Samsung also `SemSoundAssistantManager` for the native multi-sound
  stream.
- **Neither**: nothing for media. `MediaSession` volume is unrelated; `setPreferredDevice` only affects our
  own tracks; `setCommunicationDevice` only communication.

#### Quick switch (the control this feature actually needs)

Per-app assignment is not a quick control: flipping every app between speaker and Bluetooth means editing a
list. The original exposes a **main-output switch** in the volume panel (`MAIN_OUTPUT_DEVICE` in
`w5/b.java` → `setDefaultSoundOutputDevice`), which flips all audio in one tap while the link stays up.

The clone's primary control is the same idea, backed by the strategy call above:

- Quick Settings tile: Speaker ⇄ Bluetooth, one tap.
- Optional: long-press volume key (accessibility service) and a home-screen widget.
- Per-app screen stays secondary and only appears when a backend supports it.

Practical note for the "phone speaker while headset stays connected" case: on a Samsung device the
built-in **Separate app sound** does this without root (pin the media apps to "Phone"). On other
devices the only stock option is turning off *Media audio* for that headset in Bluetooth settings —
the link stays up for calls, A2DP is dropped. A clone needs root to do better.

### 4.6 OEM portability: vivo OriginOS 7

vivo already ships both headline features; a clone should link to them, not reimplement them.

| Feature | OriginOS 7 | Path |
|---|---|---|
| Per-app routing (BT + speaker at once) | **双路定向播音** (also on OriginOS 6) | 设置 > 声音与振动 > 音质音效 > 定向播音 > 从手机扬声器播放 > 添加应用 |
| Per-app volume | **应用音量单独调节** (OriginOS 3+) | 设置 > 声音与振动 > 应用音量单独调节 |

Note the inverted default: vivo picks the apps that play **from the phone speaker**; everything else
stays on Bluetooth. Samsung picks the apps that go **to Bluetooth**; everything else stays on the
phone. Both give the same split, and neither drops the A2DP link.

So `MultiSoundRouter` becomes an OEM strategy, not a Samsung-only class:

```
RoutingBackend = SAMSUNG_NATIVE | VIVO_NATIVE | ROOT | UNSUPPORTED
```

- `SAMSUNG_NATIVE` / `VIVO_NATIVE`: the screen is a status card + "Open system setting" deep link
  (`com.samsung.android.setting.multisound/.MultiSoundSettingsActivity` on Samsung; resolve the vivo
  Settings sound page, else show the path text). No sliders, no fake state.
- `ROOT`: only where a probe finds a working entry point. No vivo binder entry has been verified;
  keep it `UNSUPPORTED` until a device dump proves one.
- Detection: `Build.MANUFACTURER` / `ro.vivo.os.version`-style properties plus
  `PackageManager.resolveActivity` for the settings intent; fall back to `UNSUPPORTED`.

The **quick switch** does not depend on the OEM feature: it uses the Shizuku/root strategy call in §4.5,
so it works on vivo even though 定向播音 has no quick tile. 定向播音 stays the per-app layer, reached by
deep link.

Non-routing features on OriginOS:

- Manner mode: works, but vivo kills background services aggressively. Needs the app excluded from
  battery optimisation (i管家 > 后台高耗电 / 自启动) or the foreground service will die.
- Accessibility key filtering: works after enabling in 无障碍; vivo may also require the
  "restricted settings" unlock for sideloaded APKs.
- Custom vibration: `VibrationEffect` works; vivo's own haptics settings are separate and not
  overridable without its private provider.

---

## 5. Manner mode

### 5.1 Behavior

When enabled and the ringer becomes `SILENT` or `VIBRATE`, mute `STREAM_MUSIC`. When the ringer
returns to `NORMAL`, restore the exact previous volume/mute state.

### 5.2 State machine

```
Idle ──ringer silent/vibrate──> Muting ──ok──> Muted
Muted ──ringer normal──────────> Restoring ──ok──> Idle
Muted ──user raises volume─────> Suppressed (no restore until next transition)
Any   ──toggle off─────────────> Restoring ──ok──> Idle
```

Persisted fields: `savedVolume`, `savedMuted`, `mutedByUs`, `savedAtElapsedRealtime`.

### 5.3 Events

- `ContentObserver` on `Settings.System.getUriFor("mode_ringer")` (reliable, needs a live process).
- `NotificationManager.ACTION_INTERRUPTION_FILTER_CHANGED` for DND changes.
- `ACTION_BOOT_COMPLETED` to re-evaluate after reboot.
- `AudioManager.VOLUME_CHANGED_ACTION` (runtime) to detect user override.

`AudioGuardService` is a foreground service with `foregroundServiceType="specialUse"` and a
low-importance notification. If the user enables the accessibility service, the observer may live
there instead; the service is the default.

### 5.4 Edge cases

| Case | Handling |
|---|---|
| DND active, `setStreamVolume` throws | catch `SecurityException`, fall back to `adjustStreamVolume(ADJUST_MUTE)`; prompt for policy access |
| User changes volume while muted | mark `Suppressed`, do not restore over the user's choice |
| Reboot while muted | restore `savedVolume` on boot, then re-evaluate ringer |
| Headset/BT connect | do not restore; stream volume is shared |
| Alarm/call/ring streams | never touched |
| Toggle off while muted | restore immediately |

### 5.5 Permission

`ACCESS_NOTIFICATION_POLICY` (user grants in Settings). Request flow deep-links to
`Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS` and verifies with
`NotificationManager.isNotificationPolicyAccessGranted`.

---

## 6. Media key shortcuts

### 6.1 Mechanism

`VolumeKeyAccessibilityService` with:

```xml
<accessibility-service
    android:canRequestFilterKeyEvents="true"
    android:accessibilityFlags="flagRequestFilterKeyEvents"
    android:accessibilityEventTypes="typeAllMask"
    android:notificationTimeout="0" />
```

`onKeyEvent` receives `KEYCODE_VOLUME_UP/DOWN` before delivery. `KeyGestureDetector`:

- Long-press: `repeatCount >= 2` (configurable 1–5).
- Double-press: two down events within 400 ms.
- Single short press: pass through (return `false`).

Consuming (`return true`) suppresses the normal volume change. Actions: next/previous track,
play/pause, launch a chosen app, toggle manner mode.

### 6.2 Constraints

- User must enable the service in Accessibility settings; show a status card + deep link.
- Does not work if another service filters keys first; detect and warn.
- Some OEMs throttle accessibility services; document battery impact.
- Play Store policy restricts accessibility use for non-accessibility purposes; this app is
  sideload/personal. For distribution, the feature must be optional and disclosed.
- Fallback without accessibility: `MediaSession` media-button handling (headset buttons only).

### 6.3 Security

- The service only inspects key events; no screen content, no `typeWindowStateChanged`.
- No `performGlobalAction` calls.
- Guard against repeated triggering with a debounce.

### 6.4 Shipped on V2366GA (device-verified 2026-12-08)

> Superseded by §6.5: the accessibility service and the pill described below no longer exist.
> Kept as the record of what was measured before the move.

- Gesture is **Volume Up + Volume Down together**, not long-press: `VolumeChordDetector`,
  300 ms window, 600 ms debounce. Long-press/double-press from §6.1 are not shipped.
- Keys are never consumed (`onKeyEvent` returns `false`), so normal volume still works;
  up+down cancel out.
- Armed only while a headset is connected: `AudioManager.getDevices(GET_DEVICES_OUTPUTS)`
  with `TYPE_BLUETOOTH_A2DP`, `TYPE_BLE_HEADSET` or `TYPE_BLE_SPEAKER`.
- Only **strategy 0 (media)** is pinned. Measured on device, each
  `setPreferredDevicesForStrategy` costs ~85–190 ms, so the earlier all-strategy pin cost
  2–4 s per switch and also dragged ringtone, alarm and notifications to the speaker.
  Media-only plus one read to decide the target lands at ~0.7–1 s per switch.
- Feedback is a dark pill above the navigation bar (accessibility overlay, 2 s), styled
  after OriginOS' own floating toast: icon in a light circle, title, subtitle. It is drawn
  before the route is applied, so the toggle looks instant while audioserver reconfigures.
  No notification and no `POST_NOTIFICATIONS` permission.
- Evidence: physical chord → `dumpsys audio` shows strategy 0 pinned to `type:speaker`,
  `media.audio_flinger` `Output devices: 0x2`; A2DP stays `STATE_CONNECTED`. Reverse chord
  clears the pin and the app reads "Automatic".
- The first switch after a reboot, reinstall or Shizuku restart is slower: the user service
  process has to start and `current()` waits up to 500 ms for the binder before giving up.
- vivo's volume panel is a `BriefDialog` window owned by **`com.vivo.systemuiplugin`**, not
  `com.android.systemui`, and it is absent from `dumpsys window windows` (only
  `AccessibilityWindowInfo` sees it). Any future panel-anchored overlay must accept both
  packages — the earlier floating-button design was dropped for the chord instead.
- Origin Island has no public third-party API: island state lives in system settings
  (`island_state_json`, `current_island_state`) and vivo's own notifications carry private
  extras (`vivoPublicNotification`). The pill imitates the island's look instead; both states
  were captured on device (speaker icon + "Phone speaker / Headset audio separated", headset
  icon + "Bluetooth / Headset audio restored").
- `settings put secure enabled_accessibility_services` with short-form component names is
  silently reverted by AMS on this ROM; enable through Settings (it stores full names).
- The activity's status line only refreshes in `onResume`, so a chord pressed while the
  app is in front leaves the old label until the next resume. The pill is the intended
  feedback; the label catches up on resume.
- Synthetic key events (`adb shell input keyevent 24 25`) do **not** reach the accessibility
  key filter, so the chord can only be tested by hand on the device.

### 6.5 Chord moved out of accessibility (device-verified 2026-12-09)

The bank app on the same phone refused to open while an enabled accessibility service with
`flagRequestFilterKeyEvents` existed (a banking-trojan profile). The chord was moved into the
Shizuku **user service** process, which already runs as uid 2000, and the accessibility
service was deleted.

- Probe (`KeyProbe`, since removed) ran as `uid=2000` and opened **all 12** `/dev/input/event*`
  read-only with no permission errors. `sendevent` is denied, so events cannot be grabbed or
  injected — only observed, which is exactly what the chord needs.
- vivo splits the keys across devices: `KEY_VOLUMEUP` arrives on `gpio-keys` (`event0`),
  `KEY_VOLUMEDOWN` on `pmic_resin` (`event2`). Hence **one** `VolumeChordDetector` fed by every
  device thread, not one detector per device.
- Records are 24-byte `input_event` (64-bit: `timeval` 16 + type 2 + code 2 + value 4); only
  `EV_KEY` with codes 114/115 and `value != 0` is forwarded.
- `adb shell input keyevent 24/25` never appears in `/dev/input` (framework-level injection),
  so the physical keys are the only path — same as the probe result above.
- First shippable build failed on a unit mismatch: `/dev/input` reports **Linux** codes
  114/115, `VolumeChordDetector` compares **Android** codes 25/24, so the chord never fired.
  `InputKeys.keyCode` now does that translation in one place, and the unit test pins both
  directions of the mapping.
- The old "only with a headset connected" guard is direction-aware here. `mediaOnBluetooth()`
  (via `AudioSystem.getDevicesForAttributes(USAGE_MEDIA)`) is checked **only** before pinning
  to the speaker. After the pin, the media devices list *is* the speaker, so a symmetric guard
  blocked the way back — measured on device: `chord, headset=false` on every reverse press
  until the guard was split by direction. Unpinning always goes through.
- Feedback is deliberately **none**: no overlay and no notification. A notification was tried
  and dropped on 2026-12-09 — the callback came from the app process, so it only ever appeared
  while the app was alive, which is exactly the case it was not needed for. Removing it also
  removed `POST_NOTIFICATIONS`, the binder listener and the last reason for the app process to
  be involved in a chord at all.
- Lifetime is better than the accessibility service had, not worse. The user service runs as
  uid 2000, so `am force-stop dev.local.audioswitch` does **not** touch it: measured after
  force-stop, the `:route` process still held all 12 `keys-event*` threads and `route-toggle`.
  Only stopping Shizuku ends it, because that kills the parent shell process.
- Manifest after the move requests exactly one permission, `moe.shizuku.manager.permission.API_V23`,
  and declares no accessibility service. Device check the same day: ACLEDA
  (`com.domain.acledabankqr`) reached its own permission prompt and ABA iBank
  (`com.paygo24.ibank`) loaded its full dashboard with no vivo warning — both previously
  refused to open.
- Works on the **lock screen and with the screen off**, user-verified 2026-12-09. Nothing in
  the path touches an activity or an overlay: the keys arrive in `/dev/input`, the toggle runs
  in the shell process, and the audio write goes through `IAudioService`. Not machine-verifiable
  here for the reason above — synthetic keys bypass `/dev/input`, so only a physical press counts.
- Only **one** shell service may read the keys. Shizuku starts a second `:route` when the app
  relaunches after a `force-stop` and does not always retire the first; measured with two live
  processes, both holding 12 reader threads. Two detectors meant one press toggled twice ~0.4 s
  apart and the pin went back where it started — silent, no error. `RouteService` now takes an
  advisory `FileLock` on `/data/local/tmp/audioswitch-chord.lock` and only the holder starts
  `InputKeys`; re-measured after a relaunch, the duplicate came up with **0** reader threads.
  The kernel releases the lock if the holder dies, so no stale-file cleanup is ever needed.

---

## 7. Custom vibration

### 7.1 Model

```kotlin
data class VibrationPattern(
    val id: String,
    val name: String,
    val timings: LongArray,     // ms, off/on alternating
    val amplitudes: IntArray?,  // 1..255, null = default
    val repeat: Int = -1
)
```

### 7.2 Playback

- API 31+: `VibrationManager.getDefaultVibrator()`; older: `getSystemService(Vibrator)`.
- If `hasAmplitudeControl()` is false, fall back to `createWaveform(timings, repeat)`.
- Preview button in the editor; "stop" calls `cancel()`.

### 7.3 Limits

- Applying a pattern to **other apps'** notifications is not possible. Samsung uses the
  privileged `WRITE_PERSONAL_VIBRATION_PROVIDER`; we do not.
- We can set the vibration pattern of **our own** notification channels and export/import patterns
  as JSON for sharing.

---

## 8. Permissions

| Permission | Why | User flow |
|---|---|---|
| `VIBRATE` | pattern playback | install-time |
| `MODIFY_AUDIO_SETTINGS` | audio focus / stream ops | install-time |
| `ACCESS_NOTIFICATION_POLICY` | DND-aware volume changes | settings deep link |
| `POST_NOTIFICATIONS` | foreground service notification | runtime (33+) |
| `FOREGROUND_SERVICE` + `FOREGROUND_SERVICE_SPECIAL_USE` | manner-mode observer | install-time |
| `RECEIVE_BOOT_COMPLETED` | restore state | install-time |
| `BIND_ACCESSIBILITY_SERVICE` | key filtering | accessibility settings |
| `<queries>` launcher intent | app list for per-app volume | none |

No `QUERY_ALL_PACKAGES`, no `RECORD_AUDIO`, no overlay permission in MVP.

---

## 9. Data model (DataStore)

```
manner_mode_enabled: Boolean
manner_mode_saved_volume: Int
manner_mode_saved_muted: Boolean
manner_mode_muted_by_us: Boolean
media_keys_enabled: Boolean
media_keys_long_press_action: String
media_keys_double_press_action: String
per_app_strategy: String            // auto | media_session | root
per_app_volumes: JSON map<pkg, Int>
vibration_patterns: JSON list
```

---

## 10. Build environment

SDK installed at `C:\Tools\android-sdk` (`ANDROID_HOME` / `ANDROID_SDK_ROOT` set at user scope).

```
platform-tools
platforms;android-36
build-tools;36.0.0
```

Project:

```
soundassistant-clone/
  settings.gradle.kts
  build.gradle.kts
  gradle/wrapper/…           Gradle 8.11.1
  app/build.gradle.kts       AGP 8.11.x, Kotlin 2.1.x, Compose BOM
  local.properties           sdk.dir=C\:\\Tools\\android-sdk
```

Commands: `gradlew.bat assembleDebug`, `gradlew.bat installDebug`, `gradlew.bat testDebugUnitTest`.

---

## 11. Milestones

| # | Deliverable | Acceptance |
|---|---|---|
| M0 | Project skeleton builds | `assembleDebug` produces an APK |
| M1 | Settings + DataStore + navigation | toggles persist across restart |
| M2 | Manner mode + foreground observer | mute/restore verified on device across ringer transitions, reboot, and user override |
| M3 | Vibration editor + playback | pattern create/save/preview works with and without amplitude control |
| M4 | Media-key accessibility service | long-press/double-press actions fire; short press passes through |
| M5 | Per-app volume (MediaSession) | volume changes on a supporting media app; unsupported apps labeled |
| M5b | Global output switch (Shizuku/root) | QS tile flips media between speaker and BT; link stays up; calls unaffected |
| M6 | Root strategy (optional) | probe + set volume on a rooted Samsung device; graceful `UNSUPPORTED` elsewhere |
| M7 | Hardening | unit tests for state machine, lint clean, no crashes on API 26–36 |

---

## 12. Risks and open questions

1. **Root API stability.** Samsung's per-app volume surface changes between One UI versions.
   Probe-based dispatch is required; treat failure as expected, not exceptional.
2. **MediaSession coverage.** Many apps expose no remote volume. The UI must set expectations.
3. **Accessibility policy.** Long-press volume interception is an accessibility service; Play
   distribution requires justification. Personal/sideload use is unaffected.
4. **Foreground service type.** `specialUse` needs a Play declaration; for personal use it is fine.
5. **Android 16 changes.** Target 36 enforces edge-to-edge and stricter foreground-service rules;
   test on an API 36 image.
6. **Dual app sound.** Cannot be delivered without root; decide whether to ship the root
   experiment or drop the screen entirely.

---

## 13. Non-goals and legal

- No Samsung code, resources, certificates, or assets are reused.
- No repackaging or redistribution of the original APK.
- Behavior is reimplemented from observed public behavior and public Android APIs.
- Features that require Samsung privileges are documented as unsupported rather than imitated.

---

## 14. Decisions requested

1. Approve MediaSession-only per-app volume for MVP, with root as an optional M6.
2. Confirm accessibility-based key interception is acceptable for your distribution model.
3. Confirm dual-app sound is out of scope (or root-only experiment).
