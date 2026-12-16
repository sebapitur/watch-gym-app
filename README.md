# Wear Rest Timer

A gym rest timer for Wear OS. The target device is a Xiaomi Watch 5. Package: `com.sebastianpitur.wearresttimer`.

## Behavior
- One dark screen. At the top is the set counter (`-1`, `Sets: N`, `↺` reset). In the middle is the countdown ring, with the presets **60s / 90s / 120s** stacked vertically beside it (default 120s). At the bottom are ▶/|| and Reset.
- **On finish:** vibrate once, `Sets += 1`, reset to the selected duration and show "ready". The counter goes up only when the timer finishes, never on start.
- Picking a preset while paused resets to "ready" with the new duration. Presets are disabled while the timer runs.
- **Reliability:** the finish comes from a one-shot exact alarm (`AlarmManager`), so it still fires when the screen sleeps or the app is swiped away. The receiver uses `goAsync()` with an IO coroutine. Running it on the main thread caused an ANR earlier.
- Finishing is idempotent (`TimerStore.finishIfActive`). The alarm receiver and the app reopening can both see the finish, but it is counted once.
- **Energy:** no network, sensors, wake locks or background service. The 1s ticker runs only while the screen is visible.
- **Persistence:** DataStore stores the selected duration, the counter, `endTimeMillis` and the remaining seconds at pause.

## Code
| File | Role |
|---|---|
| `app/src/main/java/.../presentation/TimerScreen.kt` | Compose UI (round screen, 454px / ~227dp) |
| `.../presentation/TimerViewModel.kt` | UI state, start/pause/reset, ticker, restore on reopen |
| `.../data/TimerStore.kt` | DataStore persistence and atomic transitions |
| `.../alarm/RestAlarmReceiver.kt` | Exact alarm scheduling, finish and vibration |
| `.../MainActivity.kt` | Entry point. Test hook: intent extra `test_duration_sec` |
| `app/src/androidTest/.../TimerE2ETest.kt` | 9 Compose E2E tests using real clicks on test tags |

## Toolchain (macOS, CLI only)
- SDK: `/opt/homebrew/share/android-commandlinetools`. `local.properties` (gitignored) points to it.
- JDK 21 is set through `~/.gradle/gradle.properties` (`org.gradle.java.home`). AGP 8.7.3, Kotlin 2.0.21, Gradle wrapper 8.11.1, compile/target SDK 35, min SDK 30.
- Emulator AVD `wearos_5`: 454x454 round, API 34, arm64.

```sh
emulator -avd wearos_5 -no-audio -gpu swiftshader_indirect   # start the emulator
./gradlew :app:assembleDebug --console=plain                  # build
./gradlew :app:connectedDebugAndroidTest --console=plain      # E2E tests (they uninstall the app afterwards)
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.sebastianpitur.wearresttimer/.MainActivity [--ei test_duration_sec 5]
```

## Status
- Emulator: all 9 E2E tests pass. With the app in the background, the timer still finishes and there is no ANR. Manual checks of ↺, pause→preset→resume and the vertical preset layout pass.
- **Not yet tested on the real Xiaomi Watch 5:** haptics, exact-alarm permission behavior, finishing after sleep or swipe-away, reopening while running or after a finish, and how easy ↺ and the presets are to hit.

## Next steps
1. Sideload to the watch and run the checks above.
2. If the watch blocks exact alarms, fall back to `setAlarmClock()` or prompt for the permission.
3. Polish the UX after the device test: button sizes, haptic strength, maybe an ambient mode.
