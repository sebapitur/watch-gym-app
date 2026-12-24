# Plan: Single top Quit button + hold gestures on countdown (skip / soft reset)

## Goal
Simplify reset controls and add hold gestures on the countdown rectangle:

- Remove the bottom **Reset** button near start/pause.
- Replace the top `↺` button (next to `Set: N`) with a **Quit** action that requires a **2-second long press** (full reset / quit workout).
- On the countdown digit rectangle:
  - **while running (resting):** 2-second hold = **skip rest** (early finish).
  - **while not running (ready/paused):** 2-second hold = **soft reset** (for switching exercises).
- Give all hold actions the same feedback style as skip-pause, with suggestive colors.
- On the watch, with only 2 action buttons left, make them fill the round screen by making them part of a circle.

Applies to both UIs (`TimerScreen` watch, `PhoneTimerScreen` phone) unless noted. Keep behavior consistent with the existing timer architecture.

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
- Prefer a clear Quit label/icon; keep/update test tags consistently (rename `counterReset` to a clear name like `quitButton` if tests/docs are updated together).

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
Used when moving to a new exercise.

- Continuous **2-second** hold on countdown rectangle.
- Releasing early cancels; no action.
- Triggers once at 2 seconds.
- Result = **soft reset**:
  - Cancels any scheduled alarm (defensive; should be none when not running).
  - Clears paused/running timer state and returns to the selected duration, `ready`.
  - Sets the counter back to 0 (displayed as `Set: 1`).
  - Does **not** count a finished rest.
  - Keeps the workout session active (does not end the session / does not clear `lastActivityMillis`).
  - Keeps the selected preset and bell settings.
- No finish feedback (no bell/vibration) because this is not a finished rest.
- If already idle at selected duration and `Set: 1`, it is a harmless no-op but must be safe/idempotent.

**Difference vs Quit (top button):** soft reset is for “next exercise” during an ongoing workout — it resets timer position + set count but **keeps the workout session active**. Quit is for ending the workout — it also ends the session.

### C) Hold UX / visual indicator (same feedback style for all hold actions)
- **2 seconds** for every hold action: skip, soft reset, and Quit.
- Same feedback mechanic as skip-pause hold for all of them:
  - continuous press, release cancels, triggers once at full progress.
  - while holding, show a progress indicator that fills over 2 seconds; on release/cancel it disappears.
- **Suggestive colors** (use consistent, meaningful colors; final values can be tuned during implementation):
  - **Skip (running, countdown box):** green/teal hold progress (complete/advance the rest early).
  - **Soft reset (not running, countdown box):** amber/yellow hold progress (reset for next exercise).
  - **Quit (top hold button):** red hold progress (destructive/end workout).
- Countdown rectangle hold indicator follows the same rounded-rectangle contour as the countdown outline (starts at top center, goes clockwise, fills over 2 seconds), as in the skip plan.
- Quit button hold feedback uses the same 2s progress-fill mechanic and destructive color, adapted to the button shape (arc/circle-segment fill on watch, button fill/border on phone).
- When not holding, display looks exactly as it does now.

### D) Watch layout: 2 action buttons fill the round screen as circle parts
With bottom Reset removed, only two action buttons remain on the watch (presets remain):
- **Start/Pause** toggle
- **Quit** (hold 2s)

Make these two controls fill the round watch space by rendering them as parts of a circle (arc/segment buttons) rather than small detached pills. Concrete direction:
- Place the two controls as left/right bottom arc segments (or equivalent circle-part shapes) that follow the screen curvature and use the available bottom area.
- Keep touch targets large and unambiguous; avoid accidental activation (Quit remains hold-to-quit).
- Keep the countdown + presets readable in the middle.
- Preserve test tags (`toggleButton`, and the chosen quit tag) and semantics.
- Phone layout does not need circle-part buttons; keep a clear phone-appropriate layout with the same two actions.

## Design constraints to preserve

- `TimerStore.finishIfActive(expectedEnd)` remains the idempotent finish guard; skip must remain race-safe with ticker/alarm/reopen.
- Vibration and phone bell belong to the **receiver alone** (`RestAlarmReceiver`). Do not move them into ViewModel/ticker/UI.
- Pause, quit/full reset, soft reset, preset changes, and any new way to stop a rest must cancel the alarm as appropriate.
- One APK, two UIs share `TimerViewModel`, store, alarm receiver, texts, and test tags. Apply to both screens and keep shared tests in step.
- No new stored field unless strictly necessary. If added, clear it in `TimerStore.reset()` and test reset helpers.
- Keep Wear-only APIs behind the watch check.

## Implementation plan

### 1) `app/src/main/java/.../presentation/CountdownOutline.kt`
- Extend `RoundedRectProgress` (or add a small reusable hold-overlay composable) with optional hold overlay params, defaults preserving current behavior:
  - `holdProgress: Float = 0f`
  - `holdColor: Color = Color.Red` (default only; callers pass suggestive color)
- Draw hold overlay over the same rounded-rect contour (`0f .. length * holdProgress.coerceIn(0f, 1f)`), starting at top center, clockwise.
- For testability, when `holdProgress > 0f` expose a semantics node: `Modifier.testTag("holdProgress").semantics { progressBarRangeInfo = ProgressBarRangeInfo(holdProgress, 0f..1f) }`. No node when not holding.
- Consider a reusable hold-progress modifier/helper for 2s holds to avoid duplicating gesture logic across countdown and quit button.

### 2) `app/src/main/java/.../alarm/RestAlarmReceiver.kt`
- Reuse/add `deliverFinishNow(context, expectedEndTimeMillis)` for skip:
  - cancels scheduled alarm,
  - sends explicit `ACTION_FINISH` with `EXTRA_END_TIME_MILLIS`.
- Keep finish side effects in receiver only.

### 3) `app/src/main/java/.../presentation/TimerViewModel.kt`
- Keep full-reset/quit behavior in `resetTimer()` (or rename to `quitWorkout()` but keep wiring clear). It must match section A.
- Add `skipRest()` for running rest only:
  - no-op unless running and has active end time.
  - do not optimistically mutate counter/ready state except as needed; rely on receiver `finishIfActive` + store collector.
  - do not cancel ticker prematurely in a way that prevents normal reconciliation; follow existing safe pattern.
- Add `softReset()` for not-running state:
  - no-op/safe when running (running hold means skip).
  - cancels alarm defensively.
  - clears paused remaining/end state and restores selected duration/ready.
  - resets counter to 0 (`Set: 1`).
  - keeps workout session active (does not clear `lastActivityMillis`).
  - likely needs a dedicated `TimerStore` transition (e.g. `softReset()` / `resetForNextExercise()`).
- Remove `resetCounter()` only if fully unused after quit-button wiring changes.

### 4) `app/src/main/java/.../data/TimerStore.kt`
- Keep `reset()` as full quit/reset (used by quit action and test helpers).
- Add a dedicated soft-reset transition (preferred over reusing `reset()` / `resetCounter()` / `selectDuration()`):
  - clear `END_TIME_MILLIS`
  - clear `REMAINING_SEC_AT_PAUSE`
  - set `COUNTER` to 0
  - keep `SELECTED_DURATION_SEC`
  - keep `LAST_ACTIVITY_MILLIS` (session remains active)
  - keep bell settings
- Do not add stored fields unless strictly necessary. If added, clear in `TimerStore.reset()` and test reset helpers.

### 5) `app/src/main/java/.../presentation/TimerScreen.kt` (watch)
- Remove bottom `resetTimerButton`.
- Replace top `↺` tap control with a hold-to-quit control (2s) with destructive (red) hold feedback.
- Rework the remaining two actions (Quit + Start/Pause) into circle-part/arc buttons that fill the round watch space; keep them clearly labeled/iconed and accessible.
- Countdown `Box` (`testTag("countdownBox")`) gets 2s hold gesture:
  - when `state.isRunning`: trigger `skipRest()` with green/teal hold progress.
  - when `!state.isRunning`: trigger `softReset()` with amber hold progress.
- Show hold overlay on countdown rectangle while holding.
- Do not attach countdown-hold behavior to presets.

### 6) `app/src/main/java/.../presentation/PhoneTimerScreen.kt` (phone)
- Same behavior changes as watch:
  - remove bottom reset button,
  - top hold-to-quit control with 2s destructive hold feedback,
  - countdown hold for skip (running) / soft reset (not running) with the same suggestive hold colors.
- Keep phone layout balanced/simple (no watch arc requirement).

### 7) Docs / plans
- Update `README.md` Behavior section:
  - remove bottom Reset.
  - document top Quit (2s hold) full reset semantics.
  - document countdown 2s hold: skip while running; soft reset while not running (resets timer to selected duration and sets to `Set: 1`, keeps session active, no finish feedback).
  - document 2s hold indicator and suggestive colors.
- Update `docs/plans/hold-countdown-3s-skip-rest.md` note to match final behavior (2s, soft reset sets to 1, suggestive colors).

## Tests (keep ViewModel + E2E in step)

### Unit tests
- `TimerViewModelTest`
  - full reset/quit still works (`resetTimer()`/quit) and keeps preset/bell settings.
  - skip while running: increments counter once, returns to ready/selected duration, cancels alarm; assert with `eventually { }`.
  - skip no-op while idle/paused.
  - skip idempotent vs natural finish.
  - soft reset while paused: clears pause, returns to selected duration/ready, sets counter to 0 (`Set: 1`), no alarm scheduled, keeps session active.
  - soft reset while idle after completed sets: returns to selected duration/ready, sets counter to 0, keeps session active, no finish feedback side effects.
- `RestAlarmReceiverTest`
  - `deliverFinishNow`/skip path same as finish; idempotent.
- `TimerStoreTest`
  - add tests for soft-reset transition (clears end/pause, sets counter to 0, keeps selected duration, keeps lastActivityMillis/session active, keeps bell settings).
  - keep `reset()` full-quit tests; remove `resetCounter_*` tests only if `resetCounter()` removed.

### Instrumentation E2E (`TimerE2ETest.kt`)
- Replace `resetTimerButton` usage with top quit control hold (2s) and assert full reset outcomes.
- Add/adjust countdown hold tests:
  - running + hold countdown 2s => skip (Set increments once, ready, selected duration).
  - not running/paused + hold countdown 2s => soft reset (ready, selected duration, `Set: 1`, counter persisted as 0; session still active as appropriate).
  - release before 2s => no action.
  - hold indicator appears only while holding and disappears on release/cancel.
- Update any test names/comments that mention “Reset button”.
- Add/adjust checks for quit hold not triggering on short press.

## Verification
- `./gradlew :app:testDebugUnitTest --console=plain`
- Targeted during development:
  - `./gradlew :app:testDebugUnitTest --tests '*TimerViewModelTest' --console=plain`
  - `./gradlew :app:testDebugUnitTest --tests '*TimerStoreTest' --console=plain`
  - `./gradlew :app:testDebugUnitTest --tests '*RestAlarmReceiverTest' --console=plain`
- `./gradlew :app:connectedDebugAndroidTest --console=plain` (or set `ANDROID_SERIAL`).

## Manual checks (real device)
- Watch/phone: no bottom Reset button.
- Watch: two remaining action buttons (Quit + Start/Pause) are large circle-part/arc controls that fit the round screen.
- Top Quit requires 2s hold; shows destructive (red) hold feedback; fully resets (Set 1, ready, selected duration, session ended) and keeps preset/bell settings.
- Running rest: hold countdown 2s => skip (set +1, ready, selected duration, session still active), with normal finish feedback and green/teal hold progress.
- Paused/not running: hold countdown 2s => soft reset (ready, selected duration, `Set: 1`, session still active), no finish feedback, amber hold progress.
- Releasing before 2s never triggers skip/soft reset/quit.
- Natural finish still works and no double-count with skip.

## Update (2026-12-24): implemented layout
After seeing it on the emulator, the layout changed: Quit is the **top** band of the round screen (not bottom right), ▶/|| alone is the whole bottom band, and `Set: N` moved inside the countdown box under the status. On the phone, Quit ("Hold to quit") is at the top and `Set: N` is in the countdown box too.
