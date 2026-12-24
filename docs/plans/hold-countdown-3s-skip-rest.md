# Plan: Hold countdown 3s to skip rest

## Goal
Allow the user to skip the current rest by **holding the countdown area (minutes/seconds rectangle) for 3 seconds**. Implement in both the watch and phone UIs, keeping behavior consistent with the existing timer architecture.

## Locked spec (confirmed)

1. **Target area**: The hold target is the **countdown rectangle where the minutes/seconds are shown** (the big time box), on both watch and phone. The `Set: N` text and the `↺` button are **not** hold targets (↺ keeps its normal tap-to-reset behavior).
2. **When it works**: Only while a rest is actively counting down (`resting` / `isRunning == true`). While **paused** or **idle/ready**, holding does nothing.
3. **Result (skip = early finish, NOT reset)**:
   - Set counter increments by 1 (same as a normal finish).
   - Timer returns to the selected duration and shows `ready` (stopped, not running).
   - Workout session stays active (do not end the session).
   - Does **not** behave like Reset (Reset goes back to Set 1 and ends the session).
4. **Feedback**: Same as a normal finish.
   - Watch: vibration.
   - Phone: bell/vibration follows the current Bell volume / “Vibrate only” setting.
   - This means feedback must remain owned by the alarm/receiver finish path (per existing design).
5. **Hold UX / visual indicator**:
   - Continuous 3-second press on the countdown rectangle.
   - Releasing early does nothing and cancels the hold.
   - Triggers once when 3 seconds is reached (no repeat while still holding).
   - While holding, show a **red progress indicator** that follows the same rounded-rectangle contour as the countdown outline (starts at top center, goes clockwise, follows rectangle limits), filling over 3 seconds.
   - On release/cancel the red indicator disappears. When full it triggers the skip.
   - When not holding, the display looks exactly as it does now.
6. **Edge case**: If the rest reaches 0 naturally during the 3-second hold, the normal finish wins (counted once, normal finish behavior) and the hold becomes a no-op.

## Design constraints to preserve

- `TimerStore.finishIfActive(expectedEnd)` is the idempotent finish guard; a skip must be equally idempotent and race-safe with ticker / alarm receiver / reopen.
- Vibration and phone bell belong to the **receiver alone** (`RestAlarmReceiver`). Do not move them into the ViewModel/ticker/UI.
- Pause, reset, and preset changes cancel the alarm; **any new way to stop a rest must cancel the alarm too**.
- One APK, two UIs (`TimerScreen` watch, `PhoneTimerScreen` phone) share the same `TimerViewModel`, store, alarm receiver, texts, and test tags. The change must be applied to **both** screens and covered by shared tests.
- No new stored field unless strictly necessary (so no `resetForTest`/store-schema updates expected). If a stored field is added, clear it in `TimerStore.reset()` and the test reset helpers.
- Keep Wear-only APIs behind the watch check (not relevant here; gesture is plain Compose).

## Implementation plan

### 1) `app/src/main/java/.../presentation/CountdownOutline.kt`
- Extend `RoundedRectProgress` with optional overlay parameters (defaults preserve current behavior), e.g.:
  - `holdProgress: Float = 0f`
  - `holdColor: Color = Color.Red`
- When `holdProgress > 0f`, draw a second segment over the same rounded-rect contour (`0f .. length * holdProgress.coerceIn(0f, 1f)`) in `holdColor`, on top of the existing track/indicator.
- Reuse the existing `roundedRectFromTopCenter` / `PathMeasure` contour so the red indicator follows the exact same rectangle limits.
- For testability, when `holdProgress > 0f` expose the overlay as a semantics node: `Modifier.testTag("holdProgress").semantics { progressBarRangeInfo = ProgressBarRangeInfo(holdProgress, 0f..1f) }`. No node exists when not holding.

### 2) `app/src/main/java/.../alarm/RestAlarmReceiver.kt`
- Add a small helper to deliver a finish now (used by skip), e.g. `deliverFinishNow(context, expectedEndTimeMillis)` / `fireNow(...)` that:
  - cancels the scheduled alarm for the context,
  - sends the same explicit `ACTION_FINISH` broadcast containing `EXTRA_END_TIME_MILLIS = expectedEndTimeMillis`.
- Keep all finish side effects (vibration/bell, `finishIfActive`, notification update, `goAsync`/bell wait) inside the receiver as they are today.
- This satisfies: “receiver owns feedback” and “cancel the alarm when stopping a rest”, while making skip produce the same finish feedback as a normal finish.

### 3) `app/src/main/java/.../presentation/TimerViewModel.kt`
- Add `fun skipRest()`:
  - Guard: only when `_uiState.value.isRunning` (and not idle/paused). No-op otherwise.
  - Capture the active end time (from UI state / current store state) as `expectedEndTimeMillis`.
  - Do **not** cancel `tickerJob`: the display must keep updating until the store changes, and `finishIfActive` already stops the ticker from counting the set twice.
  - Cancel the scheduled alarm and trigger the receiver finish-now path (`RestAlarmReceiver.cancel`/`deliverFinishNow`) so the receiver performs the normal finish (feedback + idempotent count + notification).
  - No optimistic UI update: the screen switches to `ready` / set +1 only when the receiver's `finishIfActive` writes to the store and the collector mirrors it (like every other transition). The short gap (usually tens of ms) between hold completion and the store update is accepted.
- Ensure skip is safe if called when no active end time exists.

### 4) `app/src/main/java/.../presentation/TimerScreen.kt` (watch)
- On the countdown `Box` that contains `RoundedRectProgress` + time/status text:
  - add `Modifier.testTag("countdownBox")` (shared tag for E2E).
  - add local hold state (e.g. `holdProgress` float) driven by a press/hold gesture.
  - implement a 3s hold gesture using plain Compose pointer input (`pointerInput(state.isRunning)` + `detectTapGestures`/`awaitEachGesture`/manual timing loop):
    - enabled only when `state.isRunning`.
    - on press: animate/advance progress from 0f to 1f over 3000ms.
    - on reaching 1f: trigger skip once (`viewModel.skipRest()`), then reset hold state.
    - on early release/cancel/pointer up: cancel and reset progress to 0f.
  - pass `holdProgress` and `holdColor = Color.Red` to `RoundedRectProgress`.
- Do not attach the hold gesture to the counter row / ↺ button.

### 5) `app/src/main/java/.../presentation/PhoneTimerScreen.kt` (phone)
- Apply the same countdown-box changes as the watch screen:
  - `testTag("countdownBox")` on the countdown `Box`.
  - same 3s hold gesture, enabled only while running.
  - same red `holdProgress` overlay passed to `RoundedRectProgress`.
- Keep layout/behavior parity with `TimerScreen`.

### 6) Optional small shared helper (only if it reduces duplication)
- If the hold gesture code would be duplicated verbatim, extract a small internal Compose helper/modifier (e.g. in `CountdownOutline.kt` or a small presentation util) for the 3s-hold-progress behavior. Keep it UI-only and free of Wear-only APIs.

## Tests (keep ViewModel + E2E scenarios in step)

### Unit tests (JVM / Robolectric)
- `app/src/test/.../presentation/TimerViewModelTest.kt`
  - Skipping a running rest (assert with `eventually { }`, since the state changes only after the receiver writes to the store): cancels alarm, results in ready state with selected duration, `isRunning == false`, `endTimeMillis == null`, counter incremented by 1.
  - Skip while idle does nothing.
  - Skip while paused does nothing (paused has no running rest).
  - Skip is idempotent vs. natural/receiver finish (no double increment).
- `app/src/test/.../alarm/RestAlarmReceiverTest.kt`
  - `deliverFinishNow`/finish-now path triggers the same finish behavior (feedback path + `finishIfActive` + notification update) and is idempotent with an already-finished rest.
  - Confirm alarm is cancelled / not duplicated as appropriate.
- `app/src/test/.../data/TimerStoreTest.kt`
  - Only add store-level tests if a new store method/transition is introduced; if skip is implemented by reusing `finishIfActive` via the receiver, no new store transition is needed.

### Instrumentation E2E (`app/src/androidTest/.../TimerE2ETest.kt`)
- Add a test that runs on both watch and phone (same tags):
  - Launch with a short/test duration and start the rest.
  - Long-press/hold `countdownBox` for >3 seconds (use `performTouchInput { down(...); advanceEventTime(3100); up() }` or equivalent).
  - Assert: `statusText == "ready"`, counter incremented (`Set: 2` after first rest), time reset to selected duration, presets re-enabled as appropriate.
  - Assert no double increment after waiting briefly.
- Ensure the gesture works with the existing `useUnmergedTree = true` node lookup pattern.
- Add a hold-indicator test (watch and phone):
  - Start a rest, then `performTouchInput { down(center) }` on `countdownBox` and advance ~1500 ms without releasing.
  - Assert `holdProgress` exists and its `ProgressBarRangeInfo.current` is between 0 and 1 (exclusive), and the status is still resting.
  - `up()`, then assert `holdProgress` no longer exists, the status is still resting and the set count is unchanged (early release does nothing).
  - Also assert `holdProgress` does not exist before any press, and that pressing while paused or idle never creates it.

## Docs
- Update `README.md` **Behavior** section:
  - Document: while resting, hold the countdown rectangle (minutes/seconds box) for 3 seconds to skip the rest.
  - Clarify: skip counts as a finished rest (set +1), returns to the selected duration/ready state, keeps the workout session active, and gives the same finish feedback (vibration/bell per settings) — it is not a Reset.
  - Mention the red hold progress indicator around the rectangle during the 3-second hold.

## Verification
- `./gradlew :app:testDebugUnitTest --console=plain`
- Run targeted unit tests during development as needed (ViewModel / RestAlarmReceiver).
- `./gradlew :app:connectedDebugAndroidTest --console=plain` on connected device/emulator(s) (or set `ANDROID_SERIAL` to one device). Note: pre-commit hook runs unit + E2E when `app/`/build files change; no device connected will block commit unless `SKIP_E2E=1` is used.

## Manual checks (real device)
- Watch: start rest, hold countdown box for 3s => red contour fills, rest skips, watch vibrates (double pulse), set increments once, timer shows ready at selected duration.
- Watch: release before 3s => no skip, red indicator disappears.
- Phone: same skip behavior; bell/vibration follows Bell volume and “Vibrate only”.
- Confirm natural finish still works and does not double-count.
- Confirm pause/reset/preset/counter-reset behavior unchanged.

## Update (2026-12-23)
Superseded by `docs/plans/remove-bottom-reset-button.md`.

- Hold duration changed from **3 seconds** to **2 seconds**.
- Countdown-rectangle hold while **running** still skips the rest (early finish, +1 set, ready, session stays active, receiver-owned feedback).
- Countdown-rectangle hold while **not running** (ready/paused) performs a **soft reset** for the next exercise (returns to selected duration/ready, sets counter to `Set: 1`, keeps workout session active, no finish feedback).
- Bottom Reset is removed; top `↺` becomes a **2-second hold-to-Quit** full reset (stops rest without counting, Set 1, ready, selected duration, ends session, keeps preset/bell settings).
