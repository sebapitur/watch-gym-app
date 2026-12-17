# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

A gym rest timer for Wear OS (main target: Xiaomi Watch 5) and Android phones, in Kotlin and Jetpack Compose. `README.md` is the detailed spec: it records the intended behavior, why it is that way, and what has been checked on real devices. Read its Behavior section before changing behavior, and update it in the same change.

## Commands

```sh
./gradlew :app:assembleDebug --console=plain          # debug APK
./gradlew :app:testDebugUnitTest --console=plain      # all unit tests (JVM, Robolectric; no device needed)
./gradlew :app:testDebugUnitTest --tests '*TimerStoreTest'                                # one class
./gradlew :app:testDebugUnitTest --tests '*TimerViewModelTest.presets_selectWhileIdle'    # one test
./gradlew :app:lintDebug --console=plain              # lint (not run by CI or the pre-commit hook)

# E2E tests: run on EVERY connected device and uninstall the app afterwards.
# Set ANDROID_SERIAL to limit them to one device.
emulator -avd wearos_5 -no-audio -gpu swiftshader_indirect    # watch emulator; phone_35 is the phone one
ANDROID_SERIAL=emulator-5554 ./gradlew :app:connectedDebugAndroidTest --console=plain
./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class=com.sebastianpitur.wearresttimer.TimerE2ETest#coldLaunch_showsDefaultState

# Run by hand with a 5 s timer
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.sebastianpitur.wearresttimer/.MainActivity --ei test_duration_sec 5
```

- `android:required="false"` on the watch feature in the manifest is deliberate (the APK also installs on phones), so its lint error is suppressed there. Don't "fix" it by removing the attribute.
- The pre-commit hook (`.githooks/pre-commit`, enabled with `git config core.hooksPath .githooks`) runs the unit and E2E tests when a commit touches `app/` or the build files, and refuses the commit if no device is connected. `SKIP_E2E=1 git commit ...` runs only the unit tests.
- CI runs the unit tests only, so E2E failures show up only locally. It builds a debug APK on pull requests and a signed release APK on `main`.

## Architecture

**One APK, two UIs.** `MainActivity` checks `FEATURE_WATCH` and shows `TimerScreen` (Wear Compose Material) or `PhoneTimerScreen` (Material 3). Both use the same `TimerViewModel`, texts and test tags, and the same E2E tests run against both, so a UI change usually has to be made in both. Wear-only APIs such as `AmbientLifecycleObserver` crash on phones and must stay behind the watch check.

**`TimerStore` (DataStore) is the source of truth, and nothing counts down in the background.** A running rest is just a stored `endTimeMillis`; a paused one is `remainingSecAtPause`. Each transition (start, pause, finish, reset, select preset) is a single `edit` that also clears the fields that no longer apply. Three independent parts work from that state:

1. `TimerViewModel` collects the store, mirrors it into `TimerUiState`, and runs a 1 s ticker for display. On resume and on leaving ambient mode it recomputes from the stored end time.
2. `RestAlarmReceiver` is fired by an exact alarm at the end time, also with the screen off or the app closed.
3. `TimerNotification.update(context, state)` renders the notification from a `TimerState`. The ViewModel's collector calls it on every store change, and the receiver calls it after a finish, when the app may be closed.

**A finish can be seen by the ticker, the receiver and a reopened app at once.** `TimerStore.finishIfActive(expectedEnd)` makes sure the set is counted only once. The vibration and the phone's bell belong to the receiver alone, whichever path counted the set (the only other bell is the volume slider's preview, `Bell.preview`). Moving them to "whoever finished first" is what once made the watch go silent. This relies on pause, reset and preset changes cancelling the alarm, so any new way to stop a rest must call `RestAlarmReceiver.cancel` too.

**Workout session (watch).** `TimerState.sessionEndMillis()` derives the session from the last timer activity plus 15 minutes. While it is active, two things keep the app open: `AmbientLifecycleObserver` (shows `AmbientTimerScreen`) and an Ongoing Activity attached to the notification, which expires through the notification's `setTimeoutAfter`. On phones the notification shows only while a rest is running or paused.

**The stored `counter` is the number of finished rests, not the number on screen.** Always display it through `shownSets()` (counter + 1).

## Tests

- `TimerViewModelTest` covers the same scenarios as `TimerE2ETest` at ViewModel level, so CI still checks them. Keep the two in step.
- The DataStore is process-wide: unit tests reset it with `resetForTest()` and E2E tests with `clearTimerStore()`. Both go through `TimerStore.reset()`, so a new stored field must be cleared there or in those helpers. Settings that Reset must keep (preset, bell volume, vibrate only) belong in the helpers.
- In ViewModel tests, use the `eventually { }` helper instead of sleeping: the ViewModel runs on Robolectric's main looper and DataStore on its own IO thread.
- `WorkoutSessionTest` switches between watch and phone by setting `FEATURE_WATCH` on the shadow package manager.
- Tests don't check that the device actually vibrates. Check that with `adb shell dumpsys vibrator_manager` after a finish.

## Toolchain

JDK 21 is set in `~/.gradle/gradle.properties` and the SDK path in `local.properties` (gitignored). Robolectric is pinned to SDK 34 in `app/src/test/resources/robolectric.properties`. Versions live in `gradle/libs.versions.toml`.
