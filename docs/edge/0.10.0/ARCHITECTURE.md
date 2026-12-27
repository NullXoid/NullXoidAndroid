# NullXoid Edge 0.10.0 · The Climb

**Design for review** · Starting point [0.9.0, build 23](../../../edge/CONTINUITY.md) · [Try it offline](review.html) · [Engineering details](CONTRACT.md) · [Release checks](VALIDATION.md)

## The experience

Open **Calendar → Habits → The Climb** on a habit. The everyday buttons stay on the list for a quick log. Open the illustrated detail when you want to see where you have been, reread something that helped, or choose your next step. The screen works in an unlocked vault with no model installed.

A reader puts their phone away on 17 nights, logs one slip, then records another 30 successful nights. Today they log **I slipped**. The route stays illuminated, the figure pauses and the previous markers remain. The reader can choose to see a sentence they saved on the seventh successful night. Tomorrow they put the phone away again.

| Moment | Current run | Best run | Nights on track | Earlier markers |
| --- | ---: | ---: | ---: | --- |
| Before tonight | 30 | 30 | 47 | 1, 7, 30 |
| After the slip | 0 | 30 | 47 | 1, 7, 30 |
| Next success | 1 | 30 | 48 | 1, 7, 30 |

**The path shows cumulative effort.** The current run is a separate number. A slip never sends the runner falling, dims the route or takes a previous marker away. The next success moves the figure forward exactly once. An intentional correction of a wrong log can change the underlying history. Preview that consequence before committing.

## Product decisions

1. **Choose how each habit works.** Keep the existing Build, Stop, Reduce and Monitor types and up to three visible custom actions. Show the outcome beside each label at setup. A person may keep ordinary logging only, enable selected actions or stop future scoring. Existing habits start with logging only. Never interpret old button text, infer an outcome from a linked activity or assume an unrecorded day failed.
2. **Count a date once.** Multiple check-ins remain independent records. A partial effort preserves the current run. Opposing answers on the same day ask the owner which best describes the day. No last-tap rule. A week without records is an empty week. Use the term *run* and explain it as days on track since the last recorded setback, with blanks and partial days skipped.
3. **Offer the reader's own words.** An optional short reflection belongs to a check-in. “Show me this at a future setback” starts off. After a slip, an eligible earlier milestone can offer a card titled *From your past self*. The reader can open, edit, stop resurfacing or delete the note. A reflection can also stay solely at its check-in as a message to a future self. Empty state offers *Write a note* or *Plan a small step*. No fabricated encouragement in the reader's voice.
4. **Keep milestones local to Habits.** The first time a run reaches 1, 7, 30, 100 or 365 credited days, its source becomes a route marker. Monitor uses distinct observation dates. Reaching the same threshold twice never duplicates a marker. There's no automatic journal entry, Universe star, background scan, notification, leaderboard, penalty or reminder.
5. **Keep earlier work available.** A goal change starts or explicitly resumes the separate history for that habit and goal. The confirmation shows both the old and proposed histories. Labels can change without rewriting earlier records. Only a reviewed action mapping applies to new logs. Each series has its own notes and measures.

## Four environments

| Goal | Landscape and feedback | Meaning of the numbers |
| --- | --- | --- |
| Build | Violet steps rising toward a ringed planet. A new step lights for a completed action. | Current run, best run and total days completed. Starting preserves the run. |
| Stop | A figure climbs from a shaded valley into a pearl sky. Earlier figures reach forward after a slip. | Days the owner explicitly recorded resisting. Catching oneself holds the run. |
| Reduce | A winding green ridge emerges as fog lifts. The path follows the owner's chosen alternative. | Days the agreed alternative was taken. Do not report a percentage reduction or assume how often the behavior occurred. |
| Monitor | A blue observatory under a growing pattern of stars. A lens turns toward the selected observation. | Dates observed and total observations. No success, failure, run, best, recovery or pressure to increase a count. |

For Reduce, the first version uses a chosen behavior such as “I took a break instead”. Frequency targets need an explicit measurement period, baseline, missing-data rule and separate design. Keep Monitor neutral even when the same quick-action text appears in another goal.

## On a phone

- Keep the existing Calendar, Routines and Habits tabs. One in-page detail under Habits replaces the prototype's desktop sidebar. The header has Back, a habit chooser and History. The normal Habits list retains its one-tap controls, weekly counts, routine connections and Customize.
- Use a wide illustration, one line of metrics and the habit's own quick actions. The primary action sits first. Give unambiguous navigation and utility actions icons with accessible names. Keep words on actions where the meanings differ. At large text sizes, put controls in a column and allow the scene to collapse.
- Show a marker strip and a chronological list with the same selections. A date opens **all** of its taps with their original wording and links. The selected check-in has an optional note and undo through a checked correction. When a day has opposing outcomes, offer **Review day** with the relevant records. Let users defer a choice. The rest of the log stays usable.
- On a confirmed setback, show the count of earlier successful days. If one eligible note exists, briefly illuminate the figures and offer the card. No compulsory recovery workflow. No replay on rotation, history reads, unlock, Undo or returning from another screen.
- Preserve habit, goal, date, selected marker and scroll position while visible. Back unwinds one sheet or detail, returns to its opener and preserves existing drafts. Lock, backgrounding or Calendar cover removes private content immediately. An empty or deleted destination never opens a similar title.

## How it connects

| User action | What happens | What stays private |
| --- | --- | --- |
| Save a reflection | One editable record in the encrypted vault, optionally eligible to resurface within this climb | No implicit search in other sections, chat history, Journal, Memory or model grant |
| Mark in Universe | Review a chosen marker. Link an existing confirmed Journal star, or write a private journal entry and confirm its star first. Confirm the link separately. | No silent copying of the habit label, reflection or date into an existing entry |
| Revisit a linked star | Journal keeps its normal month and source. A separate **View climb** action rechecks Calendar visibility and the link. | A covered Calendar exposes neither habit details nor a hint of the link |
| Plan a small step | Open a blank activity draft with the chosen day. Review times, overlaps and explicit Save through Calendar. | No automatic habit check-in, completion, sharing or persistent note link |
| Ask once | Preview an exact user-selected excerpt and question. Use a separate, temporary local inference request only after confirmation. | No implicit use of previous chats, nearby notes, Memory, journal context or saved transcript |
| Record a lasting takeaway | Deliberately write in Journal, then use existing Thought Organization and Memory review if desired. | Storing or revisiting a climb never writes Memory |

Search keeps finding existing habit actions under Calendar's current cover rules. Extend vault-wide Search to find a reflection when the owner searches an available Calendar scope. Opening a result rechecks the exact source. A covered Calendar contributes no counts or snippets. No entries in OS search or launcher shortcuts.

## Scope and release order

The proposal extends 0.9.0 on its own branch. The implementation sequence is scoring → encrypted history and reflections → native scenes → recovery interactions → Journal, Universe and Calendar → optional model and device qualification. Each stage has [exit checks](VALIDATION.md). The core experience ships independently of model performance. No change to the Models companion, Gemma recommendation or [deferred Qwen3 issue](../BACKLOG.md) is needed.

The first version keeps Universe tied to confirmed Journal stars. Manually named constellations could later group selected stars, including several climbs. Group removal would remove membership only. Cross-habit ranking, automatic constellation creation, frequency analysis, proactive model coaching and shared social progress are outside this design.
