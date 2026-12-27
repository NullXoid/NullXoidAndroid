# Engineering contract · Edge 0.9.0

**Design only.** Proposed types and methods below are implementation targets. Android runtime, version code, signing workflow, database version and model catalog remain at the 0.8.0 baseline. Paths below are relative to `edge/src/main/java/com/nullxoid/android/edge/`. The host models are disposable examples.

## A. Preserve the return path

### Integration points

| Current path | Proposed change |
| --- | --- |
| `EdgeActivity.kt`, `EdgeNavigation.kt` | Keep the two-page pager and existing utility destinations. Route open, close, commit and security events through one visible-session owner. Replace unconditional utility dismissal on Back with a checked pop when a caller exists. |
| `vault/SearchResult.kt`, `vault/VaultSearch.kt` | Extend `Destination.Calendar(day, tab)` with an optional plan reference. Append `r.id,r.revision` to the PLAN projection, update its cursor mapping and check the record again on open. Other Calendar target kinds keep tab behavior. |
| `ConnectedCards.kt`, `vault/CardData.kt` | Pass `RelatedPlan.id` as well as the day. Resolve a live revision through the authorized connection before navigating. Remove the link if it is gone from the returned cards. Do not reattach it. |
| `VaultSearchPage.kt` | Keep query and scope in the current `SearchSession`. Preserve bounded cursor and scroll coordinates separately from disposable result groups. Reset a cursor when the snapshot, permissions, scope or text changes. |
| `CalendarPage.kt`, `DayTimeline.kt`, `DayTools.kt` | Give day, tab, week/month, timeline/grouped view, expanded ID and list position one owner per active Calendar visit. Hoist row expansion out of `remember(day,plan.id)`. Reconcile `key(vault.epoch,selectedDay)` and tab scrolling with an explicit restore. |
| `EdgeControls.kt`, `NullXoidOrb.kt` | Extend the incoming `arrive` behavior with direction and route instance. Reuse `LocalMotionAllowed` and `LocalScrollHaptics`. Avoid stacking two entry animations on a single action. |

### Route data and lifetime

```text
VisibleSession(epoch)
  current = Route(instance, target, generation)
  callers = bounded deque of ReturnPoint
  review  = none | existing Planning | existing Asking | proposed Moving

ReturnPoint = origin + anchor + focusTarget + offset + observedVersion
Anchor      = Calendar(day, tab, layout, expandedPlanId?, topRowKey?)
            | Search(sessionId, area, cursor?, stableTarget?)
            | Journal(entryId?, browserPosition)
            | Conversation(chatId, messageSequence?)
            | Connection(anchorRef, cardRef?)
            | Universe(month, starId?, listPosition)
```

Proposed limit of eight caller frames. Collapse duplicate opens and replace sibling dates, tabs and filters in place. On overflow drop the oldest return frame, never an editor or pending review. A top-level switch starts a new path after existing draft guards. Back from an unowned utility keeps the 0.8.0 fallback. A return reference conveys no read authority.

**Open.** Check the live epoch and current source authority. Resolve the destination through `readForScreen` using a cancellation signal. Commit the new route and its return point together after the destination is valid. If loading needs a placeholder, keep it generic and anchored. Superseded requests must neither push history nor apply focus. New date taps compute from the latest requested date, including when two land in the same frame.

**Restore.** Check that the epoch, route instance and request generation still match. Read fresh rows at the selected date. In a lazy list, map the stable key to its current index, restore the offset after measurement, then request focus exactly once. A new layout or font scale may require a new offset. Prioritize a visible focused row. If the row is gone, focus the section heading, announce the change and leave neighboring records closed. Never select by title. Prefer an explicit requested anchor over `list.scrollToItem(0)`. Do not restore an IME, an open confirmation or a covered Calendar.

**Search.** A `SearchHit.key` made from source and SQLite rowid belongs only to its snapshot. On a version change, discard pages, snippets and rowids. Re-run the current literal query under current cover and visibility rules. Restore a stable target only if present in the bounded page returned. Otherwise land on the refreshed section heading. Do not scroll through an unbounded history or expose extra results to manufacture continuity. If the target has moved between selecting and opening, offer to open the current day after revalidation. Deleted, inaccessible or expired targets get a neutral unavailable state.

**Back and motion.** Precedence is system keyboard, topmost modal/editor, child route, utility fallback, then platform. Use the existing editor protection for unsaved work. Handle predictive Back cancellation without popping, consuming a ticket or displaying private pixels behind the active screen. A completed gesture and the toolbar dispatch the same action. An incoming motion is keyed by route instance, independent of data refresh. Cancel it before switching or when reduced motion becomes active. Keep focus and accessibility semantics on the active content only. Never animate the entire vault subtree or use bitmap capture.

**Revocation.** `VaultController.background` already changes the epoch and dismisses planning. Clear references, animations, input focus, late read callbacks and pending navigation in the same security transition. A lock or cover preempts Back, dismissal animations and pending writes. Keep private navigation state out of saved instance state, `rememberSaveable`, logs, notifications, clipboard and external intents. Cold start and process death have no private navigation history. Durable journal and chat drafts keep their existing storage policies.

## B. Day review and Move

### Read model

Reuse `Planner.read`, `Connections.week`, `Agenda.items` and `upNext`. Count completed and open records by start date, independently of `agenda.overnight`. Up to 100 rows belong to a day. Reuse already loaded items for the summary and read eligibility by ID as needed. Do not run one query per row. Provide a clear empty state for days with no open work. Priority order is the existing `plan_first` membership, task overdue state, date, `orderMinute`, kind and ID. A completion count is informational and never a habit score.

### State machine

```text
Day → Review day → Pick date/time → Review move → Saving → Receipt
  ↘ expanded row ↗       ↑              │
                         └── Edit ──────┘
Cancel → previous live row       Stale → refresh, explain, review again
Lock / hide / expire → discard   Unknown commit → inspect Calendar
```

Add `Moving(epoch, planId, expectedRevision) : PlanningSession` beside `Planning` and `Asking`. Reuse the one-active-session limit, five-minute elapsed deadline, day and time-zone checks, and exact-object `issue` / `consume`. Start from an authorized Calendar read, never from a raw model response. A fresh review records the old and new date/time tuples, type, revision and immutable blocker list. Every edit retires the ticket and clears overlap acceptance. Guard the UI against a second tap and consume once under the store lock. Never restore a pending move on unlock.

| Input | Allowed mutation | Reject or redirect |
| --- | --- | --- |
| Open task | Change day only. Keep both stored boundaries, including an absent due time. | Changing time goes to Edit. No conflict computation for a deadline. |
| Independent open activity with both times | Change day or local start while preserving duration. Allow an end on the next day. | Equal times, invalid original duration, ambiguous or missing local times, clock transitions, unsupported dates |
| Untimed or partial activity | Change day, preserve both stored boundary values exactly | Never infer duration or invent the missing boundary |
| Timer source or timer task | None while referenced by `session_timer` | Explain active, paused or interrupted session. Provide the existing timer route. |
| Completed work, routine-bound session, habit-linked work | Outside the shortcut | Use existing detail or correction tools. Preserve skips and historical credit. |

A task referenced by other activities may move independently. Its children's dates remain unchanged. A linked activity may move without moving its parent task. Moving a priority keeps its `plan_first` membership. Source links are independent references. A removed link stays removed even if the plan survives. Never validate this move against a forgotten Memory preference or copy its text back into the item.

### Time and conflict rules

Use floating local minutes, `PlanTime.UNSET` and calendar epoch days. Validate years 1900–2100 including the overnight end. A timed activity's duration is `(end - start + 1440) % 1440`. Require `safeLength` for both timed intervals. For a single local boundary, require one valid zone offset at the target. Date-only values require no synthetic midnight. Recheck the captured system zone and local day before committing.

Reuse `PlanningData.conflicts` and `Conflicts.check` on the proposed item **with its original ID**. Scan unfinished, fully timed activities on the target date and both adjacent dates using `plans_day`. At most 300 candidates before exclusions. Compare half-open intervals, merge occupied minutes, exclude self and treat meeting boundaries as free. Review captures every colliding ID, revision and normalized interval, including overlapping blockers that do not increase the total minutes. Never expose those IDs or other titles to the chart.

Try later starts in 15-minute steps from the requested minute, stopping at local midnight. Skip the unchanged original slot, invalid wall times and candidates exceeding the allowed date range. If none fits, offer another date or manual time. Selecting an alternative creates a new preview. An uncertain time blocks Move, even when the user accepts overlap. Respect the owner's 12/24-hour setting and label the next day explicitly.

### Commit and recovery

A generic `Connections.save` can update session details, routine skips, habit associations and activity work. Add a narrowly scoped `Connections.move` backed by a shared planner validator. Keep manual editing unchanged. Do not pass a partially rebuilt item to the broad save path.

1. `VaultController.confirmMove` verifies live epoch, visibility, authorization, active session identity and calendar reveal. `VaultStore` serializes this operation and consumes the exact review once. Check cancellation.
2. Inside `fencedChatWrite` read the current row, matching ID, revision, type, open state and previous schedule. Revalidate `PlanItem.valid()`, allowed delta, revision room, timer/task and routine/credit guards. Require fewer than 100 **other** plans on the target day. A move adds no record, including at the 20,000-plan vault cap.
3. Recompute blockers and compare using `Conflicts.unchanged`. Compare the exact requested destination. Require explicit acceptance only for this review when overlapping. Abort if anything relevant differs.
4. Bind parameters in the order below. Require exactly one affected row. No replacement insert, delete, source query, preference lookup, credit, timer mutation or completion.

```sql
UPDATE plans
   SET day = ?, starts = ?, ends = ?, revision = revision + 1
 WHERE id = ? AND revision = ? AND task = ? AND done = 0;
```

5. At the existing success gate recheck epoch, active review session, visibility, cover, authorization, cancellation, deadline and local clock context. Mark success under the gate. End the transaction outside the UI gate. Roll back any failure before marking. Once marked, a later lock hides the response and must never trigger a retry.
6. On success, refresh the store revision, Calendar readers, search snapshot and connection views. Preserve unrelated drafts. Replace the consumed move screens with a receipt and keep the caller path. On uncertain disk completion, inspect the current plan by ID after a fresh authorized read. Never replay from a receipt.

No migration or new archive sections are proposed. The fixture in `baseline-15.sql` contains the 64 CREATE statements used by the host schema test, with no data. `move_reference.py` models the validation and update in ordinary SQLite. The final predicate in that example substitutes for Android's real revocation gate.


## C. Personal Universe

### Read model and entry point

Keep this as a Journal subview reached from the milestone controls in `JournalBrowser.kt`. Proposed `UniverseMonth` holds `YearMonth`, zone, vault revision, selected star reference, page cursor and at most 32 visible points. Implement a cancellable `JournalBrowse` query via `VaultStore` and `VaultController.readForScreen`. Only an explicit selection loads its optional description. Fetch the body only when opening the entry through the existing editor path.

`JournalPage.kt` stores a milestone at the chosen local day start as **epoch milliseconds**. `Planner.kt` stores **epoch days**. Compute month bounds with `month.atDay(1).atStartOfDay(zone)` and the next month's local start, converted independently to milliseconds. Never add 24 hours per day or compare `stars.day` to `plans.day`. Use the Journal conversion when travelling. Rebuild on a zone change without rewriting the original timestamp.

```sql
SELECT s.id, s.entry, s.day, s.title
  FROM stars AS s
  JOIN journal AS j ON j.entry = s.entry
 WHERE s.day >= ? AND s.day < ?
 ORDER BY s.day, s.entry
 LIMIT 33;
```

Use the current `stars_day(day,entry)` index. For subsequent pages add `AND (s.day,s.entry) > (?,?)` with the last **displayed** row's key. The 33rd row is a lookahead. A separate bounded-range count can supply the month total without fetching bodies. Reset cursors on revision or zone change. Never infer a star from activity completion, keywords, linked blocks or a date match.

### Layout, selection and deletion

- One card and one list use the same selection. Position a small page deterministically by local day and stable ordering. Resolve nearby points into distinct 48 dp targets. If the available area is too small, group same-day points behind a labelled count that opens the matching list, or show the list alone. No hidden targets or mandatory drag, rotation or zoom. Keep decoration out of accessibility semantics.
- Reuse existing theme tokens for Light, Dark and AMOLED. Honor quiet celebration, haptics and motion independently. Opening a month never replays celebration feedback.
- Read by star ID **and** source entry ID for detail. On refresh discard a deleted selection. `JournalData.star` upserts by unique entry and preserves the existing identity. `removeStar` and source deletion remove the marker. A replacement with the same title is a new selection. Keep `JournalIndex.writeStar` on the existing editor path only.
- A covered Calendar stays covered. A private entry is available to its authenticated owner without becoming eligible for Discuss. Opening a source reuses existing unfinished-writing protection. Universe creates no grant, outline, message, memory or telemetry record.
- If group editing is chosen later, review independent group rows plus memberships referencing stable star IDs with cascade on member removal. Specify empty group behavior, archive compatibility, restore, owner-approved names and deletion previews before choosing that schema. No inferred groupings in this proposal.
