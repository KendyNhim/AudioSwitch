# Design — one-tap audio output switch

Target: vivo V2366GA, OriginOS 7.0 (China), Android 17 / SDK 37, `user` build (no root).

## Problem

Move the phone's media between the phone speaker and a connected Bluetooth headset in one tap.
The headset must stay connected to the phone (calls keep going to it) and to a PC.

Not the problem: per-app pinning. vivo's 定向播音 and Samsung's Separate app sound both require
editing a list, which is the friction being removed.

## Proven on the device

Harness: `probe/Route.java` → `javac` → `d8` → `app_process` as uid 2000.

```
setPreferredDevicesForStrategy(STRATEGY_MEDIA=0,
    [AudioDeviceAttributes(ROLE_OUTPUT=2, TYPE_BUILTIN_SPEAKER=2, "")])
removePreferredDevicesForStrategy(STRATEGY_MEDIA=0)
```

Observed:

| call | AudioFlinger |
|---|---|
| set speaker | `16:07:31.520 patch 0x80 (A2DP) → 0x2 (SPEAKER)` |
| remove | `16:07:28.316 patch 0x2 → 0x80 (A2DP)` |

- Already-playing media moves immediately, not just the next track.
- A2DP stayed `STATE_CONNECTED`; SCO/HFP untouched, so calls are unaffected.
- `getPreferredDevicesForStrategy(0)` reads back the current override, so state is observable.
- No "This phone" entry exists in this ROM's media output switcher — the API is the only route.

## Architecture

Three parts, no system app, no root.

1. **App** (Kotlin, normal uid): Quick Settings tile, one status screen.
2. **UserService** (AIDL, started by Shizuku, runs as shell uid): `setSpeaker()`, `setDefault()`,
   `getCurrent()`. Same reflection calls as the probe.
3. **Tile**: reads `getCurrent()` and toggles. Never caches state.

Backend order at startup: Shizuku → root (`su -c app_process`, same dex) → unavailable.
On this device only Shizuku applies.

Why Shizuku: the app cannot hold `MODIFY_AUDIO_ROUTING` (signature|privileged), but the shell UID
does, because `com.android.shell` is platform-signed. Shizuku runs code as that UID. Verified by
running the exact call as uid 2000.

## Behaviour

- Only `STRATEGY_MEDIA` is overridden. `STRATEGY_PHONE` is not, so ringtone/call routing is unchanged.
- The override is not persisted by the system across reboot or device changes. The app re-applies on
  tap and reports the real state from `getCurrent()`, so a stale tile is impossible.
- Volumes are per-device and are not touched by the switch.
- Headset disconnects while pinned to speaker: harmless, media stays on the speaker.
- Shizuku dies on reboot: tile shows "unavailable" and opens Shizuku to restart, rather than lying.

## Risks

- A future OEM build may accept the call but ignore the preference. Detect by reading back
  `getCurrent()` after setting; if it does not stick, report unsupported instead of pretending.
- Hidden-API access: fine from Shizuku's shell process (not an app process). Would break if a future
  Shizuku runs the service inside an app process.
- Nothing here is vivo-specific, so the same build should work on Samsung/stock Android — untested.

## Milestones

- **M0** — probe on target device. Done, evidence above.
- **M1** — app skeleton + Shizuku UserService + tile toggle.
- **M2** — state screen: current output, backend status, revert, Shizuku setup link.
- **M3** — polish: widget, long-press action, tile label/icon states.

Out of scope until asked: per-app volume, manner mode, media-key shortcuts, custom vibration.
