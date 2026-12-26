# Edge 0.8.0 · Connected planning and vault search

This development branch starts at 0.7.1 commit `7ccf398`. Edge build 22 retains SQLCipher schema 14. The debug app is called **Edge Connected Preview**. Its package is still `com.nullxoid.android.edge.testbuild`, so installing it over Field Preview would replace the trial build. Use a disposable emulator for now.

## From words to a plan

1. In Discuss, choose **Plan this** under one of your sent messages. Alternatively, open Organize, keep a passage and save the view. Open that view and choose **Plan this**. You can do this with a private journal passage.
2. Choose the original quote, choose the saved wording or write a new title. Pick Activity or Task, select a day and optionally enter times and notes. A task has an optional due time. An end earlier than the start belongs to the next day.
3. For a chat source, turn on Memory and save a Preferences fact with topic **Work block** and value **45 minutes** to try the shortcut. Use **Check my work block preference**, inspect the scope and tap **Apply**. An explicit assignment in this conversation takes precedence. Entering times manually removes this dependency.
4. Select **Review private plan**. Edge checks unfinished, fully timed activities across the day boundaries. If times overlap, try the offered slot, edit the plan or explicitly accept that overlap. Only the final save adds a calendar item.
5. Open the day in Calendar. Choose **Ask once in Discuss**, check the selected fields and choose a question. Review the exact disclosure before **Use once**. Title starts off. Duration requires date and a complete activity interval.

The approved plan is an independent private copy. Deleting the source or forgetting a preference leaves it intact. No task is completed, timer started, habit credited or sharing permission changed. **Remember original message** on a saved chat passage opens the existing Memory review for the original writer message. Journal passages have no Memory shortcut.

### Review lifetime

The vault controller owns one temporary planning or question session per visible epoch. Edits retire approval. A session closes after five minutes, a day or time-zone change, loss of foreground or lock. The write path validates live source text, saved view version, memory evidence and the actual overlapping intervals inside the fenced calendar transaction. Never replay an uncertain save. Inspect Calendar first. Questions use local field calculations with no model, saved turn or context change.

## Search

Search accepts a literal phrase, including punctuation and non-Latin text. Select **All** for previews grouped by section or choose a section for pages of up to 32 matches. Exact and prefix titles rank ahead of body matches within each page. **Journal filters** keeps the familiar date jumping, sort, sharing and milestone controls. A covered Calendar is omitted until **Reveal Calendar results**.

| Section | Searchable fields |
| --- | --- |
| Journal | Titles, bodies, saved drafts, dates, milestones, outlines, attachment names and saved voice-note text |
| Discuss | Your messages, assistant replies and saved drafts across chats |
| Calendar | Tasks, activities, notes, dates, times, checklist text, cues, routines, habits, actions, check-ins and timer titles |
| Thoughts | Draft and saved review cards, original passages, wording, labels and decisions |
| Memory | Topics, facts, categories, scope and unexpired versions, with older versions labelled |

Opening a result checks the vault revision again. Chat navigation resolves the original conversation and message page. Search does not grant model access. Attachment bytes, audio, secrets, deleted records and transient model output are excluded. No external search provider or second persistent index is used.

The UI waits 210 ms after typing. Superseded queries cancel their SQLCipher reads. The store uses encrypted journal folds and bounded rowid scans, then returns short snippets. The visible query belongs to the current unlocked epoch. Filters, selected results and private fields stay out of Android saved state.

## Further work

Durable source links remain a separate schema decision. The old design sketch allocated schema 14 before the field release used it. Do not apply that sketch to this vault. A dedicated move workflow and optional model-assisted suggestions are outside this first implementation. Existing Calendar editing remains available.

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
