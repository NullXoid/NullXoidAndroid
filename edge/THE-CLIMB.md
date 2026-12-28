# The Climb · Edge 0.10.0 · build 24

Open **Calendar → Habits** and create or customize a habit. Assign a result to each visible button, save and open **The Climb**. The default is **Log only**. “Suggest results” fills in choices for the standard labels so you can review them before saving.

## Reading the climb

- Build, Reduce and Stop each have their own history. A day on track adds one to the current run and lifetime total. Partial effort and empty days leave both unchanged. A setback restarts the current run. Your total and best run survive.
- If one day includes both a setback and a day on track, totals pause before that date. Choose which result counts. Both entries remain in History. Correcting a result, removing a tap or moving a session can reopen a decision and change milestones.
- Monitor counts observations and distinct dates. It has no success or failure score.
- The scene follows lifetime days. Markers at 1, 7, 30, 100 and 365 represent the first time a run reached each length. Use the labeled controls below the scene. The scene can collapse and respects reduced motion.

## Keeping context private

Write a reflection on a check-in. It stays in the encrypted vault and appears in Calendar search results when Calendar is visible. A marker note can reappear on a later setback only if you opt in. Day 7 takes priority. **Stop showing this** keeps the note. A restored backup starts with resurfacing disabled.

**Ask once** requires an already loaded local model. Select an exact excerpt and enter a question, review them, then confirm. The request uses a fresh turn with no conversation history, automatic retries, journal retrieval or saved memories. Leaving the sheet discards the temporary answer. Save reflections before locking.

**Plan a small step** opens a blank Calendar editor. Linking a milestone requires a separate Journal star and confirmation. Removing the connection preserves both sources. Changing the check-in can remove the connection, and deleting it removes its reflection. No check-in changes a Journal sharing permission.

## Upgrade and validation

The first vault unlock migrates schema 15 to 16. Existing action labels and taps are preserved without inferred scores. Older builds cannot open schema 16. Keep a pre-upgrade encrypted backup and its separate recovery secret for rollback.

The [original design and acceptance plan](../docs/edge/0.10.0/README.md) is a design snapshot. This Android implementation uses the existing secure Calendar dialogs and explicit confirmations. It does not include a post-deletion undo queue, automatic Journal creation, or on-device performance and model qualification results.

Regression coverage includes `ClimbTest`, `JournalBrowsingChecks.climbLifecycle`, `VaultDeviceChecks.climbScreens` and `checks/planner-sql.py`. Use disposable vaults for instrumentation. Device-dependent acceptance remains separate from unit tests and synthetic screens.
