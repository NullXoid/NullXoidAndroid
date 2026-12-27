# Edge 0.8.0 · Connected planning and vault search

This development branch starts at 0.7.1 commit `7ccf398`. Edge build 22 now upgrades SQLCipher schema 14 to 15. A vault opened by this build cannot be opened by a schema 14 build. Preserve a pre-upgrade encrypted backup and the separate recovery secret before a hardware trial. The debug app is called **Edge Connected Preview**. Its package is still `com.nullxoid.android.edge.testbuild`, so installing it over Field Preview would replace the trial build. Use a disposable emulator for now.

## From words to a plan

1. In Discuss, open the three dots beside your own message and choose **Plan this**. A saved journal entry also has a **Plan entry** shortcut. Alternatively, open Organize, keep a passage and save the view. Open that view and choose **Plan this**. You can do this with a private journal passage.
2. Choose the original quote, choose the saved wording or write a new title. Pick Activity or Task, select a day and optionally enter times and notes. A task has an optional due time. An end earlier than the start belongs to the next day.
3. For a chat source, turn on Memory and save a Preferences fact with topic **Work block** and value **45 minutes** to try the shortcut. Use **Check my work block preference**, inspect the scope and tap **Apply**. An explicit assignment in this conversation takes precedence. Entering times manually removes this dependency.
4. Select **Review private plan**. Edge checks unfinished, fully timed activities across the day boundaries. If times overlap, try the offered slot, edit the plan or explicitly accept that overlap. Only the final save adds a calendar item.
5. Open the day in Calendar. Choose **Ask once** beside the Discuss symbol, check the selected fields and choose a question. Review the exact disclosure before **Use once**. Title starts off. Duration requires date and a complete activity interval.

The approved plan is an independent private copy. Deleting the source or forgetting a preference leaves it intact. No task is completed, timer started, habit credited or sharing permission changed. **Remember original message** on a saved chat passage opens the existing Memory review for the original writer message. Journal passages have no Memory shortcut.

### Review lifetime

The vault controller owns one temporary planning or question session per visible epoch. Edits retire approval. A session closes after five minutes, a day or time-zone change, loss of foreground or lock. The write path validates live source text, saved view version, memory evidence and the actual overlapping intervals inside the fenced calendar transaction. Never replay an uncertain save. Inspect Calendar first. Questions use local field calculations with no model, saved turn or context change.

## Connections

Choose **Link to original** while drafting a plan, then verify the link on the review screen. The default is off. Schema 15 adds an encrypted appearance preference and references to the original entry or writer message. When applicable the link also references the precise kept passage or the specific saved work block revision. The plan and link commit together. Existing records are never linked by matching words.

Open the chain icon in a saved journal entry or **Connections** in the tray for your own message. A linked plan also has **Connections** in its expanded details. Source excerpts expand in place. Calendar cards open the relevant day and memory cards open the selected fact. A memory with an original writer message has a link back to the same set of cards.

- Connections only shows kept passages and approved, current, unexpired memories within scope. Memory must be on for saved facts to appear. At most eight cards per category are shown.
- The Calendar cover hides plan cards until explicitly revealed. No link adds model context or changes a grant.
- **Unlink this plan** removes references without deleting either record. Changing an entry, replacing a kept view or deleting a source clears the affected links. Forgetting a work block removes its reference while keeping the plan. Repeating an activity creates an independent copy.

## Search

Tap the magnifier in the toolbar or choose **Search** from the screen chooser. Search accepts a literal phrase, including punctuation and non-Latin text. Select **All** for previews grouped by section or choose a section for pages of up to 32 matches. Exact and prefix titles rank ahead of body matches within each page. **Journal filters** keeps the familiar date jumping, sort, sharing and milestone controls. A covered Calendar is omitted until **Reveal Calendar results**.

| Section | Searchable fields |
| --- | --- |
| Journal | Titles, bodies, saved drafts, dates, milestones, outlines, attachment names and saved voice-note text |
| Discuss | Your messages, assistant replies and saved drafts across chats |
| Calendar | Tasks, activities, notes, dates, times, checklist text, cues, routines, habits, actions, check-ins and timer titles |
| Thoughts | Draft and saved review cards, original passages, wording, labels and decisions |
| Memory | Topics, facts, categories, scope and unexpired versions, with older versions labelled |

Opening a result checks the vault revision again. Chat navigation resolves the original conversation and message page. Search does not grant model access. Attachment bytes, audio, secrets, deleted records and transient model output are excluded. No external search provider or second persistent index is used.

The UI waits 210 ms after typing. Superseded queries cancel their SQLCipher reads. The store uses encrypted journal folds and bounded rowid scans, then returns short snippets. The visible query belongs to the current unlocked epoch. Filters, selected results and private fields stay out of Android saved state.

## Visual changes in the 0.8.0 preview

- Scheduled days open on a time-ordered timeline. Expand a row for its actions. Scheduled tasks use due time, activities use start time or the only available boundary. Untimed items appear under **Any time**. The current-time marker refreshes each minute. Overnight activities also appear on their second date and open the original day. The list icon restores the grouped agenda.
- The three dots beside a sender open one tray. Your messages support **Plan this**, **Remember** and **Connections**. A regular assistant reply offers **Save to journal**. Source citations remain visible.
- The scheduling chart compares the proposed interval with other unfinished activities. Time labels support the selected 12-hour or 24-hour clock, including adjacent dates. The proposed-plan review enforces overlap acknowledgement. The manual Calendar editor gives an advisory preview and excludes the edited record.
- **Settings → Appearance → AMOLED** uses a black background with violet accents. It is a separate choice from Dark and follows the encrypted vault across backup and restore.
- Calendar opens at the selected week. Tap the month heading to switch month and week. The arrows step by the visible period. Both views use the locale’s first day of the week. The day picker still opens a month. The existing count query extends six days past each month boundary so a week can show the days on either side.
- Pencil actions edit an existing plan. The pencil with a plus starts a journal entry. The microphone opens voice options and never starts recording on its own. A filled send icon changes to a stop control during a turn.
- Standard toolbar icons have 48 dp targets, descriptive names and long-press tooltips. Explicit words remain on save, recall, sharing and confirmation actions. The calendar bin still opens a confirmation dialog.
- Pages arrive over 165 ms with a 7 dp rise. The chooser and full-screen review surfaces use 210 ms and 14 dp. Scope changes tint over 140 ms. The calendar grid changes height over 210 ms. The new transitions follow the app and Android motion settings. A lock drops the private UI immediately without an outgoing animation.

### Checking the interface

On an isolated emulator, run the disposable UI checks with synthetic browsing fixtures. The navigation test exercises the calendar week and month, rapid paired arrow presses, task and activity editing, named icon controls, keyboard insets and secure lock. The launch test clears a search, finds a message, edits and saves a proposed plan, asks one question and verifies the original draft. Repeat that flow with Android font scale 1.45 and animator duration scale 0.

The visual pass ran on a disposable API 37 emulator with a 1080 × 2340 display at 440 dpi. Light and dark navigation passed, including keyboard checks, app backgrounding and secure lock. A rapid week change originally left the wrong day selected. The regression test now presses both arrows in one frame and verifies the day. The search-to-plan flow passed at standard size and 145% text, the latter with animations disabled. The 125 Edge and 25 downloader JVM checks and ARM64 debug and unsigned release package checks passed. No physical-device measurements were taken for this pass.

### Five-upgrade validation

On December 26, 2026, disposable API 37 and API 31 emulators passed the revised planning path. A proposed 10:00–10:45 activity collided with 10:30–11:00. The test checked a 15-minute overlap, verified the blocked save, applied the suggested 11:00 slot and reopened the editor before saving. It followed the connection from the activity, inspected a journal link, asked a one-time question and verified that the original chat and draft remained intact.

- API 37 also passed the full navigation and secure-lock suite, an enlarged-text run with animations off, and a schema 14 upgrade from build 21 with the same UID and wrapper. Both APIs passed the linked-card lifecycle and encrypted organization recovery checks.
- Tests covered source deletion, explicit unlink, keeping independent plans, excluding a plan from its own availability check and restoring AMOLED. The host SQLite suite checked rollback, successful reopen and preservation of existing records.
- 127 Edge and 25 downloader JVM tests passed. Both ARM64 builds passed the package and alignment checks. The release artifact remains unsigned. No S23 install or hardware performance measurement was performed.

## Further work

The previous schema 14 design sketch is obsolete. A dedicated move workflow and optional model-assisted suggestions are outside this first implementation. Existing Calendar editing remains available.

## Local validation on December 26, 2026

Tested code at `1ba0d7b`. The S23 trial and its source checkout stayed on 0.7.1. All device data below came from fictional fixtures on disposable x86-64 emulators.

- The JVM suite passed 125 Edge and 25 downloader tests with no skips. Host runtime checks, planner SQL tests and model catalog generation checks passed.
- Android API 37 passed six checks including fixture creation on 0.7.1, in-place upgrade to 0.8.0, encrypted records and wrapper verification, planning, search, scale, and the interactive launch and lock flow. The package UID stayed the same.
- Android API 31 passed ten checks on the identical emulator APK pair. These covered planning, search, scale, the launch and lock flow, voice and timer storage, recall, planner connections, Memory, organization and chat deletion. An earlier run lost an ADB wake command between tests. A clean run passed.
- Both final UI runs searched across sections, opened the matching conversation, chose a writer title, saved one activity, used a temporary Calendar question and checked the original message count and draft. The longer API 37 navigation suite also passed on the earlier layout after replacing a stale Journal-only assertion. The final layout shows all six filters in two rows at standard font size.
- Both ARM64 packages built and passed manifest, ABI, dependency and alignment checks. Release is unsigned. No owner update, physical performance test or model generation was performed.

### Search measurements

Each row is one run on a synthetic 5,000-entry journal. Times are in milliseconds for the vault work alone. The UI debounce, rendering, touch response and phone thermal behavior are outside the measurement.

| Android API | Cold unique match | All sources, no match | Phrase with digits | First 32 common matches |
| --- | ---: | ---: | ---: | ---: |
| 37 | 48.3 | 41.8 | 34.6 | 3.5 |
| 31 | 101.6 | 83.0 | 77.1 | 16.7 |
