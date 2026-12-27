# NullXoid Edge 0.9.0 · Transitions, Calendar and Personal Universe

Design proposal · 27 December 2026 · Build order chosen by Xase

**Start with a return path.** Search for “print”, open the result for a specific activity and press Back. The same result should have focus, at the same point in the list. If you move that activity first, Back should show its new schedule. At no point should the user see a different day's private plans under the new heading.

[Try the offline walkthrough](review.html) · [Engineering contract](CONTRACT.md) · [Validation and release order](VALIDATION.md)

## 1 · Seamless transitions

Continuity has three parts. Preserve the user's place, show only current data and make movement legible. The first implementation slice is Search → Calendar → Back. Apply the same contract to Connections, Journal, Discuss, Memory and the new milestone view. Keep the Journal and Discuss pager, Calendar landing screen, dock, chooser and independent drafts.

| Journey | Destination | On return |
| --- | --- | --- |
| Search → activity | Correct day, tab and expanded plan, even with duplicate titles | Same query, scope and result when still valid. Refresh on change. |
| Calendar → day review → Move | One temporary review for the selected plan | Cancel returns focus to its Move button. Saving removes the spent review from Back history. |
| Connections → saved plan | The original plan ID and its current date | Re-read the source card if still visible. An unlinked card cannot be restored from an old snapshot. |
| Discuss → Journal entry | Existing draft protection runs before opening | Keep the original thread, message position and unsent draft. |
| Journal → Universe → star → entry | The star's own date and its exact source | Back returns to the star, then the selected month and list position. |

### What changes from 0.8.0

The current app already animates incoming pages. The structural gap is that some destinations carry only a date or tab. A utility screen can replace its caller and Back can drop directly into the pager. Local list and expanded-row state can disappear during recomposition. A longer animation would leave those problems in place.

- Keep a short in-memory history of where a detail was opened. Store references and position, with the query remaining in its existing visible-session owner. Re-read records on return. Never retain an outgoing private view, screenshot, transcript, preview or approval token to make a transition.
- Preserve the header, dock and date strip. Animate the incoming body once. Restore the target before revealing it. If a read is slow, show stable neutral geometry for that destination. If a newer navigation wins, discard the older result.
- Use native Back, toolbar Back and Cancel consistently. One gesture unwinds one layer. A cancelled Back gesture leaves the screen and approval exactly as they were. Dismissing a keyboard should never also dismiss a review.
- A lock, background transition or loss of authorization immediately removes private UI, cancels pending reads, closes reviews and drops the history. Calendar cover and Memory visibility remain independent. After unlock, start fresh.

### Motion specification

| Event | Proposed treatment | Input and accessibility |
| --- | --- | --- |
| Open a top-level page | Keep the existing incoming 7 dp rise over 165 ms | No replay on a clock tick, result refresh or state change within the page |
| Open detail / return | 12 dp logical horizontal entrance over 165 ms, direction reversed on return and mirrored for RTL | Restore focus to the opener. No second animation under a pager swipe. |
| Open a review | One incoming 14 dp rise over 210 ms | Focus the title once. Return focus to the initiating row on cancel. |
| Expand a row / change week or month | Keep the current 175 / 210 ms size changes with the selected day anchored | New taps update the requested date immediately. Cancel superseded reads. |
| Change slot or filter | 140 ms tint on the affected control only | Announce the change in overlap as text. Avoid moving the primary action offscreen. |
| Reduced motion or animations off | Zero-duration placement, identical final focus and selection | Follow Edge and Android preferences. No travel, decorative pulses or forced haptics. |
| Lock or cover | Remove protected content in the same state change | No outgoing animation or accessibility nodes from the former view |

These are proposed timings. Measure frame delivery on the S23 separately from database latency. Prefer a stable, immediate change over animating while the destination is uncertain.

## 2 · Calendar day review and rescheduling

**Review day** extends the existing **Up next** sheet. Use a single compact summary on the selected day. Keep the timeline and grouped view, priority toggle, Open action, manual editor and weekly journal reflection. No new bottom navigation button, mandatory daily prompt or background job.

1. Show open and completed counts for plans starting on this date. Priorities come first, then overdue tasks and scheduled times. An overnight continuation opens its starting date. It never receives a second count or a second Move action.
2. Open **Move** from an eligible row or its expanded timeline detail. Show the original date and time, destination date and any possible start-time change. A task keeps its due time. An activity keeps its duration when both ends exist. Leave missing times blank.
3. Show overlap minutes and a timeline without exposing other titles. Offer a later opening when one exists. A suggestion updates the draft. The original schedule is still intact.
4. **Review move** shows before and after. A conflict needs an explicit acknowledgement for this exact review. **Move activity** or **Move task** performs one guarded write. A stale record, changed conflict or new timer returns a clear reason and requires a fresh review.
5. Offer **View destination day** and **Back to original day**. Refresh both days, adjacent overnight appearances, search results and connection cards. Keep the same ID, priority, links, steps and task progress. A move never completes work or creates an entry.

**Worked example.** “Print the proof” is on Sunday, Dec 27 from 10:00 to 10:45. Monday has a 10:30–11:00 activity. The same time would overlap by 15 minutes. The first later 45-minute opening is 11:00–11:45. Selecting it clears the conflict. Cancelling leaves Sunday intact. Saving changes one row, and its original journal connection still leads to it.

The first release moves one unfinished, independent occurrence at a time. A running, paused or uncertain timer keeps its source and task in place. Routine-bound activities remain in the routine workflow. Manual editing remains available under its existing rules. Bulk rollover, recurrence changes, notifications and automatic scheduling stay outside this proposal.

## 3 · Personal Universe

Start with **Journal → Milestones → Universe**. The user already decides what counts as a milestone. Use the existing confirmed stars to create a quiet monthly view with an equivalent chronological list. Every bright, selectable star corresponds to one record. Background specks are decoration and have no labels, progress value or interactions.

- Show the month, count and selected title. Select a point or list row to see its date and optional description. Opening the original entry is a separate action with the existing draft and access checks.
- Group by the milestone date, even when its journal entry was written on a different day. Use the same local boundaries as Journal. A change of time zone refreshes the month and selection. Preserve the stored value.
- On small screens or crowded days, use an accessible list and a bounded visual selection. Do not shrink touch targets to fit. Zero stars gets a description of how to mark a milestone in Journal, without inspecting entries for suggestions.
- No automatic awards for finishing tasks, reviewing a day, sharing with Discuss or returning after a break. No streaks, points, compulsory use or loss of past achievements. The view works with models off.
- Editing a milestone updates the existing star. Removing it or deleting the source removes it from Universe on the next valid read. No extracted entry body, cached sky, duplicated text or model permission survives elsewhere.

**After the first view**, consider manually named constellations. A user picks existing stars, previews membership and explicitly saves a group. Deleting a group would remove membership only. This needs a separate encrypted schema, restore and deletion review. The proposed 0.9.0 view needs no new tables. Project planets, chapters, years and replay can build on explicit membership later.

## Boundaries and feedback

This proposal keeps the 0.8.0 vault format at schema 15 and the existing companion app. It introduces no new permissions, network calls, background scanning, model prompts or changes to recall, memory approval or sharing. The Qwen3 wording issue is deferred as E-07. No model upgrade is required for these features.

The 24-hour 0.8.0 trial remains independent. Real observations about losing one's place, awkward Back behavior, crowded controls or moving plans can change the details before implementation. No result from that trial has been assumed.
