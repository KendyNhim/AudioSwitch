# Audio Output Switch Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A Quick Settings tile that moves phone media between the phone speaker and the connected Bluetooth headset in one tap, leaving the headset connected and calls on the headset.

**Architecture:** The app is an unprivileged UI. A Shizuku user service, which runs as the shell UID, holds the audio-routing call. The tile reads the real routing state from the audio service on every tap and applies the opposite, never caching it.

**Tech Stack:** Kotlin, Android Gradle Plugin 8.7.3, Gradle 8.9, minSdk 31 / compileSdk 35 / targetSdk 35, Shizuku API 13.1.5 (`api` + `provider`), JUnit4 for JVM tests.

**Spec:** `docs/DESIGN.md`

## Global Constraints

- Package: `dev.local.audioswitch`. App label: `Audio Switch`.
- `minSdk 31`, `compileSdk 35`, `targetSdk 35`. The device runs API 37, but 35 is enough — no 36/37 API is used.
- Build environment, already installed: `ANDROID_HOME=C:\Tools\android-sdk` (platform 35, build-tools 35.0.0), Gradle 8.9 at `C:\Tools\gradle-8.9\bin\gradle.bat`, JDK 21. `local.properties` must contain `sdk.dir=C:\\Tools\\android-sdk`. Android Studio is not installed; do not use its wizard.
- adb is `C:\Tools\android-sdk\platform-tools\adb.exe`; use that full path, PATH may be stale. The target phone is already attached and authorized.
- Shizuku artifacts exactly `dev.rikka.shizuku:api:13.1.5` and `dev.rikka.shizuku:provider:13.1.5`.
- Speaker device is `AudioDeviceAttributes(role=2, type=2, address="")`.
- Only `STRATEGY_MEDIA` (0) may be overridden. `STRATEGY_PHONE` (1) must never be touched.
- Route state is always read back from `getPreferredDevicesForStrategy(0)`; never cached, never stored.
- Out of scope: per-app routing, per-app volume, manner mode, media-key shortcuts, custom vibration.
- Prerequisite for Task 5 only: Shizuku installed on the phone and started.

## Review Focus

- **Shizuku missing or permission denied** — the tile must show "Unavailable" and open Shizuku, never silently do nothing.
- **Headset disconnects while pinned to speaker** — media stays on the speaker, no crash, next read still reports `SPEAKER`.
- **Call arrives while pinned to speaker** — call audio must still go to the headset; `STRATEGY_PHONE` is never overridden.
- **Phone reboot** — the system drops the override, so the first read after boot must report `DEFAULT`, not a stale `SPEAKER`.
- **Rapid tile taps** — the two binder round-trips must not interleave; the final state must match the number of taps.

---

### Task 1: Buildable project skeleton

**Files:**
- Create: `.gitignore`, `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, `gradle/wrapper/*`, `gradlew*`
- Create: `app/build.gradle.kts`, `app/src/main/AndroidManifest.xml`
- Create: `app/src/main/java/dev/local/audioswitch/MainActivity.kt` (empty activity showing "Audio Switch")

**Interfaces:**
- Consumes: nothing.
- Produces: a working `:app` module and Gradle wrapper that later tasks add to.

- [ ] **Step 1: Write the Gradle files by hand**

Run `git init` in the project root, then write: `settings.gradle.kts` (`pluginManagement` + `dependencyResolutionManagement` using `google()` and `mavenCentral()`, `include(":app")`), root `build.gradle.kts` with `plugins { id("com.android.application") version "8.7.3" apply false }`, `gradle.properties` with `android.useAndroidX=true` and `org.gradle.jvmargs=-Xmx2g`, and `local.properties` with `sdk.dir=C:\\Tools\\android-sdk`.

- [ ] **Step 2: Configure the app module**

`app/build.gradle.kts`: `namespace` and `applicationId` both `dev.local.audioswitch`, `minSdk = 31`, `compileSdk = 35`, `targetSdk = 35`, `buildFeatures { aidl = true }`, Java/Kotlin target 17, and dependencies `dev.rikka.shizuku:api:13.1.5`, `dev.rikka.shizuku:provider:13.1.5`, `testImplementation("junit:junit:4.13.2")`. Add a minimal `AndroidManifest.xml` and a `MainActivity` showing the text "Audio Switch".

- [ ] **Step 3: Generate the wrapper and build**

Run: `C:\Tools\gradle-8.9\bin\gradle.bat wrapper --gradle-version 8.9`
Then run: `.\gradlew.bat assembleDebug`
Expected: `BUILD SUCCESSFUL`, APK at `app/build/outputs/apk/debug/app-debug.apk`.

- [ ] **Step 4: Verify it installs**

Run: `adb install -r app/build/outputs/apk/debug/app-debug.apk`
Expected: `Success`. Launching the app shows a screen with the text "Audio Switch".

- [ ] **Step 5: Commit**

```bash
git add -A
git commit -m "chore: android project skeleton"
```

---

### Task 2: Toggle logic, pure and testable

**Files:**
- Create: `app/src/main/java/dev/local/audioswitch/RouteState.kt`
- Create: `app/src/main/java/dev/local/audioswitch/RouteBridge.kt`
- Create: `app/src/main/java/dev/local/audioswitch/RouteController.kt`
- Test: `app/src/test/java/dev/local/audioswitch/RouteControllerTest.kt`

**Interfaces:**
- Consumes: nothing.
- Produces:
  - `enum class RouteState { DEFAULT, SPEAKER, UNKNOWN }` with `fun toggleTarget(): RouteState`
  - `interface RouteBridge { fun current(): RouteState; fun apply(target: RouteState): Boolean }`
  - `class RouteController(bridge: RouteBridge) { @Synchronized fun toggle(): RouteState }`

- [ ] **Step 1: Write the failing test**

```kotlin
class RouteControllerTest {
    private class Fake(var state: RouteState, var ok: Boolean = true) : RouteBridge {
        val applied = mutableListOf<RouteState>()
        override fun current() = state
        override fun apply(target: RouteState): Boolean {
            applied += target
            if (ok) state = target
            return ok
        }
    }

    @Test fun `default toggles to speaker`() =
        assertEquals(RouteState.SPEAKER, RouteState.DEFAULT.toggleTarget())

    @Test fun `speaker toggles to default`() =
        assertEquals(RouteState.DEFAULT, RouteState.SPEAKER.toggleTarget())

    @Test fun `unknown toggles to speaker`() =
        assertEquals(RouteState.SPEAKER, RouteState.UNKNOWN.toggleTarget())

    @Test fun `toggle applies the target and reports it`() {
        val bridge = Fake(RouteState.DEFAULT)
        assertEquals(RouteState.SPEAKER, RouteController(bridge).toggle())
        assertEquals(listOf(RouteState.SPEAKER), bridge.applied)
    }

    @Test fun `two toggles return to the starting state`() {
        val bridge = Fake(RouteState.DEFAULT)
        val controller = RouteController(bridge)
        controller.toggle()
        assertEquals(RouteState.DEFAULT, controller.toggle())
        assertEquals(listOf(RouteState.SPEAKER, RouteState.DEFAULT), bridge.applied)
    }

    @Test fun `failed apply reports unknown`() {
        val bridge = Fake(RouteState.DEFAULT, ok = false)
        assertEquals(RouteState.UNKNOWN, RouteController(bridge).toggle())
    }
}
```

- [ ] **Step 2: Run test to verify it fails**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests '*RouteControllerTest*'`
Expected: FAIL — `RouteState` / `RouteBridge` / `RouteController` unresolved.

- [ ] **Step 3: Implement the three types**

`RouteState.toggleTarget()`: `DEFAULT -> SPEAKER`, `SPEAKER -> DEFAULT`, `UNKNOWN -> SPEAKER`.

`RouteController.toggle()`: read `bridge.current()`, compute `toggleTarget()`, `bridge.apply(target)`, return `target` on success and `RouteState.UNKNOWN` on failure. `@Synchronized` is what serializes rapid taps.

- [ ] **Step 4: Run test to verify it passes**

Run: `.\gradlew.bat :app:testDebugUnitTest --tests '*RouteControllerTest*'`
Expected: PASS, 6 tests.

- [ ] **Step 5: Commit**

```bash
git add app/src
git commit -m "feat: route state and toggle logic"
```

---

### Task 3: The privileged side

**Files:**
- Create: `app/src/main/java/dev/local/audioswitch/AudioStrategy.kt`
- Create: `app/src/main/aidl/dev/local/audioswitch/IRouteService.aidl`
- Create: `app/src/main/java/dev/local/audioswitch/RouteService.kt`
- Create: `app/src/main/java/dev/local/audioswitch/ShizukuRouteBridge.kt`
- Modify: `app/src/main/AndroidManifest.xml`

**Interfaces:**
- Consumes: `RouteState`, `RouteBridge` from Task 2.
- Produces:
  - `object AudioStrategy { fun setSpeaker(): Boolean; fun setDefault(): Boolean; fun current(): RouteState }`
  - `interface IRouteService { boolean setSpeaker(); boolean setDefault(); int getState(); }` (state: 0 DEFAULT, 1 SPEAKER, 2 UNKNOWN)
  - `class RouteService : IRouteService.Stub()` with `fun destroy()`
  - `class ShizukuRouteBridge(context: Context) : RouteBridge`

- [ ] **Step 1: Write `AudioStrategy` as a direct port of `probe/Route.java`**

Exact calls, all by reflection, no compile-time android.media dependency:

- service handle: `ServiceManager.getService("audio")` → `IAudioService$Stub.asInterface(IBinder)`
- set: `IAudioService.setPreferredDevicesForStrategy(0, listOf(AudioDeviceAttributes(2, 2, "")))`, falling back to `setPreferredDeviceForStrategy(0, device)` when only the singular form exists
- clear: `IAudioService.removePreferredDevicesForStrategy(0)`, same singular fallback
- read: `getPreferredDevicesForStrategy(0)`; non-empty containing type 2 → `SPEAKER`, empty → `DEFAULT`, exception → `UNKNOWN`
- `setSpeaker()` / `setDefault()` return true only if the read-back matches afterwards

`AudioDeviceAttributes` is built via `getConstructor(Int::class.java, Int::class.java, String::class.java)`; if no constructor matches, return `UNKNOWN` rather than throwing.

- [ ] **Step 2: Add the AIDL interface**

`IRouteService.aidl` with exactly the three methods above, in `app/src/main/aidl/dev/local/audioswitch/`.

- [ ] **Step 3: Implement `RouteService`**

`IRouteService.Stub()` delegating to `AudioStrategy`, mapping `RouteState` to the int codes, plus an empty `destroy()` that Shizuku calls on teardown.

- [ ] **Step 4: Implement `ShizukuRouteBridge`**

Holds the bound `IRouteService`. `current()` and `apply(target)` return `RouteState.UNKNOWN` / `false` when the binder is null, so a dead Shizuku degrades to "Unavailable" instead of crashing. Bind with `Shizuku.bindUserService` and a `UserServiceArgs(ComponentName(context, RouteService::class.java)).daemon(false).processNameSuffix("route").debuggable(false).version(1)`.

- [ ] **Step 5: Declare the Shizuku provider**

Add to the manifest, with `android:authorities="${applicationId}.shizuku"`, `android:exported="true"`, `android:permission="android.permission.INTERACT_ACROSS_USERS_FULL"`, `android:name="rikka.shizuku.ShizukuProvider"`.

- [ ] **Step 6: Verify it compiles**

Run: `.\gradlew.bat assembleDebug`
Expected: `BUILD SUCCESSFUL`, and `app/build/generated/aidl_source_output_dir/.../IRouteService.java` exists.

- [ ] **Step 7: Commit**

```bash
git add app/src app/build.gradle.kts
git commit -m "feat: audio strategy call behind a shizuku user service"
```

---

### Task 4: Tile and status screen

**Files:**
- Create: `app/src/main/java/dev/local/audioswitch/RouteTileService.kt`
- Create: `app/src/main/res/xml/tile_route.xml`
- Create: `app/src/main/res/layout/activity_main.xml`
- Modify: `app/src/main/java/dev/local/audioswitch/MainActivity.kt`
- Modify: `app/src/main/AndroidManifest.xml`

**Interfaces:**
- Consumes: `RouteController`, `ShizukuRouteBridge`, `RouteState`.
- Produces: the shipped UI.

- [ ] **Step 1: Add the tile service**

`class RouteTileService : TileService()`. In `onStartListening()` set the label from the current state: `SPEAKER` → "Speaker", `DEFAULT` → "Headphones", `UNKNOWN` → "Unavailable". In `onClick()` run `RouteController(bridge).toggle()` off the main thread, then update the label to the returned state. When the state is `UNKNOWN` and Shizuku is not running, open the Shizuku app (`moe.shizuku.privileged.api`) instead of toggling.

- [ ] **Step 2: Request Shizuku permission from the activity**

`MainActivity` shows the current state, a Toggle button, and a Setup button. Toggle runs the same `RouteController`. Setup calls `Shizuku.requestPermission(0)` when Shizuku is running, or opens the Shizuku app when it is not. Register `Shizuku.addRequestPermissionResultListener` and refresh on result.

- [ ] **Step 3: Verify on device**

Run: `.\gradlew.bat installDebug`, then pull down Quick Settings → edit tiles → add "Audio Switch".
Expected: the tile appears and shows "Headphones" with the headset connected.

- [ ] **Step 4: Commit**

```bash
git add app/src
git commit -m "feat: quick settings tile and status screen"
```

---

### Task 5: Device acceptance

**Files:**
- Create: `README.md`

**Interfaces:**
- Consumes: everything above.
- Produces: proof the feature works on `V2366GA`, OriginOS 7.

- [ ] **Step 1: Start Shizuku**

Install Shizuku from its official release, enable Wireless debugging, then either start it from inside the app or run `adb shell sh /storage/emulated/0/Android/data/moe.shizuku.privileged.api/start.sh`.
Expected: Shizuku shows "Running".

- [ ] **Step 2: Grant and toggle**

Play music on the phone with the headset connected. Tap the tile.
Expected: audio moves to the phone speaker; `adb shell dumpsys media.audio_flinger | grep 'Output devices'` shows `0x2 (AUDIO_DEVICE_OUT_SPEAKER)` for the media thread. Tap again → `0x80 (AUDIO_DEVICE_OUT_BLUETOOTH_A2DP)`.

- [ ] **Step 3: Verify the headset stayed connected**

Run: `adb shell dumpsys bluetooth_manager | grep -i "A2DP connection state"`
Expected: `STATE_CONNECTED` both before and after each toggle.

- [ ] **Step 4: Verify calls are untouched**

While pinned to the speaker, call the phone from another device.
Expected: the ringtone and call audio use the headset, not the speaker. `adb shell dumpsys audio | grep -i 'Active communication device'` names the headset during the call.

- [ ] **Step 5: Verify the reboot behaviour**

Reboot the phone with the headset connected. Open the tile.
Expected: it reads "Headphones" (state `DEFAULT`), proving nothing is cached.

- [ ] **Step 6: Verify degradation**

Force-stop Shizuku, then tap the tile.
Expected: the tile reads "Unavailable" and opens Shizuku; nothing crashes.

- [ ] **Step 7: Write `README.md`**

State the requirement (Shizuku running), the one-tap behaviour, the limitation (media only; calls unaffected), and the `probe/Route.java` harness as the fallback when the app is unavailable.

- [ ] **Step 8: Commit**

```bash
git add README.md
git commit -m "docs: usage and acceptance results"
```
