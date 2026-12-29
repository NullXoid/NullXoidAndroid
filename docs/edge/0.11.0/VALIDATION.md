# Implementation sequence and acceptance · Edge 0.11.0

This is the original acceptance plan. See [Android implementation](../../../edge/NAVIGATION.md) for the native paths and [design results](RESULTS.md) for the separate prototype tests.

## 1. Establish a deterministic path

- First add a failing regression against build 25. From a fresh Calendar, press Back. Compare with Discuss → Screens → Calendar → Back. Record whether the previous pager selection changes the fallback. Repeat after the owner opens the locked chooser and then unlocks. Preserve current tests as a baseline before changing expectations.
- Add pure Kotlin tests for the event model beside `EdgeContinuityTest`. Treat the [reference cases](check_navigation.cjs) as examples. Include duplicate titles, a renamed row, an expired memory, disappearing result, duplicate tap, deep chain overflow, rapid switches and a cancelled Back gesture. Distinguish two different IDs at the same page type. Never identify an item by its label.
- Wire the first vertical path through `EdgeScreen`, `EdgeVisits` and `EdgeNavigation`. Exercise Journal → Search → Calendar activity → Back → same result → Back → Journal. Test native Back, header Back, keyboard dismissal, RTL, swipe cancellation and rotation. A toolbar action and a system gesture must never pop two callers. Verify paged focus and position on a long list.
- Expand to Universe, The Climb, Discuss citations, Connections, Memory, Settings, timer and day review. Request a conflicting edit with a dirty draft, cancel once and save once. Verify no draft loss, chat generation or duplicate writes. A completed move can never be approved twice.

## 2. Make unlock and return independent

Implement the neutral gate, then introduce the optional shortcut as a separate change. Keep it off for existing installations. Use fake elapsed time and synthetic data in host tests. Follow with isolated API 31 and 37 device tests using the normal vault and app logic.

| Injection | Expected observation |
| --- | --- |
| Cold launch, switch off, manual Lock vault, process death, restored backup or replacement task | Fresh Calendar behind its normal cover after required recovery. No shortcut. |
| Switch on, The Climb overview, screen off, return after 30 seconds | No visible hint before vault authorization. One offer for Habits. Choosing it loads the current list. No selected habit, reflection or prior stack. |
| Background before screen-off, screen-off before background, idle during grace | Deadline is fixed at first interruption. A grace refresh is permitted only by the existing controller. A real screen lock always requires vault confirmation. |
| Return at 299,999 ms or 300,000 ms, time-zone change, wall-clock jump, second lock during offer | Deadline uses elapsed time. Exact cutoff, second interruption or expired choice returns to Calendar. No stale action is accepted. |
| Pending Android prompt, user cancels, second attempt, obsolete success callback | One pending action. One-second cancel guard retained. Retry never inherits a cancelled offer. A credential UI pause alone cannot be treated as an app unlock. |
| Covered Calendar, reveal once, leave, lock, search again | Cover still applies. No plan, active timer, counts or links in hidden areas. A shortcut cannot reveal it. |
| Ask once, live model output, voice capture, reminder, unsaved edit or pending reschedule | No event replay, inadvertent recording, text echo or consumed review. Verify draft persistence independently. Model selection remains cleared after lock. |
| Recovery choice, first backup, Android document picker, failed key, import or restore | No flash of private content or shortcut. Confirm explicit recovery, cancellation and protected replacement paths. |

Check hidden and locked views at the first frame, mid-transition and on the next frame. Inspect actual accessible nodes, keyboard focus, app switcher preview and overlay windows with synthetic data. Confirm no private data survives in saved state, preferences, logs or notifications. Verify loss of authorization while a read and a commit are racing. Failing the gate must block the write or report its actual committed result after a fresh authorized read.

## 3. Refine the visual shell

Test 320, 360 and 390 dp portrait widths, landscape with IME shown, a tablet width, standard and 145–200% text. Cover Light, Dark, AMOLED, Quiet, Reduce motion, platform animator scale zero, RTL and TalkBack. Check the compact dock and full labelled Screens fallback, gesture conflicts, 48 dp controls, accessibility traversal and return focus. Update the existing `OrbScreenChecks` orbital layout assertions explicitly. Keep coverage of chooser access and status, including the locked management tools.

Capture comparable frame timings for 30 warm Search → plan → Back cycles and 10 cold entries with the same synthetic fixtures and display mode on each build. Separate time to valid content from frame rendering. Compare median and p95, missed frame deadlines and long stalls. Investigate a repeatable p95 regression above 10% before release. Require zero stale private frames, double pops, stuck prompts, unintended writes and unrequested foreground launches. These are proposed gates, not measured results.

## 4. Verify the upgrade and the S23 separately

1. Prepare disposable build 25 data with an unfinished draft, two similar plans, a covered calendar, a linked milestone, a disabled memory and two conversations. Upgrade in place with matching test signer and isolated application ID. Verify the same ID, UID, schema 16, vault generation, key wrapper, grants and contents. Compare fresh encrypted restore separately, including failure rollback. A return shortcut cannot survive either path. Keep the companion unchanged.
2. Run the host, API 31/37 and package suites before any physical install. Compare the test app to the release source, validate signing and verify the existing preview and owner IDs before choosing a unique trial ID. Never replace an installed preview to run disposable tests.
3. After the owner's trial and separate authorization, use the S23 with fictional data. Have the owner authenticate on-device. Test side button with a confirmed secure lock, Home, Recents, launcher, idle timeout and an incoming interruption independently. Record only categorical foreground state, phase, route class, elapsed time and outcome. No credentials or personal text.
4. **Observe the first return without ADB input, activity launch or task movement.** If Home appears, log Home, then have the owner reopen Edge. If another app appears, leave it alone. If Edge appears, verify the neutral prompt. Record OS return, user re-entry, vault confirmation and shortcut choice as separate outcomes. Manual reopening is not evidence for automatic foregrounding.
5. Rerun Ask once isolation, 100-turn Gemma history, explicit grants and revocation, conflict correction, large-journal recovery and real Keystore rejection. Validate that launch, dismissal and navigating back never load a model. Remove only trial-owned packages and their temporary assets. Recheck release and preview identities.

## Inputs from the 0.10.1 field trial

Record ordinary observations only if they occur. A useful report is the path, expected destination, actual destination, first visible screen after unlocking the phone, whether a prompt appeared, and any clipped control or extra tap. No journal text, model input or credentials are needed. Compare these observations against the proposed Back and shortcut defaults before implementation. Leave the hardware tests, build number and signing workflow for a later request.
