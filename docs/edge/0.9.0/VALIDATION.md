# Implementation order and acceptance

Each stage can be reviewed on its own. All device cases here are proposed for future builds. [Executed checks](RESULTS.md) cover local reference models and a browser walkthrough.

## What would help from the current 0.8.0 trial

Keep using the installed build normally. An optional note about a rough transition needs only the route, expected landing point and actual landing point. No personal titles, journal text, screenshots, search words or vault exports are needed.

| If you notice this | Useful detail | Design it informs |
| --- | --- | --- |
| Back takes you somewhere unexpected | Which screen you started on, which control you used and where you landed | Caller history and focus restoration |
| Calendar jumps or a button disappears | Week or month, grouped or timeline, keyboard and text size | Anchored changes and layout |
| A plan needs moving | Task or activity, whether it has times, and whether it spans midnight | Move eligibility and time choices |
| A milestone is hard to find | Whether you looked by entry date or accomplishment date | Universe month and Journal navigation |

A lock wiping private navigation is intentional. Report any old content visible after a lock separately. No test run, background monitoring or data collection is scheduled by this design.

## Phase 1 · Navigation and motion

1. Implement a plain Kotlin route reducer and one visible-session owner. Test opening the same item twice, competing navigation, cancelling Back, nested detail returns, direct top-level switches and bounded history. The most recent valid intent wins. A cancelled gesture produces no change.
2. Extend PLAN search results and connected cards to retain stable plan identity. Test duplicate titles, date moves, deletion, unlinks, a changed query, a later results page and a Calendar cover being restored. Verify the exact row, offset and accessibility focus wherever still available. No jumps to unrelated records.
3. Connect day, timeline and search state restoration. Exercise successive week arrows in one frame, rapid month/week toggles, keyboard dismissal, orientation changes and loading a slow day. Never display day A's plans under day B. Resume only in the same authorized epoch.
4. Add directional incoming motion and a zero-motion path. Exercise sheet and utility returns, journal draft guards and chat composer state. Run lock, background, cover and permission revocation during each read, entrance, edit and Back gesture. Inspect the first protected frame and accessibility tree for old content. Verify no cached private snapshots or saved navigation state.
5. Measure on disposable API 31 and 37 environments first. Compare the same workload with 0.8.0 and a future S23 test build. Use 30 paired iterations after warm-up, with the actual refresh rate recorded. Capture input to first response, time until the correct row is focusable, frame deadline misses and peak memory. Separate cold data reads from warm transitions. Treat any wrong target, stale frame or lost draft as a failure regardless of timing. Investigate a regression in p95 latency or missed-frame rate before adding more motion.

## Phase 2 · Day review and Move

1. Deliver the read-only summary in the existing Up next sheet. Compare ordering and counts against the agenda for zero, one and 100 plans, pinned and overdue tasks, newly completed work and an overnight continuation. Check a fixed routine and paused timer have explanations.
2. Add eligibility, date selection and conflict preview with no writes. Try a due-time task, a date-only task, a partial activity, a full activity, a midnight end, no later slot, a full target day, a gap and a fold in the device zone. Test both 12-hour and 24-hour display. Changing time or date retires approval.
3. Add the guarded write. Replay the 10:00–10:45 example. Change a blocker without changing overlap minutes. Start a timer after review, complete or delete the plan, press Save twice, cancel the session and force a failure immediately before success. Verify unchanged tables on rejection. Verify exactly one revision bump and preserved links on success.
4. Open an isolated schema 15 vault seeded by 0.8.0. Move one plan linked to a private journal and another linked to a writer passage and work block. Check the original and destination days, Search, priority and Connections. Remove sources independently. Confirm no link resurrection, new share grants, chat turns, Memory changes, habit credits or lost drafts. Reopen and restore an encrypted archive in a disposable package.

## Phase 3 · Personal Universe

1. Read existing stars through the Journal store. Test no stars, one, equal titles, 68 on a single day, 5,000 entries over five years, pagination across a month boundary and a milestone recorded for a different date than its source.
2. Verify spring and autumn clock changes, changing zones during a query and exact first/last millisecond boundaries. The selected month must agree with Journal. Verify the query plan uses `stars_day`.
3. Check selection in the map and list, cancellation, opening the source with a separate unsaved draft, renaming, unmarking, deleting and recreating a star. Never substitute a same-titled entry. Confirm a task completion creates no star and browsing changes no grant.
4. Repeat with the model disabled and no network. Compare the vault tables before and after read-only browsing. Review actual S23 usability separately after the Calendar flow is accepted.

## Common release checks

Use synthetic content only. Test Light, Dark and AMOLED, normal and 145% font scale, 320 dp width, landscape, RTL, TalkBack, hardware keyboard and animations disabled. Essential actions must be named, reachable and at least 48 dp on Android. The text list must support every star action without using the sky. Keep the existing host, JVM, migration, model access and APK policy suites. Record native performance and device-version evidence before making any release claim.

**E-07 remains deferred.** Preserve the original 16 fixed checks and score the turn-62 case separately in a later model investigation. Current 0.9.0 design work never changes the production prompt, scoring or stored results.
