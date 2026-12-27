# Engineering contract · The Climb

Proposed Android changes on top of `de17c3e`. The [reference reducer](progress.js), [SQL proposal](proposal-16.sql) and browser prototype run independently of the app. Kotlin names below are targets unless described as existing. Source paths are relative to [Edge](../../../edge/src/main/java/com/nullxoid/android/edge).

## 1 · One event history, several views

```text
Calendar / Habits ── quick tap ─┐
Routine / timed activity ───────┼─→ Connections.tap → habit_taps + optional climb_outcomes
History correction ─────────────┘            │
                                 validate original day and new day
                                             ↓
               VaultStore → ClimbData.read → ClimbProgress.fold → ClimbSnapshot
                                                       │
                 ClimbPage ← markers / counts / unresolved date / selection
                    ├─→ Reflection editor → climb_notes
                    ├─→ Confirm link → climb_stars ↔ Journal star → Universe
                    ├─→ Empty activity draft → existing Calendar save
                    └─→ Reviewed excerpt → isolated one-turn inference → ephemeral answer
```

Proposed package `climb/` contains a deterministic Kotlin reducer and UI-neutral values. `vault/ClimbSchema.kt` and `vault/ClimbData.kt` own SQL. `ClimbPage.kt`, `ClimbScene.kt` and `ClimbReview.kt` consume bounded snapshots through `VaultController`. Progress never needs a model, network, polling worker, attachment, journal body or new permission. No scoring logic belongs in Compose, an animation callback or a prompt.

### Inputs

- Series key = stable `habit_taps.habit` plus the **captured** `habit_taps.goal`. Keep separate histories for each of the four goals. Switching back to a previously used goal previews its numbers before confirmation. The current habit title is display text. Historical custom wording comes from the tap.
- Tap = stable ID, action ID, captured label, goal, local epoch day, stamp, optional plan and session flag, all already present. Add an optional one-to-one outcome snapshot. The reducer needs only series, tap ID, day and outcome. The absent outcome means ordinary logging. Default v15 history remains unscored and viewable. No automatic backfill.
- `climb_rules` maps current visible action ID to a confirmed outcome. Use `WIN` (day on track), `HOLD` (partial), `RESET` (setback) or `OBSERVE` (Monitor only). Offer “Log only” by removing the mapping. Allow several actions with the same effect. A newly created habit can offer suggested effects next to its known built-in actions. Show them before Save. Retained or custom labels never supply a classification.
- Monitor permits only OBSERVE and ordinary logging. The other goals permit WIN, HOLD, RESET and ordinary logging. In particular `I did it` has opposite possible meanings for Build and Stop. Preserve `I tried a new way` as a possible Build action, never silently turn it into a missed day. Reduce credits a declared alternative. Monitor counts observations with no negative classification.
- `climb_picks` stores the exact tap the owner chose when one date contains both WIN and RESET. Check the choice against that day's actual set at read and commit. Keep both original records. An explicit choice only resolves a conflict. There is no arbitrary priority by insertion order, wording, UTC timestamp or screen position.

### Reduction

Read the selected series through today's local epoch day. Order by `day,id` using SQLite binary ordering and canonical ASCII IDs. Group all classified events on a date. Legacy events stay available through History. Ignore gaps. Never infer a day from `stamp`, which may be zero after a correction or backdate. Bind a zone and local date to the read. Crossing midnight or changing zone invalidates the snapshot, keeps recorded dates intact and excludes temporarily future rows until their day arrives.

| Classified events on a date | Effect |
| --- | --- |
| None | Omit date from the projection |
| Only HOLD | Record partial effort, unchanged numbers |
| WIN plus optional HOLD | Increment current and total once, update best |
| RESET plus optional HOLD | Set current to zero, keep best and total |
| WIN and RESET | Use the validated pick. Otherwise stop at the first unresolved date and expose its date and the verified prefix |
| One or more OBSERVE | Add one observed date and the actual number of observations. Current and best are absent |

For a pending day show “Through [previous date]” or “No confirmed days yet”. Expose later raw logs in History. Suppress new milestone prompts, links from unresolved dates and reminder cards until resolution. After Save, continue to the next pending date. Leave unresolved work intact if the person skips this step.

**Thresholds.** On the first crossing of 1, 7, 30, 100 or 365 in this series, emit a point with step, credited date and source tap. Use observed dates for Monitor. After a reset the high-water mark prevents duplicates. On a homogeneous day use the first contributing tap in ID order. On a conflict use the chosen tap. Every record for the date remains available. A numeric threshold is neither a timestamp nor a row identity.

**Corrections.** Re-fold affected series for an undo, reclassification, date correction or removal. A real slip leaves earlier points intact. A correction can change the source tap of a point, even if the count is unchanged. Before committing a change that invalidates a point, show the affected markers, notes to be deleted and links to be detached. Require a fresh preview. Detach invalid links in the same transaction. Keep notes with their source tap unless that tap is deleted. Never transfer them to a substitute event. If a newly pending day obscures later points, hide those links until resolved, then recheck before displaying. No inference from a stale threshold.

## 2 · SQLCipher storage and restore

The checked [v15 fixture](../0.9.0/baseline-15.sql) matches the 64 existing CREATE statements. The [proposed v16 delta](proposal-16.sql) adds five tables and one index. No existing DDL changes. The app version and SQLCipher schema on this branch remain 0.9.0 and 15.

| Object | Purpose and lifetime |
| --- | --- |
| `climb_rules` | Active actions only. Save and deliberately reapply eligible mappings when existing action rows are rebuilt. |
| `climb_outcomes` | One immutable classification per scored tap, except explicit correction. Deleting a retired action cannot change it. |
| `climb_picks` | One selected opposing outcome per series and date. Invalidate on every change to that day's contribution set. |
| `climb_notes` | Optional private text on one tap. Revisioned, 1–2,048 UTF-8 bytes, reject NUL and blank-only input, 10,000 notes total. Reuse flag defaults off in the writer. |
| `climb_stars` | Explicit one-to-one existing star ↔ credited tap, with its threshold. No duplicate titles, dates or reflection text. One active link per series and threshold. |
| `climb_history` | Index on `habit_taps(habit,goal,day,id)`. Supports ordered progression and keyset History reads without loading labels or bodies on the drawing path. |

Preserve limits of 64 habits, 192 actions, 100,000 taps, 256 taps on a day and the existing database size ceiling of 256 MiB. Outcomes and picks are bounded by taps. At most 64 × 4 × 5 = 1,280 links. Count all notes including those on retired actions. Check actual page capacity before migration. A full database is an error with recovery guidance. Never prune a log, note or archive to make room.

**Migration target.** In `VaultStore.prepareSchema` extend the supported input list through 16. Keep all earlier version transitions and the exact v15 schema map. For version 15 begin a single transaction, verify that map, create the six named objects, verify the extended map and integrity, check cancellation and set version 16 before marking successful. A fresh vault follows the existing chain. A v16 reopen verifies the 70 objects without replaying DDL. Never use IF NOT EXISTS to tolerate drift. Preserve the application ID, vault key and wrapper on in-place update. Refuse newer unsupported formats.

**Validation target.** Run after the existing planner and connection checks on open and staged restore. Verify all foreign keys, primitive types, size and date bounds, goal compatibility, visibility, pick membership and opposition, link uniqueness, step validity and canonical IDs. A star must still resolve to a live journal entry. Compare associations to a fresh projection, accounting for temporarily future records and unresolved days. Reject malformed rows and mismatched references. A dormant link hidden by today's date or pending review conveys no authority. Honor cancellation between batches.

**Archive target.** Keep the current encrypted database snapshot and archive envelope. `VaultStore.restore` already opens the staged database before selecting it. Apply migration, validation and wrapper creation there first. Discard failed staging without changing the live selection. Qualify restore from 15, a 16 round-trip, interruption, insufficient space, wrong secret and unsupported versions on disposable encrypted databases. A 0.9.0 binary will reject v16. Preserve an independently verified v15 backup and recovery secret before a real upgrade. Returning to 0.9.0 requires that earlier compatible snapshot and loses later edits.

## 3 · Writes, reads and navigation

**Write paths to change together**

1. `CalendarEditors.HabitEditor` already allows renaming, retaining counts, hiding and reordering actions. `Connections.saveHabit` deletes and reinserts action rows. Read eligible mappings before that deletion. After insert, restore only explicitly retained visible IDs under the same goal. Reordering preserves meaning. A new ID, a hidden action or goal change requires a new choice before scoring. Existing routine suggestion rules still apply.
2. `CalendarPanels.habitList` and `Connections.save` both reach `Connections.tap`. Pass a reviewed ID, habit revision, expected mapping and date, including optional taps when finishing routines or timers. Show the outcome alongside a suggested tap. Validate again in the transaction. If the mapping changed, return to review. A single event ID is created once per submission. Rapid double taps must not commit twice. A separate deliberate second tap is allowed.
3. Insert tap and optional outcome together. Invalidate affected picks. Attaching an existing tap is linkage only. `Connections.updateSession` can move a session-created tap and zero its stamp. Recheck source and destination dates, occupancy, corrections and links. Manually attached taps follow existing overnight and unlink rules. Reopening work or detaching a plan leaves the recorded habit event intact. `Connections.move` continues to reject already logged work.
4. `removeTap`, edits, note saves, day resolutions and star operations carry expected versions and exact affected IDs. Guard changes with an opaque single-use review where consequences need approval. A stale day review cannot survive a new competing event. Compare the set of (ID, day, captured goal, outcome) including additions before committing. Revoke even if the replacement has the same text.
5. Extend the controller and store with the same gated commit pattern as `confirmMove`. Recheck visibility, authorization, epoch, actual Calendar reveal state, cover setting, snapshot revision, date, zone, expiry and cancellation before marking success. Keep disk I/O outside that gate. Cancel safely before the mark. After an uncertain result read by exact ID on the next authorized view. Never blindly retry. Increment the store revision, refresh calendar and search observers and notify the currently visible climb only after success.

**Read contract.** A call to `readForScreen` gets the current epoch, store revision, goal, local date and cancellation signal. Stream `SELECT t.day,t.id,o.kind FROM habit_taps t LEFT JOIN climb_outcomes o ON o.tap=t.id WHERE t.habit=? AND t.goal=? AND t.day<=? ORDER BY t.day,t.id`. Merge ordered picks. Bound working memory to one day's batch, five markers, counts and visible rows. Do one ordered pass per affected series, never one query per day or per list cell. The host oracle sorts arrays for clarity. Android must stream and check cancellation at least every 256 rows. Load History in pages of 32 plus one lookahead by (day,id). Keep day details available even when the group spans pages.

**Routes.** Extend `CalendarVisit` with a nullable `ClimbAnchor(habit,goal,day,tap?,step?,rowKey?,offset)` on tab 2. Keep anchors only in the existing visible-session owner and bounded `EdgeVisits`. Revalidate the exact target on restore. Ignore obsolete read generations. Back removes one layer and restores focus. Preserve the existing draft guard when entering Journal. A covered Calendar, expired epoch, hidden destination or revoked source clears the scene, semantics, selection, pending approvals and inference. Keep no private text, IDs or scene images in saved instance state, preferences, logs or notifications.

## 4 · The reader controls each crossing

**Reflection.** Use `PrivateField`. Identify by tap ID and expected note revision within an exact store snapshot. A create expects absence. A replace increments revision and asks again before making changed text reusable. Editing cannot silently renew earlier permission. Removing the reuse flag clears the current card immediately. Preserve saved notes on unrelated corrections. Discard private pending text when authorization ends. Make that limit clear at edit time.

**Recovery.** On a newly accepted current-day RESET in Build, Stop or Reduce, issue one local presentation event keyed to the committed change. A previously recorded reset cannot replay an animation. The static card may be revisited while that day's result remains a setback. Read only the IDs and flags of earlier credited points in this series. Prefer the first Day 7 note with permission, otherwise the most recent eligible marker. Fetch at most one body after rechecking the source, date, flag and revision. Show its original words and marker, without generative paraphrase. No eligible note means no attributed quote. A HOLD, Monitor event, unresolved date, undo, background update or backfill never initiates recovery.

**Journal and Universe.** Keep `JournalData.star` and `JournalIndex.writeStar` as the ordinary star path. Each Journal entry can have only one star. Offer a picker of confirmed stars, or enter the ordinary editor with a blank private draft after draft protection. The user confirms any text, star and date. Return to a separate link preview. Cancel there leaves an already saved Journal entry or star intact. Never overwrite a different association. On link approval validate (habit, goal, tap, credited day, step), (star ID, entry ID, entry revision, date, title), visibility and revision. Store tap, step and star ID. Follow by ID in either direction using live data. Read the body's contents only when the user opens the entry. Use the confirmed star's own epoch milliseconds for Universe month placement. Never compare that to a tap's epoch day. No changes to Journal recall, chat grants, memories or milestone count on linkage.

**Unlink and delete.** Removing a link preserves both sources. Star deletion or deletion of the Journal entry cascades only its association. Removing a tap deletes its outcome, choice if selected, note and association. Removing its habit has the corresponding cascade for all its taps. List these losses before accepting a destructive correction. A recreated star with the same text cannot revive the link. A changed Journal date can move the star's Universe month while preserving its identity. Re-evaluate navigation on every return.

**Calendar.** “Plan a small step” opens the normal activity editor with an owner-chosen day, no prefilled habit or reflection text, no routine, no suggested check-in and no automatic connection. Respect the existing draft, capacity, conflict, clock-change and save requirements. A scheduled activity alone cannot score. `PlanSource` currently represents entry, writer message or reviewed thought. Do not pretend a reflection is any of those. A future persistent plan link would require its own provenance and deletion design.

**Find a reflection.** Extend `VaultSearch.kt` with a Calendar-only source joined on `climb_notes.tap = habit_taps.id` and `habit_taps.habit = habits.id`. Respect the current cover check before even counting results. Match via existing literal `SearchText` with no additional plaintext index. Carry a proposed `ClimbTarget(habit,goal,tap,noteRevision)` in `Destination.Calendar` on tab 2. Resolve the hit within its original snapshot, then recheck epoch, visibility and existence. No queries, excerpts or result navigation survive lock. Search eligibility grants no model access. A user opening Search and explicitly including Calendar is distinct from a note spontaneously resurfacing.

**Discuss.** Offer a clearly separate *Ask once* sheet with a return path, no thread and no writes. The existing `PlanQuestion` answers a small closed set with local arithmetic. It cannot implement free-text inference. Add a separate inference adapter only after proving isolation. Show the exact selected excerpt and the user's question together, both initially empty until selected or entered. Bound each to 1,024 UTF-8 bytes, reject rather than silently truncate, and check the model's token budget. Send no title, ID, date, scores, links, transcript, memory, attachments or other notes. Treat the excerpt strictly as quoted user data. No tools, asset downloads, saving the response, automatic retries or prompt logs.

Use a single reviewed operation, with a single-use handle tied to epoch, visible route, source and note revision, selected range and exact text, question, loaded model identity and a monotonic five-minute deadline. Editing, switching model or route, cover, lock, background, rollover and revocation retire the handle. Verify before dispatch and again before accepting output. Isolate request history and native session state from ordinary Discuss. Cancel and dispose on any loss of authority, suppress even a late successful answer and discard the transient result on exit. If isolation, memory budget or availability cannot be established, hide the send action and preserve the core experience. A saved takeaway goes through deliberate Journal authoring and ordinary Thought and Memory review. No new Memory source is implied.

## 5 · Native visual and interaction design

| Layer | Compose target | Budget and fallback |
| --- | --- | --- |
| Environment | `Canvas` using four deterministic palettes, day/night contrast, ridge paths, planet or observatory, sparse stars | Cache geometry with `drawWithCache` by size, goal and theme. No private bitmaps, full-screen blur, continuous shader loop or WebView. |
| Path | Five thresholds, cumulative progress within the current segment and source markers | Interpolate credited totals between anchors 0, 1, 7, 30, 100, 365. Clamp beyond the last anchor and display the exact total in text. Never extrapolate a completion date. |
| Figures | Segmented limbs with planted feet, pale past silhouettes, a scarf and a brighter current figure | Move one short step on a newly credited day. Keep the current figure stationary on a setback. Reserve distinct horizontal slots for the latest three markers. |
| Recovery | Brief connecting light from earlier figures toward today's position, followed by a static card | One event, at most 800 ms. Honor Quiet and system reduced motion independently. Display the same note immediately in the static path. |
| Controls | A stable selection in numbered marker buttons and History. Semantic progress, date, note availability and a text equivalent for all state changes | Keep targets at least 48 dp. Wrap or switch to the list when crowded. Never require tracing an orbit or tapping a decorative star. |

Follow `EdgeControls.arrive` and `LocalMotionAllowed` for screen entry, detail and return. Do not run a second entrance under the pager. New progress and recovery happen only after a successful visible commit. A selected marker or explicit action remains focusable during the transition. Use the current accessibility announcement APIs once per meaningful change. The current color cannot be the only indication of outcome. A standard control can collapse the scene or restore it. No haptic on a setback. No private outgoing pixels or TalkBack nodes during cover or lock.

Keep the current and best run separate from the path. Monitor replaces the runner with an observatory and lights one additional observation date. The decorative sky cannot be mistaken for a selectable Universe star. The [web concept](review.html) approximates the native drawings and uses fictional data. Its three quick actions, scripted notes and compact scene show intent. Exact path animation, protected text input, draft handling, cover, model cancellation and device performance need Android checks.
