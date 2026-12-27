# Edge 0.9.0 · Getting back to a plan

Local implementation · Build 23 · The debug app is **Edge Universe Preview**. The existing preview package ID is unchanged. Installing it over another Edge debug preview would replace that preview. The normal release package remains separate from the preview.

[Design decisions](../docs/edge/0.9.0/ARCHITECTURE.md) · [Original engineering proposal](../docs/edge/0.9.0/CONTRACT.md) · [Backlog](../docs/edge/BACKLOG.md)

## Navigation

Open Search, choose a Calendar result and select **Open day**. The timeline expands the selected plan by ID and revision. Back returns to the results. If the item changes, the app checks the current search snapshot. A missing or stale match cannot open an unrelated plan with the same title.

The route history holds at most eight callers in the current visible session. The Calendar bookmark keeps the day, tab, view, expanded row and list position. Search keeps query and scope in its existing session and reuses page cursors only for a current snapshot. Discuss can restore a message sequence and offset within the same conversation page. Opening a linked plan or Memory can return to a fresh view of Connections. An explicit top-level switch clears the caller stack.

The incoming view moves 12 dp across the screen on a detail jump and reverses direction on return. Ordinary arrivals keep their 7 dp rise, and reviews use 14 dp. Edge motion preferences and system animation controls still apply. The history has no disk representation and is discarded on a lock or background change. Revealing a covered Calendar remains a separate action.

## Day review and moves

Open **Calendar → Review day**. Plans count on the date they start. Open work appears in priority order with its existing Open and Prioritize controls. Completed items have a separate section. An overnight continuation opens the original date.

1. Select **Move** beside an eligible plan, or use **Move activity** or **Move task** in its details. The initial suggestion is the day after the original. Choose a different date if needed.
2. A task keeps its due time. Partial activities keep their missing boundaries. A fully timed activity can take another start while keeping its duration. Overlap checks include adjacent days, skip the plan itself and show only the busy intervals. Select the suggested opening or choose a time manually.
3. **Review move** shows both dates and times. Keeping an overlap requires acknowledgement. Returning to edit clears the acknowledgement. Only **Move activity** or **Move task** on this review writes the change.
4. View the destination day or return to the original day. If a save result is uncertain, inspect Calendar before starting another move.

Moves reuse the controller's single five-minute planning session. Edits retire the preview. Day or time-zone changes, lock, backgrounding and cancellation invalidate it. At commit the vault rechecks the current row, revision, original schedule, timer, routine and habit constraints, 100-item day limit, duration and exact conflicts. The write changes day, start, end and revision on one open row. It cannot relink sources, move a dependent task, rewrite recorded work or complete an activity. A timer's source and task stay put even while paused. Routine sessions and completed plans use the established detail and correction tools.

## Personal Universe

Open Journal and tap the star next to the date control, or choose **Personal Universe** in the entry filters. A point represents a milestone already confirmed in Journal. Select a point and tap **View milestone**, or open a dated list row. **Open journal entry** uses the ordinary draft guard and rechecks the source's star ID.

The view reads the existing milestone timestamps using calendar-month boundaries in the current zone. Each page contains up to 32 items with a date and entry cursor. The map uses separate 48 dp targets. A crowded page uses the chronological list alone. Removing a milestone or its source updates the view. No plan, conversation or daily review generates a star automatically.

## Scope

Vault schema 15 and the Models companion are unchanged. No new permissions, model prompts or background services were added. Named constellations, automatic schedule changes and changes to Qwen3 remain outside this build.

### Regression checks

- `EdgeContinuityTest` covers navigation bounds, list ordering, date and duration arithmetic, invalid times, interrupted timers and selection reset.
- `JournalBrowsingChecks.reviewedMove` checks SQLCipher writes, rejected approvals, simulated revocation after the update, stale blockers, a new timer, duplicate titles, links, priority and a due-time task.
- `JournalBrowsingChecks.universePagingAndSources` covers 68 milestones at one instant and a 69th at the following month's boundary, including rename, removal and source deletion.
- `VaultDeviceChecks.upgradeExistingV15WithoutRestore` opens an existing schema 15 installation and checks its original wrapper.
- `VaultDeviceChecks.continuityAndUniverse` is a fresh-install, English x86_64 emulator test with a disposable credential. It exercises Search → plan → Back, day review, the conflict and suggested slot, destination expansion, Universe → source → Back, then lock and unlock. Its captures are generated from synthetic data in the disposable test app only.
