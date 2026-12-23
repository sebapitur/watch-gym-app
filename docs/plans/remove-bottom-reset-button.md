# Plan: Single top Quit button + hold gestures on countdown (skip / soft reset)

## Goal
Simplify reset controls and add hold gestures on the countdown rectangle:

- Remove the bottom **Reset** button near start/pause.
- Replace the top `↺` button (next to `Set: N`) with a **Quit** action that requires a **2-second long press** (full reset / quit workout).
- On the countdown digit rectangle:
  - **while running (resting):** 2-second hold = **skip rest** (early finish).
  - **while not running (ready/paused):** 2-second hold = **soft reset**.

Applies to both UIs (`TimerScreen` watch, `PhoneTimerScreen` phone). Keep behavior consistent with the existing timer architecture.

## Current behavior (for reference)

| Control | Location | Tag / handler | What it does |
|---|---|---|---|
| Top `↺` | Counter row (`Set: N`) | `counterReset` → `TimerViewModel.resetCounter()` → `TimerStore.resetCounter()` | Sets counter to 0 (`Set: 1` shown). Does **not** stop a running/paused rest, does **not** change selected duration/remaining time. Ends the workout session only when there is no rest running or paused. |
| Bottom `Reset` | Next to ▶/\|\| | `resetTimerButton` → `TimerViewModel.resetTimer()` → `TimerStore.reset()` | Cancels ticker/alarm, stops current rest **without counting it**, returns to selected duration, sets counter to 0 (`Set: 1`), clears end/paused remaining, ends the workout session. Keeps preset and bell settings. |
| Countdown hold (planned, not on main) | Countdown rectangle | n/a | Previous plan (`hold-countdown-3s-skip-rest.md`) proposed 3s hold while running to skip rest. This plan supersedes that duration/behavior where noted. |

## Desired behavior

### A) Top button becomes Quit (2s long press)
- Replace the top `↺` tap action with a **Quit** action triggered only after a **continuous 2-second hold**.
- Releasing early does nothing.
- On successful 2s hold (full reset / quit workout):
  - Cancels ticker and scheduled alarm.
  - Stops the current rest **without counting it** (works while running, paused, or idle).
  - Returns to the selected duration and shows `ready`.
  - Sets the counter back to 0 (displayed as `Set: 1`).
  - Ends the workout session (`lastActivityMillis` cleared).
  - Keeps the selected preset and bell settings (bell volume / vibrate-only).
- This is the same semantics as current `TimerViewModel.resetTimer()` / `TimerStore.reset()`.
- UI label/icon can remain `↺` only if explicitly desired; prefer making it read as Quit (or keep icon but treat as Quit). Decide in implementation and update README/test tags consistently. Keep `testTag` stable (`counterReset`) only if tests/docs are updated; otherwise rename to a clear tag such as `quitButton`.

### B) Countdown rectangle hold (2s) — behavior depends on running state
Target: the countdown digit/minutes-seconds rectangle (`countdownBox`) on both watch and phone. Not the `Set: N` text and not the Quit button.

#### B1. While running (`resting`, `isRunning == true`): skip rest
- Continuous **2-second** hold on countdown rectangle.
- Releasing early cancels; no action.
- Triggers once at 2 seconds.
- Result = **early finish / skip**, NOT reset:
  - Set counter increments by 1 (same as a normal finish).
  - Timer returns to selected duration and shows `ready` (not running).
  - Workout session stays active (do not end session).
  - Feedback is the same as a normal finish (watch vibration; phone bell/vibration follows Bell volume / “Vibrate only”).
  - Feedback remains owned by the alarm/receiver finish path.
- Edge case: if the rest reaches 0 naturally during the hold, the normal finish wins (counted once) and the hold becomes a no-op.

#### B2. While not running (`ready` / idle / paused, `isRunning == false`): soft reset
- Continuous **2-second** hold on countdown rectangle.
- Releasing early cancels; no action.
- Triggers once at 2 seconds.
- Result = **soft reset** (timer position reset, not quit):
  - Cancels any scheduled alarm (defensive; should be none when not running).
  - Clears paused/running timer state and returns to the selected duration, `ready`.
  - Does **not** count a set.
  - Does **not** change the counter (`Set: N` stays the same).
  - Keeps the workout session active state as appropriate for a non-running ready timer; does **not** end session metadata except as required by existing store semantics. (Implementation should be explicit: no counter reset, no `lastActivityMillis` clear unless needed; prefer keeping session active if it was active.)
  - Keeps preset and bell settings.
- No finish feedback (no bell/vibration) because this is not a finished rest.
- If already idle at selected duration, soft reset is a harmless no-op visually but should still be safe/idempotent.

> Note: “Soft reset” is specified by the user request as “long press on the timer digit rectangle when timer is not running is soft reset”. The exact store transition should be confirmed during implementation, but must not increment the counter and must not behave like Quit.

### C) Hold UX / visual indicator
- Same 2-second hold UX for all hold actions (skip, soft reset, quit hold if an indicator is shown).
- Show a **red progress indicator** that follows the same rounded-rectangle contour as the countdown outline (starts at top center, goes clockwise, fills over 2 seconds) while holding the countdown rectangle.
- On release/cancel the indicator disappears. When full it triggers the action once.
- When not holding, display looks exactly as it does now.
- For the top Quit button, provide visible hold feedback during the 2s press (reuse the same red-progress pattern if practical, or an equivalent clear progress indicator) so users understand it is a hold-to-quit action.

## Design constraints to preserve

- `TimerStore.finishIfActive(expectedEnd)` remains the idempotent finish guard; skip must remain race-safe with ticker/alarm/reopen.
- Vibration and phone bell belong to the **receiver alone** (`RestAlarmReceiver`). Do not move them into ViewModel/ticker/UI.
- Pause, reset/quit, preset changes, and any new way to stop a rest must cancel the alarm.
- One APK, two UIs share `TimerViewModel`, store, alarm receiver, texts, and test tags. Apply to both screens and keep shared tests in step.
- No new stored field unless strictly necessary. If added, clear it in `TimerStore.reset()` and test reset helpers.
- Keep Wear-only APIs behind the watch check.

## Implementation plan

### 1) `app/src/main/java/.../presentation/CountdownOutline.kt`
- Extend `RoundedRectProgress` (or add a small reusable hold-overlay composable) with optional hold overlay params, defaults preserving current behavior:
  - `holdProgress: Float = 0f`
  - `holdColor: Color = Color.Red`
- Draw hold overlay over the same rounded-rect contour (`0f .. length * holdProgress.coerceIn(0f, 1f)`), starting at top center, clockwise.
- For testability, when `holdProgress > 0f` expose a semantics node: `Modifier.testTag("holdProgress").semantics { progressBarRangeInfo = ProgressBarRangeInfo(holdProgress, 0f..1f) }`. No node when not holding.
- Consider a reusable hold-progress modifier/helper for 2s holds to avoid duplicating gesture logic across countdown and quit button.

### 2) `app/src/main/java/.../alarm/RestAlarmReceiver.kt`
- Reuse/add `deliverFinishNow(context, expectedEndTimeMillis)` for skip:
  - cancels scheduled alarm,
  - sends explicit `ACTION_FINISH` with `EXTRA_END_TIME_MILLIS`.
- Keep finish side effects in receiver only.

### 3) `app/src/main/java/.../presentation/TimerViewModel.kt`
- Keep full-reset/quit behavior in `resetTimer()` (or rename to `quitWorkout()` but keep compatibility/wiring clear). It must match section A.
- Add `skipRest()` for running rest only:
  - no-op unless running and has active end time.
  - do not optimistically mutate counter/ready state except as needed; rely on receiver `finishIfActive` + store collector.
  - do not cancel ticker prematurely in a way that prevents normal reconciliation; follow existing safe pattern (see previous skip plan notes).
- Add `softReset()` for not-running state:
  - no-op or safe reset when idle/paused.
  - cancels alarm defensively.
  - clears paused remaining/end state and restores selected duration/ready without touching counter and without ending session.
  - likely needs a small `TimerStore` transition (e.g. `clearPausedToReady()` / `softReset()`) that removes `END_TIME_MILLIS` and `REMAINING_SEC_AT_PAUSE` but keeps `COUNTER`, `SELECTED_DURATION_SEC`, bell settings, and `LAST_ACTIVITY_MILLIS` (confirm exact session expectation).
- Remove `resetCounter()` only if fully unused after quit-button wiring changes.

### 4) `app/src/main/java/.../data/TimerStore.kt`
- Keep `reset()` as full quit/reset (used by quit action and test helpers).
- Add a dedicated soft-reset transition if needed (preferred over overloading `selectDuration`):
  - clear `END_TIME_MILLIS`
  - clear `REMAINING_SEC_AT_PAUSE`
  - keep `COUNTER`
  - keep `SELECTED_DURATION_SEC`
  - keep `LAST_ACTIVITY_MILLIS` (so session remains active) unless product decision says otherwise
  - keep bell settings
- Do not add stored fields unless strictly necessary.

### 5) `app/src/main/java/.../presentation/TimerScreen.kt` (watch)
- Remove bottom `resetTimerButton`.
- Make top control a hold-to-quit control (`counterReset` tag or renamed tag) with 2s hold gesture and visible progress feedback; action calls full reset/quit.
- Countdown `Box` (`testTag("countdownBox")`) gets 2s hold gesture:
  - when `state.isRunning`: trigger `skipRest()`.
  - when `!state.isRunning`: trigger `softReset()`.
- Show red hold overlay on countdown rectangle while holding.
- Do not attach countdown-hold behavior to presets or toggle.

### 6) `app/src/main/java/.../presentation/PhoneTimerScreen.kt` (phone)
- Same structural/UI behavior changes as watch:
  - remove bottom reset button,
  - top hold-to-quit control,
  - countdown hold for skip (running) / soft reset (not running),
  - red 2s hold overlay.
- Keep layout balanced after bottom Reset removal.

### 7) Docs / plans
- Update `README.md` Behavior section:
  - remove bottom Reset.
  - document top Quit (2s hold) full reset semantics.
  - document countdown 2s hold: skip while running; soft reset while not running.
  - document 2s red hold indicator.
- Update `docs/plans/hold-countdown-3s-skip-rest.md` to note it is superseded/adjusted: hold duration is 2s, and countdown hold while not running is soft reset; top button becomes 2s hold-to-quit. (Or replace with this plan as the source of truth.)

## Tests (keep ViewModel + E2E in step)

### Unit tests
- `TimerViewModelTest`
  - full reset/quit still works (`resetTimer()`/quit) and keeps preset/bell settings.
  - skip while running: increments counter once, returns to ready/selected duration, cancels alarm; assert with `eventually { }`.
  - skip no-op while idle/paused.
  - skip idempotent vs natural finish.
  - soft reset while paused: clears pause, returns to selected duration/ready, keeps counter unchanged, no alarm scheduled, does not end session/counter.
  - soft reset while idle: no harmful side effects.
- `RestAlarmReceiverTest`
  - `deliverFinishNow`/skip path same as finish; idempotent.
- `TimerStoreTest`
  - add/adjust tests for soft-reset transition (keeps counter + selected duration + bell settings + lastActivityMillis as specified; clears end/pause).
  - keep `reset()` full-quit tests; remove `resetCounter_*` tests only if `resetCounter()` removed.

### Instrumentation E2E (`TimerE2ETest.kt`)
- Replace `resetTimerButton` usage with top quit control hold (2s) and assert full reset outcomes.
- Add/adjust countdown hold tests:
  - running + hold countdown 2s => skip (Set increments once, ready, selected duration).
  - not running/paused + hold countdown 2s => soft reset (returns to selected duration/ready, counter unchanged).
  - release before 2s => no action.
  - hold indicator appears only while holding and disappears on release/cancel.
- Update any test names/comments that mention “Reset button”.

## Verification
- `./gradlew :app:testDebugUnitTest --console=plain`
- Targeted during development:
  - `./gradlew :app:testDebugUnitTest --tests '*TimerViewModelTest' --console=plain`
  - `./gradlew :app:testDebugUnitTest --tests '*TimerStoreTest' --console=plain`
  - `./gradlew :app:testDebugUnitTest --tests '*RestAlarmReceiverTest' --console=plain`
- `./gradlew :app:connectedDebugAndroidTest --console=plain` (or set `ANDROID_SERIAL`).

## Manual checks (real device)
- Watch/phone: no bottom Reset button.
- Top Quit requires 2s hold; shows hold feedback; fully resets (Set 1, ready, selected duration, session ended) and keeps preset/bell settings.
- Running rest: hold countdown 2s => skip (set +1, ready, selected duration, session still active), with normal finish feedback.
- Paused/not running: hold countdown 2s => soft reset (ready, selected duration, counter unchanged, no finish feedback).
- Releasing before 2s never triggers skip/soft reset/quit.
- Natural finish still works and no double-count with skip.
