# Wear Rest Timer — Progress / Handoff

This file captures progress and decisions so work can continue in a new session.

## Project summary
- **App:** Wear OS gym rest timer for Xiaomi Watch 5.
- **Workspace:** `/Users/sebastianpitur/Documents/personal/watch-app`
- **Package / app ID:** `com.sebastianpitur.wearresttimer`
- **Plan (saved):** `/Users/sebastianpitur/.opencode/plan/wear-rest-timer.md`
- **Original plan doc (in repo):** `DOC-20261215-WA0003.md`

## Confirmed decisions
- **Target device:** Xiaomi Watch 5 (Wear OS).
- **Default duration:** 120 seconds.
- **Presets:** 60s / 90s / 120s.
- **Counter rule:** increment when the timer **finishes** (not on start).
- **On finish:** vibrate once, `counter += 1`, auto-reset remaining to selected duration, state becomes ready.
- **Reliability requirement:** timer finish must still happen if the watch screen sleeps or the app is swiped away (dismissed).
- **Energy approach:** no network, no sensors, no continuous polling, no long-running background service, no always-on wake lock. A **one-shot exact alarm** (`AlarmManager`) is allowed as an efficient mechanism to deliver the finish on time.
- **Reopen behavior:** restore running timer from saved `endTimeMillis` (show live remaining). If it already finished while away, finish is handled once (idempotent) and app shows ready with updated counter.
- **Persistence:** local only (DataStore/Preferences): selected duration, counter, `endTimeMillis` (nullable), paused remaining/minimal running state.
- **Project location:** scaffold in current macOS workspace (`/Users/sebastianpitur/Documents/personal/watch-app`), not the Termux path from the original plan.
- **Package name:** `com.sebastianpitur.wearresttimer` (personal namespace).

## Global OpenCode config changes (applies across projects)
These were made outside this repo, in `~/.config/opencode/`:

1. **One-question rule** (created earlier in session)
   - File: `~/.config/opencode/instructions/one-question.md`
   - Content/rule: ask exactly one question at a time; if multiple clarifications needed, ask the most important first; when using `question` tool include only one question per call.
   - Wired in `~/.config/opencode/opencode.jsonc` via:
     ```jsonc
     "instructions": [
       "~/.config/opencode/instructions/one-question.md",
       "~/.config/opencode/instructions/prefer-cheaper-subagents.md"
     ],
     ```

2. **Prefer cheaper subagents rule**
   - File: `~/.config/opencode/instructions/prefer-cheaper-subagents.md`
   - Rule: delegate clear/well-scoped tasks to cheaper/faster subagents; use stronger models only for ambiguous/complex/high-risk work; split clear parts to cheaper subagents when possible.

## Project-only OpenCode config (in repo)
- File: `.opencode/opencode.jsonc` (committed)
- Purpose: restrict this workspace to OpenCode-provider models only (e.g. Big Pickle / DeepSeek / other OpenCode free models), per user request.
- Current content:
  ```jsonc
  {
    "$schema": "https://opencode.ai/config.json",
    "policies": [
      { "action": "provider.use", "resource": "*", "effect": "deny" },
      { "action": "provider.use", "resource": "opencode", "effect": "allow" },
      { "action": "provider.use", "resource": "opencode-go", "effect": "allow" }
    ]
  }
  ```
- Note: this blocks non-OpenCode providers; it does not separately filter paid vs free models within the allowed OpenCode providers.

## Implementation progress (completed)
Git repo initialized and initial commit created:
- **Commit:** `f235a8d` — `Initial Wear OS rest timer app scaffold`
- **Branch:** `main` (root commit)

### Files created
- `.gitignore`
- `.opencode/opencode.jsonc`
- `DOC-20261215-WA0003.md` (original plan, already present)
- `build.gradle.kts`
- `settings.gradle.kts`
- `gradle.properties`
- `gradle/libs.versions.toml`
- `app/build.gradle.kts`
- `app/proguard-rules.pro`
- `app/src/main/AndroidManifest.xml`
- `app/src/main/java/com/sebastianpitur/wearresttimer/MainActivity.kt`
- `app/src/main/java/com/sebastianpitur/wearresttimer/presentation/TimerScreen.kt`
- `app/src/main/java/com/sebastianpitur/wearresttimer/presentation/TimerViewModel.kt`
- `app/src/main/java/com/sebastianpitur/wearresttimer/data/TimerStore.kt`
- `app/src/main/java/com/sebastianpitur/wearresttimer/alarm/RestAlarmReceiver.kt`
- `app/src/main/res/values/strings.xml`
- `app/src/main/res/drawable/ic_launcher.xml`

### What the code does
- **UI (`TimerScreen.kt`):** dark/OLED-friendly single screen with `mm:ss` countdown, circular progress ring, presets `60/90/120` (default 120), Start/Pause/Resume button, Reset timer button, `Sets: N` with `-1` and reset.
- **ViewModel (`TimerViewModel.kt`):** holds UI state; starts by scheduling exact alarm and persisting `endTimeMillis`; 1s ticker only while active/visible; pause cancels alarm and stores remaining; reset clears running state; restores state from DataStore on launch/resume.
- **Persistence (`TimerStore.kt`):** DataStore preferences for `selectedDurationSec`, `counter`, `endTimeMillis`, `remainingSecAtPause`; idempotent `finishIfActive()` to avoid double-counting.
- **Alarm/finish (`RestAlarmReceiver.kt`):** receives one-shot alarm, idempotently marks finish in store, vibrates once (250ms). Schedules via `setExactAndAllowWhileIdle` when exact alarms permitted, fallback to `setAndAllowWhileIdle`.
- **Manifest:** standalone wearable app, launcher activity, receiver, permissions: `VIBRATE`, `USE_EXACT_ALARM`, `SCHEDULE_EXACT_ALARM`.

## Local toolchain setup (this Mac, CLI-only)
Installed and configured on 2026-12-16 (Apple Silicon macOS, user chose no Android Studio):
- Homebrew cask `android-commandlinetools` → SDK root `/opt/homebrew/share/android-commandlinetools` (`sdkmanager`, `avdmanager` on PATH).
- Homebrew `gradle@8` (8.14.9) for wrapper generation; Gradle wrapper added to repo pinned to **8.11.1**.
- SDK packages: `platform-tools`, `platforms;android-35`, `build-tools;35.0.0`, `emulator`, `system-images;android-34;android-wear;arm64-v8a` (Wear OS 5).
- `~/.zshrc` now exports `ANDROID_HOME`, `ANDROID_SDK_ROOT`, and adds `cmdline-tools`, `platform-tools`, `emulator` to `PATH`.
- `~/.gradle/gradle.properties` sets `org.gradle.java.home=/opt/homebrew/opt/openjdk@21` (AGP 8.7 / Kotlin 2.0 need JDK 21; shell default remains JDK 25).
- `local.properties` (gitignored) sets `sdk.dir=/opt/homebrew/share/android-commandlinetools`.
- AVD `wearos_5` created from `wearos_large_round` (454x454 round, API 34 / Wear OS 5).

Useful commands:
- Build: `./gradlew :app:assembleDebug`
- Start emulator: `emulator -avd wearos_5 -no-audio -gpu swiftshader_indirect`
- Install/launch: `adb install -r app/build/outputs/apk/debug/app-debug.apk` then `adb shell am start -n com.sebastianpitur.wearresttimer/.MainActivity`

## Verification status (updated 2026-12-16)
- **Build succeeds**: `./gradlew :app:assembleDebug` → `BUILD SUCCESSFUL`.
- Fixed one compile error: `TimerStore.kt` data-class default used unqualified `DEFAULT_DURATION_SEC`; now `TimerStore.DEFAULT_DURATION_SEC`.
- **Emulator smoke test passed**: app installed and launched on `wearos_5`; UI shows `2:00` / `ready` / `Sets: 0` / presets. Tapping Start changed state to `resting` with live countdown; Reset restored `ready`.
- **Bug-fix session (2026-12-16):** fixed receiver ANR, pause→preset→resume, counter-reset UX; E2E suite 9/9 green (`./gradlew :app:connectedDebugAndroidTest`).
- Still untested on real Xiaomi Watch 5: haptics, exact-alarm permission behavior, sleep/swipe-away finish, idempotency under real conditions.

## Important implementation notes / risks to check next
- **Exact alarm permission on watch:** confirm behavior on Xiaomi Watch 5 (Wear OS 3+). `SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM` handling may vary; may need `setAlarmClock()` fallback or permission UX.
- **Idempotency:** finish can be triggered by alarm receiver or by app reopen/resume path; `finishIfActive()` is intended to prevent double increment. Needs real-world validation.
- **Receiver execution:** ~~`runBlocking`~~ replaced with `goAsync()` + IO coroutine (fixed an ANR on finish); verified no ANR on emulator.
- **Vibration:** uses `VibrationEffect.createOneShot(250, DEFAULT_AMPLITUDE)`; confirm feel on device.
- **Pause state:** when paused, alarm is canceled and remaining seconds stored; resume reschedules a new end time.
- **UI polish:** minimal Compose/Wear Material UI; may need sizing/touch tweaks on real watch (round screen).
- **Gradle/AGP versions:** scaffold uses AGP `8.7.3`, Kotlin `2.0.21`, Wear Compose material `1.4.0`, compile/target SDK 35, min SDK 30. Confirm compatibility with local Android Studio/SDK.
- **Gradle wrapper:** generated and pinned to Gradle 8.11.1 (see toolchain section above).

## Suggested next steps
1. ~~Set up SDK + Gradle + emulator on this Mac.~~ Done (see above).
2. ~~Generate Gradle wrapper and build.~~ Done; APK builds successfully.
3. Continue testing on the emulator (finish/counter, presets, pause/resume, screen sleep) before device testing.
4. Sideload to Xiaomi Watch 5 and test:
   - start/pause/resume/reset
   - presets 60/90/120
   - counter +1 only on finish; `-1`/reset counter
   - finish while app open
   - finish after screen sleeps
   - finish after swiping app away
   - reopen during running timer (remaining restored)
   - reopen after finish happened while away (counted once, ready state)
5. Adjust exact-alarm strategy/permissions if Xiaomi Watch 5 blocks exact alarms.
6. Consider small UX tweaks after device test (button sizes, colors, haptics, ambient behavior if desired).
7. Commit follow-up fixes (repo already has initial commit).
