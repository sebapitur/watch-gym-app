# Plan: Remove bottom Reset button and make top `↺` do the full reset

## Goal
Keep only one reset control: the top **`↺`** button next to `Set: N`. Remove the bottom **Reset** button near start/pause. Make `↺` perform the **full reset** behavior (the behavior currently implemented by the bottom Reset).

## Current behavior (two different actions)

| Control | Location | Tag / handler | What it does |
|---|---|---|---|
| Top `↺` | Counter row (`Set: N`) | `counterReset` → `TimerViewModel.resetCounter()` → `TimerStore.resetCounter()` | Sets counter to 0 (`Set: 1` shown). Does **not** stop a running/paused rest, does **not** change selected duration/remaining time. Ends the workout session only when there is no rest running or paused. |
| Bottom `Reset` | Next to ▶/\|\| | `resetTimerButton` → `TimerViewModel.resetTimer()` → `TimerStore.reset()` | Cancels ticker/alarm, stops current rest **without counting it**, returns to selected duration, sets counter to 0 (`Set: 1`), clears end/paused remaining, ends the workout session. Keeps preset and bell settings. |

## Desired behavior

Only the top `↺` remains. Tapping it does the full reset:

- Cancels the ticker and scheduled alarm.
- Stops the current rest **without counting it** (works while running or paused).
- Returns to the selected duration and shows `ready`.
- Sets the counter back to 0 (displayed as `Set: 1`).
- Ends the workout session (`lastActivityMillis` cleared).
- Keeps the selected preset and bell settings (bell volume / vibrate-only).

This means `↺` takes over the old bottom Reset semantics everywhere (watch + phone).

## Implementation plan

### 1) Watch UI (`app/src/main/java/.../presentation/TimerScreen.kt`)
- Remove the bottom `CompactButton` with `testTag("resetTimerButton")` and `onClick = viewModel::resetTimer`.
- Keep the start/pause toggle button. Adjust the bottom row so the toggle remains centered / appropriately sized with no empty gap.
- Change the top `CounterRow` reset action to full reset:
  - `onReset = viewModel::resetTimer` (preferred, reuses existing full-reset method), or equivalent.
- Keep `testTag("counterReset")` on the `↺` button (stable selector; update tests/docs for the new meaning) unless there is a reason to rename it.

### 2) Phone UI (`app/src/main/java/.../presentation/PhoneTimerScreen.kt`)
- Remove the bottom `OutlinedButton` with `testTag("resetTimerButton")` and `onClick = viewModel::resetTimer`.
- Make the start/pause button span/align appropriately now that it is the only bottom action.
- Change the top `CounterRow` reset action to `viewModel::resetTimer`.
- Keep `testTag("counterReset")` on the `↺` button.

### 3) ViewModel (`app/src/main/java/.../presentation/TimerViewModel.kt`)
- Keep `resetTimer()` as the full-reset implementation (it already matches the desired behavior).
- Remove `resetCounter()` if no longer referenced.
- If desired for clarity, consider renaming/adding a neutral name later, but not required; avoid unnecessary churn.

### 4) Store (`app/src/main/java/.../data/TimerStore.kt`)
- Keep `TimerStore.reset()` (full reset). It remains the source of truth for the `↺` action and is also used by test helpers.
- Remove `TimerStore.resetCounter()` if no longer referenced.
- No new stored fields; no store-schema changes.
- Keep `reset()` clearing only timer/session state and preserving selected duration + bell settings.

### 5) Tests

#### ViewModel unit tests (`app/src/test/.../presentation/TimerViewModelTest.kt`)
- Keep `reset_returnsToSelectedDurationAndToSetOne()` (it validates full reset via `vm.resetTimer()`), but confirm it still represents the `↺` behavior after wiring changes.
- Add/adjust a test only if needed to make the "single reset action" intent explicit (optional).

#### Store unit tests (`app/src/test/.../data/TimerStoreTest.kt`)
- Keep `reset_stopsTheRest_andGoesBackToSetOne_butKeepsThePreset()` (covers `store.reset()`).
- Remove or replace `resetCounter_*` tests that target `store.resetCounter()` if that method is removed:
  - `resetCounter_resetsOnlyTheCounter`
  - `resetCounter_endsTheSessionWhenIdle`
  - `resetCounter_leavesAnActiveSessionAlone`
- If `resetCounter()` is removed, ensure no remaining coverage depends on the old "counter-only" semantics.

#### Instrumentation E2E (`app/src/androidTest/.../TimerE2ETest.kt`)
- Update `start_pause_resume_and_reset()`:
  - replace `node("resetTimerButton").performClick()` with `node("counterReset").performClick()`.
  - keep/assert full-reset outcomes (`timeText` back to selected duration, `statusText == ready`, `counterText == Set: 1`).
  - consider renaming the test to reflect that `↺` is the reset control.
- Update `counterReset_goesBackToSetOne()`:
  - it can remain valid (full reset also resets counter to `Set: 1`), but strengthen/rename it if helpful to show it is now the full reset control.
  - optionally add assertions that a running/paused rest would be cleared if that case is covered here or in a dedicated test.
- Confirm no tests reference `resetTimerButton`.

#### Test helpers
- Keep `TimerStoreTest.resetForTest()` and `Context.clearTimerStore()` using `store.reset()` for full process-wide DataStore cleanup.
- No helper changes needed for preset/bell settings.

### 6) Docs (`README.md`)
- Update the Behavior/UI description:
  - remove the bottom Reset button from the "one dark screen..." line.
  - describe `↺` next to `Set: N` as the reset control.
- Replace the current Reset/`↺` distinction with the new `↺` full-reset behavior:
  - `↺` stops the rest without counting it, goes back to the selected duration, goes back to set 1, and ends the workout session.
  - note it keeps preset and bell settings.
- Update session-end bullets: session ends with `↺`, or by itself 15 minutes after the last timer activity (and remove the old special-case "↺ while no rest is running or paused").
- Update notification cleanup text if it mentions Reset by name ("removed on finish, Reset and preset changes" -> use `↺`/reset wording consistent with the UI).

## Verification
- `./gradlew :app:testDebugUnitTest --console=plain`
- Targeted tests while changing:
  - `./gradlew :app:testDebugUnitTest --tests '*TimerViewModelTest' --console=plain`
  - `./gradlew :app:testDebugUnitTest --tests '*TimerStoreTest' --console=plain`
- E2E (connected device/emulator, or `ANDROID_SERIAL=...`):
  - `./gradlew :app:connectedDebugAndroidTest --console=plain`
- Manual checks:
  - Watch: bottom Reset is gone; top `↺` stops a running rest without counting it, returns to selected duration/ready, resets to `Set: 1`, and ends the session.
  - Phone: same; layout looks balanced with only the start/pause button.
  - Confirm bell settings remain unchanged after `↺` reset.
  - Confirm no remaining references to `resetTimerButton` (and no dead `resetCounter()` / `store.resetCounter()` code unless intentionally kept).

## Notes / risks
- This removes the old "counter-only" reset behavior. After this change, users cannot reset the set number without also resetting the timer/session.
- `TimerStore.reset()` remains the canonical full-reset transition and should stay covered by tests.
- Because both screens share tags/behavior, E2E coverage will validate the new `↺` behavior on both watch and phone UIs.
