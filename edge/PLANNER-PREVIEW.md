# NullXoid Edge 0.7.0  •  Planner preview

Build 20 is an ARM64 debug preview. The existing Journal sharing controls remain in charge of what Discuss can see. Use a disposable vault. This preview shares the package ID of earlier disposable builds and can update their local data. Android may reject the update if the earlier build used a different signer.

## Try it on Windows

1. Extract the entire ZIP to a short local path. Keep the two folders named `edge` and `app` side by side. The Android project is in `edge`.
2. Use a Windows computer with a JDK 17 or 21, Android SDK Platform 36 and the Android build tools. The helper looks for Android Studio’s bundled JDK and the SDK under your Windows user profile. A first build needs access to package repositories.
3. Double-click `edge\Build-Edge-Preview.cmd`. It runs the debug unit tests and builds an ARM64 preview. A successful run opens the output folder with `Edge-Planner-Preview-0.7.0.apk`. If the build fails, the terminal keeps the error visible.
4. Copy that APK to your S23 Ultra and open it. Check that Android identifies **Edge Planner Preview**. Keep your regular Vault installed. Stop if Android proposes replacing your regular Vault or reports a signature conflict.
5. Create a disposable test vault with fictional examples. The debug package uses its own storage. Keep personal entries, recovery secrets, and real backups in your normal Vault. The planner works without a model.

## Browse first

Use the app freely before starting a timed test. Open **Screens → Calendar** and try moving between the three tabs. Here is one short example if you want a starting point.

1. In **Calendar**, add a task called *Finish the enclosure*. Leave the due time empty.
2. In **Habits**, create *Hands-on practice*. Rename a button to *I practiced*, save and tap it once.
3. In **Routines**, create *Enclosure workshop* with a goal of three sessions a week. Link the task and select *I practiced* as the suggested action.
4. Choose **Log session**, enter 45 minutes, and review the habit choice. Reuse the earlier tap. Save and follow the links in the session details.
5. The task should show **45 min · 1 logged activity**, the routine should show **1 of 3 sessions** and the habit should still show one tap. Use **Plan again → Plan once**. The second session should contribute zero minutes until logged.

Try **Plan again → Start now** for a timer or **Make a routine** to reuse the activity. Save before locking. Unsaved editor text is cleared when the vault locks. A started timer has a separate persistent record. A timer only adds minutes after review and save.

For a second example, select a **Monitor**, **Reduce** or **Stop** goal. Change the three quick actions to match the behavior. The history keeps the original labels. Select **Same action** when a wording change should keep an existing count and its routine link.

## Check the fixes

- Use a past Saturday and Sunday. Create a routine starting Saturday, with a suggested habit action. Record one Sunday tap. Log Saturday 20:00 to Sunday 08:00 and check that the editor offers to reuse the Sunday tap. Confirm one Saturday session and one Sunday habit entry. Shorten the session to end Saturday evening and check that the Sunday tap survives without a link.
- Skip today on a fixed routine. Change the schedule to a weekly goal or remove today's weekday. Confirm that logging is available again. Change it back and verify that the old skip stays cleared. Earlier weeks should keep their skips.
- Log one activity with blank minutes and another with 45 minutes on the same task. Check both the weekly total and the task line in a reflection. Expect 45 recorded minutes and one untimed activity. With only untimed activities the duration is unknown.
- Edit only the reflection title and press Back. Keep editing, then save privately. Check that a previous journal draft and its sharing settings are unchanged.

## Capture first impressions

Write down the screen, what you tapped, what you expected and what happened. Mention anything hard to reach with one hand, too small, too wordy, or hard to find. Use fictional examples in reports. Keep the first round informal.

## After feedback, run one 24-hour trial

Record the app build, phone, start date, local time and time zone. Pick a normal day that includes midnight. Use the same build throughout that run. Record problems as you encounter them.

| Checkpoint | What to try | Expected result |
| --- | --- | --- |
| Start | Record a 45-minute session and a second 30-minute one against the same task. Plan one more. | The task shows 1 hr 15 min, two logs and one separate plan. |
| During the day | Edit the first duration to 35. Reuse a tap and undo another. Mark the task done, open it and reopen it. | The total stays at 1 hr 5 min. Undoing a habit tap changes only its count. Existing activity details remain accessible. |
| Before midnight | Start a timer. Pause, lock, unlock and resume. | The pause adds no time. The unfinished timer is still available. |
| After midnight | Review the timer. Record an overnight activity with 20:00 and 08:00. Adjust the minutes to reflect actual breaks. | The session belongs to its start date and contributes once. Only confirmed minutes count. |
| Next morning | Reopen the app offline, check habit history, skip a scheduled date and undo it. | Saved records persist. Skipping changes the scheduled goal for that date. |
| End of run | Make a weekly reflection, review the exact text, save it privately and inspect Journal and Shared with AI. | The new entry appears in Journal. It stays out of Shared with AI until deliberately granted access. The earlier Journal draft remains. |

Stop early if the app loses data, unexpectedly shares information, repeatedly crashes or fails to unlock. Keep the current installation intact and record the last safe action. Use disposable data for upgrade and recovery testing.

## Build and verification notes

The prototype is based on `NullXoid/NullXoidAndroid` at `d535f4a8bb1dcbe258232f816d6de1842372b8d2` on `codex/edge-060-thought-organization`. This includes the 0.6.0 organization changes. The candidate uses version code 20 and extends the database from schema 12 to 13. Older supported vaults migrate through the existing steps. Legacy activities gain no inferred time or connections.

This branch includes the handoff plus subsequent corrections and regression tests. Applying the original patch again would duplicate changes.

| Verification | Local preview status |
| --- | --- |
| Java time combinations, overnight cases and model runtime host checks | Passed |
| SQLite schema and query checks, edits, links, rollback, historical goals and reopening | Passed with synthetic data on host SQLite |
| Debug APK, JVM tests, release source compilation and Android test packages | Passed |
| Host SQLite populated schema 12 → 13 rollback and preservation | Passed |
| Compose UI, SQLCipher recovery, Android test execution and accessibility | Pending |
| Owner signature, same-package upgrade and S23 Ultra trial | Pending |

The workflow's `organization-to-planner` job builds the pinned 0.6.0 application with a test-only writer. It creates a schema 12 vault and archive, then runs two paths on a disposable emulator. The in-place update checks UID, key wrapper, schema version, memory, saved and unfinished thought views, grants, drafts and plan records. The fresh restore checks the same records after a process restart with memory paused until the user opts in again. The two owner APK checks independently verify signed package updates from builds 18 and 19 when the artifacts and ABI are available.

From `edge`, run `bash checks/run-host.sh` with a JDK and `python3 checks/planner-sql.py` to repeat the local checks. The full Android build uses `./gradlew --no-daemon testDebugUnitTest assembleDebug assembleRelease`. The full repository also contains the existing isolated Android build and owner-signing workflow. Run device checks only on a disposable emulator or test installation. The new device tests cover upgrade, saved links, timer rollback, private reflection, archive recovery and the on-screen custom-action flow.

The debug application ID is `com.nullxoid.android.edge.testbuild`. The regular owner's package is `com.nullxoid.android.edge`. Keep the regular Vault on its existing signer and confirm an encrypted backup and recovery information before an approved upgrade. A schema upgrade can prevent older builds from opening the new vault. The preview script contains no signing credentials and never installs software on a phone.
