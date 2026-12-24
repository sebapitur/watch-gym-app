# Wear Rest Timer

A gym rest timer for Wear OS and Android phones. The main target is a Xiaomi Watch 5. Package: `com.sebastianpitur.wearresttimer`.

The same APK installs on both. The manifest marks `android.hardware.type.watch` and the `com.google.android.wearable` library as not required. `MainActivity` checks `FEATURE_WATCH` and shows `TimerScreen` (round watch layout) or `PhoneTimerScreen` (portrait phone layout with Material 3 controls). Both screens share the ViewModel, store, alarm receiver and test tags, so the behavior below applies to both. The theme is `AppTheme`: `Theme.DeviceDefault.NoActionBar` on phones, with a `values-watch` override that keeps `Theme.DeviceDefault` on the watch.

## Behavior
- One dark screen. At the top is **Quit**. In the middle is the countdown: a rounded rectangle that fills the width from the left edge to the presets **60s / 90s / 120s**, which are stacked vertically on its right (default 120s). Its outline shows the remaining time, starting at top centre and running clockwise; inside it, under the time, the status (`resting`/`ready`) and the set number (`Set: N`) share one row at the same size. At the bottom is ▶/||. On the watch, Quit and ▶/|| are the top and bottom bands of the round screen, cut by its edge.
- **Sets start at 1.** `Set: N` is the set you are on: 1 before and during the first rest, 2 once that rest ends, and so on. The stored counter is the number of finished rests; `shownSets` adds 1 for display.
- Every hold action needs a continuous **2-second** press. Letting go early does nothing, it triggers once, and while held a coloured fill shows the progress (it disappears on release).
- **Quit** (hold, fills red) stops the rest without counting it, goes back to the selected duration and to set 1, and ends the workout, then closes the app (on the watch, back to the watch face). It works while resting, paused or idle, and keeps the preset and the bell settings.
- **Holding the countdown** (its outline fills from top centre, clockwise):
  - while resting (teal): **skips** the rest. It counts as a finished rest (set + 1, back to the selected duration, `ready`), keeps the workout going and gives the normal finish vibration/bell, because it goes through the alarm receiver (`RestAlarmReceiver.finishNow`). If the rest ends by itself during the hold, that finish counts and the hold does nothing.
  - while ready or paused (amber): **soft reset** for the next exercise: back to the selected duration and to set 1 without counting anything and without vibration or bell. The workout session goes on.
- **On finish:** vibrate (a double pulse: 300 ms on, 200 ms off, 300 ms on), the set number goes up by 1, reset to the selected duration and show "ready". The counter goes up only when the timer finishes, never on start.
- **Watch only: the app stays open during a workout.** When the screen times out, Wear OS keeps Rest Timer on a dimmed screen instead of going back to the watch face.
  - A session starts with the first ▶ and also covers the time between rests. It ends with Quit, or by itself 15 minutes after the last timer activity (start, pause or finish). Outside a session the watch goes back to the watch face as usual.
  - The dimmed screen (`AmbientTimerScreen`) shows the time, `Set: N` and, while resting, the time the rest ends. It has no countdown because Wear OS may redraw it only once a minute. Raising the wrist or tapping brings back the live countdown.
  - Two parts do this. `AmbientLifecycleObserver` keeps the activity on the dimmed screen. An Ongoing Activity, attached to the timer notification, stops Wear OS 5+ from going back to the watch face after a while. Without the notification permission (asked for on launch, API 33+) the second part doesn't work.
  - The 15 minutes use the notification's own timeout (`setTimeoutAfter`), so nothing has to run in the background.
- **Phone only:**
  - When the alarm fires, the phone also rings a short two-strike bell (`res/raw/bell.wav`, about 2 s, generated). It plays on the alarm stream, so it also rings with the phone on silent. The receiver keeps its broadcast open until the bell has finished playing (at most 4 s).
  - A row above ▶ (next to the set number in landscape, to leave room for the countdown) sets how the finish sounds. The **Bell** slider sets the bell's volume from 10% to 100% in steps of 10 (default 40%). It is a share of the phone's own alarm volume, so 100% is as loud as the phone's alarms. Letting go of the slider plays the bell once, so the new volume can be heard. **Vibrate only** turns the bell off and keeps the vibration; turning it off again brings back the volume picked before. Both can be changed at any time, also during a rest, and Quit doesn't touch them.
  - An ongoing notification (channel `rest_timer_status_v2`, default importance, no sound or vibration of its own) shows the timer, also on the lock screen, only while it is running or paused. It uses a custom layout (`res/layout/notification_timer*.xml`) with a large countdown: a `Chronometer` counting down to the end time while running, or the fixed time while paused, next to "Resting"/"Paused" and `Set: N`. It is removed on finish, Quit, soft reset and preset changes. The ViewModel's store collector re-posts it on every change, and the alarm receiver re-posts it after a finish, so it stays right when the app is closed. The app asks for `POST_NOTIFICATIONS` on launch (API 33+, on the watch too).
- Picking a preset while paused resets to "ready" with the new duration. Presets are disabled while the timer runs.
- **Reliability:** the finish comes from a one-shot exact alarm (`AlarmManager`), so it still fires when the screen sleeps or the app is swiped away. The receiver uses `goAsync()` with an IO coroutine. Running it on the main thread caused an ANR earlier.
- Finishing is idempotent (`TimerStore.finishIfActive`). The alarm receiver, the on-screen ticker and the app reopening can all see the finish, but it is counted once.
- **Vibration belongs to the alarm receiver alone.** It vibrates every time the alarm fires on time (at most 60 s late), whether or not it was the path that counted the set. Pause, reset and preset changes cancel the alarm, so a fired alarm always means the current run ended. The vibration uses `USAGE_ALARM`. Don't move it back to "whoever wins `finishIfActive`": the on-screen ticker usually wins by a few ms, and its own store write makes the collector cancel the ticker before it can vibrate. That bug made the watch go silent.
- **Energy:** no network, sensors, wake locks or background service (the `WAKE_LOCK` permission is only there because `AmbientLifecycleObserver` requires it). The 1s ticker runs only while the app is open, and it doesn't wake a dozing watch.
- **Persistence:** DataStore stores the selected duration, the counter, `endTimeMillis`, the remaining seconds at pause, the time of the last timer activity (for the session), and the phone's bell volume and vibrate-only setting.

## Code
| File | Role |
|---|---|
| `app/src/main/java/.../presentation/TimerScreen.kt` | Compose UI (round screen, 454px / ~227dp) |
| `.../presentation/AmbientTimerScreen.kt` | The watch's dimmed screen during a workout |
| `.../presentation/PhoneTimerScreen.kt` | Compose UI for phones (Material 3, same test tags and texts) |
| `.../presentation/CountdownOutline.kt` | Rounded-rect countdown outline and `formatTime`, shared by both screens |
| `.../presentation/TimerViewModel.kt` | UI state, start/pause/reset, ticker, restore on reopen |
| `.../data/TimerStore.kt` | DataStore persistence and atomic transitions |
| `.../alarm/RestAlarmReceiver.kt` | Exact alarm scheduling, finish, vibration, and when the bell rings (phone) |
| `.../alarm/Bell.kt` | Plays the bell, for a finish and as the volume preview (phone) |
| `.../notification/TimerNotification.kt` | The ongoing notification: lock-screen timer (phone), Ongoing Activity (watch) |
| `.../MainActivity.kt` | Entry point. Picks the watch or phone screen. Test hook: intent extra `test_duration_sec` |
| `app/src/androidTest/.../TimerE2ETest.kt` | 9 Compose E2E tests using real clicks on test tags (the bell settings one is skipped on the watch) |
| `app/src/test/.../TimerStoreTest.kt`, `TimerViewModelTest.kt` | JVM unit tests (Robolectric) for the store and the E2E scenarios at ViewModel level |
| `app/src/test/.../RestAlarmReceiverTest.kt` | JVM unit tests for the finish: vibration, bell volume and vibrate only, as a phone and as a watch |
| `app/src/test/.../WorkoutSessionTest.kt` | JVM unit tests for the workout session and its notification, as a watch and as a phone |

## Tests
- **CI** (`.github/workflows/ci.yml`) builds the APK and runs the unit tests: `./gradlew :app:testDebugUnitTest`. It no longer runs the E2E tests, because the emulators on CI runners failed too often for reasons unrelated to the change (UI never attaching, emulator not booting).
- **Pre-commit hook** (`.githooks/pre-commit`) runs the unit tests and the E2E tests on every connected emulator or device, when the commit touches `app/` or the build files. Enable it once per clone with `git config core.hooksPath .githooks`. With no device connected it refuses the commit. `SKIP_E2E=1 git commit ...` runs only the unit tests, and `git commit --no-verify` skips the hook.

## Toolchain (macOS, CLI only)
- SDK: `/opt/homebrew/share/android-commandlinetools`. `local.properties` (gitignored) points to it.
- JDK 21 is set through `~/.gradle/gradle.properties` (`org.gradle.java.home`). AGP 8.7.3, Kotlin 2.0.21, Gradle wrapper 8.11.1, compile/target SDK 35, min SDK 30.
- Emulator AVD `wearos_5`: 454x454 round, API 34, arm64.
- Emulator AVD `phone_35`: Pixel 7, API 35 (`google_apis`), arm64.

```sh
emulator -avd wearos_5 -no-audio -gpu swiftshader_indirect   # start the emulator
./gradlew :app:assembleDebug --console=plain                  # build
./gradlew :app:connectedDebugAndroidTest --console=plain      # E2E tests on EVERY connected device (they uninstall the app afterwards)
ANDROID_SERIAL=emulator-5556 ./gradlew :app:connectedDebugAndroidTest   # limit the run to one device
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -n com.sebastianpitur.wearresttimer/.MainActivity [--ei test_duration_sec 5]
```

### Connecting to the watch (wireless adb)
- On the watch, open Settings → Developer options → Wireless debugging. It shows the IP address and the connect port, and the port changes from time to time.
- To find the port from the Mac instead, run `dns-sd -B _adb-tls-connect._tcp`, then `dns-sd -L <instance> _adb-tls-connect._tcp local`. Pairing is needed only once per Mac, or again if it gets lost, and uses `_adb-tls-pairing._tcp`.
- The connection often goes `offline` or times out when the watch sleeps. Keep the watch on its charger with the Wireless debugging screen open, and reconnect with the commands below. Installs can fail when the connection drops, so retry them.
- Pass `-s <ip>:<port>` to every `adb` command when an emulator is connected too.
- Start the timer by hand: `adb shell input tap` is unreliable because the screen sleeps before the tap lands.

```sh
adb kill-server; adb start-server; adb connect <ip>:<port>
adb -s <ip>:<port> install -r app/build/outputs/apk/debug/app-debug.apk
adb -s <ip>:<port> shell am start -S -n com.sebastianpitur.wearresttimer/.MainActivity --ei test_duration_sec 5
```

## Status
- Phone emulator (`phone_35`): all E2E tests pass. The finish double pulse plays with the app in the background (`usage: ALARM` in `dumpsys vibrator_manager`). The bell follows the slider there too (0 dB at 100%, -8 dB at 40%, -20 dB at 10% in `dumpsys media.audio_flinger`), and with Vibrate only there is no bell. Not yet checked by ear on a real phone. Use rests of at least 5 s for such checks: Android delivers alarms set for sooner than that late.
- Real watch: 3 of the 9 E2E tests (the ones that wait for the countdown to tick) time out. The watch probably sleeps or goes into display offload during the test. They were never run on the watch before, so it's not yet known whether this is a regression.
- Emulator: all E2E tests pass. With the app in the background, the timer still finishes and there is no ANR. Manual checks of ↺, pause→preset→resume and the vertical preset layout pass.
- Xiaomi Watch 5 (Android 16 / Wear OS 6): the exact alarm fires on time, and the finish vibrates with the screen on and with it off (checked in `dumpsys vibrator_manager`).
- Staying open during a workout: checked on the `wearos_5` emulator (API 34) while resting, paused and between rests. The finish vibrates while dimmed, and the watch face comes back once the session has ended. To check it, run `adb shell input keyevent KEYCODE_SLEEP` and see which activity is resumed after 60 s (`wear_activity_auto_resume_timeout_ms`).
- Staying open on the Xiaomi Watch 5 (always-on display off, so the screen goes black instead of dimmed): the app is still there after 2 minutes with the screen off between rests, and while paused. The finish vibrates with the screen off, and after ↺ the watch face comes back. The watch drops wireless adb when it dozes, so run checks from a script on the watch (`nohup`) and read `logcat -b events` afterwards.
- **Not yet tested on the real watch:** the dimmed screen (needs always-on display), the 15-minute session timeout, finishing after swipe-away, reopening while running or after a finish, and the hold actions (Quit, skip, soft reset), the arc buttons, and how easy the presets are to hit.

## Next steps
1. Run the remaining device checks above.
2. Polish the UX: button sizes, haptic strength if the double pulse still feels weak.
