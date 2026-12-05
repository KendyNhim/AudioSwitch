# Revers engineer

File-based project for the Sound Assistant reverse-engineering and clone.
Status: **brainstorm** (no build yet).

## Goal

On a vivo phone running OriginOS 7 (China ROM), switch phone media output between the
phone speaker and a connected Bluetooth headset **in one tap**, without disconnecting the
headset. Calls keep going to the headset.

Not the goal: per-app pinning as the primary control. That is vivo's 定向播音 and Samsung's
Separate app sound; flipping it means editing a list, which is the friction we are removing.

## What we know

- Samsung's APK (`com.samsung.android.soundassistant` 8.5.00.2) never routes audio itself.
  It calls hidden `SemSoundAssistantManager` methods (`setMultiSoundOn`,
  `setMultiSoundTargetDevice`, `setDefaultSoundOutputDevice`) plus a virtual
  `STREAM_MULTI_SOUND`; state is kept in `Settings.System` (`multisound_app`,
  `multisound_devicetype`). Full evidence in `docs/SPEC.md` §4.5.
- Samsung's volume panel has a one-tap **main output** switch, separate from the per-app list
  (`MAIN_OUTPUT_DEVICE` in `w5/b.java`).
- vivo OriginOS 7 has the per-app feature natively (**双路定向播音**: 设置 > 声音与振动 >
  音质音效 > 定向播音 > 从手机扬声器播放) and per-app volume (应用音量单独调节), but no
  quick tile for either.
- The portable one-tap switch is AOSP's hidden
  `AudioManager.setPreferredDeviceForStrategy(STRATEGY_MEDIA, speaker)` /
  `removePreferredDeviceForStrategy(STRATEGY_MEDIA)`. It needs `MODIFY_AUDIO_ROUTING`, which
  AOSP grants to the Shell UID — so Shizuku can call it; root also can.

## Decisions so far

- Clean-room reimplementation. No Samsung code, resources, or signatures.
- Primary control: Quick Settings tile (speaker ⇄ Bluetooth). Per-app screen is secondary.
- Backends behind one interface: Shizuku, root, Samsung native, unsupported.

## Answered on the device (2026-12-05)

Target: vivo V2366GA, OriginOS 7.0, Android 17 / SDK 37, `user` build, no root.

- `setPreferredDevicesForStrategy(STRATEGY_MEDIA, speaker)` from uid 2000 moved live media
  `0x80 (A2DP) → 0x2 (SPEAKER)`; `removePreferredDevicesForStrategy` moved it back.
- A2DP stayed connected, HFP/SCO untouched.
- No "This phone" entry in this ROM's media output switcher, so the API is the only route.
- Runtime: **Shizuku** (shell UID holds `MODIFY_AUDIO_ROUTING`). No root needed.

## Layout

```
Revers engineer/
  PROJECT.md            this file
  docs/
    DESIGN.md           the chosen design + device evidence
    SPEC.md             APK evidence, feasibility matrix, architecture, milestones
  probe/
    Route.java          shell-side routing probe (javac + d8 + app_process)
```

## Next

1. Approve `docs/DESIGN.md`.
2. Write the implementation plan.
3. Build M1: app skeleton + Shizuku UserService + tile.
