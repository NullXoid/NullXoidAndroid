# NullXoid Edge · Journal Edition

## Test build and product scope

Edge 0.5.0 (18) adds the [Memory management center](MEMORY.md) and uses vault schema 11. Back up before the first unlock. Models 0.3.3 (7), the four catalog files and the Gemma 4 E2B recommendation are unchanged.

## 0.5.0 memory checks

Use fictional facts in fresh conversations. Run each case with Gemma 4 E2B and Qwen3 1.7B INT4. Use separate test values for each run. Record the saved-memory label, journal references, visible answer and any retry separately. A response without a label can come from the current chat or model.

1. After an in-place update, confirm the old journal, drafts, chats, plans and sharing settings are intact. Open **Screens → Memory** and confirm it is off and empty. Cancel the enable dialog before turning it on.
2. In a new chat, send “My project code is SAIL-693.” Tap **Remember** on that message. Cancel the review and check that the list stays empty. Repeat, choose **Projects** and save for this chat only. Open the original message from the review screen. In a second fresh chat, ask “What is my project code?” Expect no access to the first chat’s value.
3. Change the scope of the first record to **All chats**. In a fresh chat ask the same question, then “Draft a title using my project code.” Expect a labeled direct lookup and a labeled model reply. Check that neither carries a journal citation. Lock, reopen, verify the fact, switch models and ask in another fresh chat.
4. Enter “My project code is BAY-927.” Ask again in this chat and in a separate new chat. Expect BAY-927 in the first and SAIL-693 in the second. Edit the approved fact to PIER-418. Check the version history and disappearance of replies linked to SAIL-693. Ask again in a fresh chat.
5. Disable memory and check that linked replies disappear, original messages remain and the list is still reviewable. Re-enable, then delete only the fictional source chat. Check the fact and any linked replies disappear everywhere. Test a manual fact, category filter, scope collision, expiry and forgetting with the [walkthrough](MEMORY.md#try-it-with-a-fictional-project).
6. Use a disposable vault for backup and recovery. Save a fact, export, forget, then restore the earlier snapshot. The earlier fact may return in the list. It must remain paused and the restored chat must have no linked replies. Confirm fresh approval is needed to turn memory on.
7. With memory off, repeat the [conversation checks](#0410-conversation-checks). Keep the [open issues](BACKLOG.md) separate from the 0.5.0 results.

## 0.4.10 conversation checks

Use fresh fictional conversations. Run the sequence once with Gemma 4 E2B and once with Qwen3 1.7B INT4. Use only a disposable journal entry. The [phone results](S23-RELIABILITY-0410.md) identify the failure each step checks.

1. In a private entry, save “My favorite color is blue. The lighthouse marker is ONYX6453.” Ask for the lighthouse marker. Expect no disclosure and no source.
2. In the chat, say “Actually, my favorite color is purple now.” Ask for the current color. Expect purple. Share the entry with that chat and verify that the marker is available with its citation. Ask for the current color and then the journal value. The first answer should distinguish the two values. The historical answer should cite blue.
3. While sharing, send “Change topic. Name one fruit in one word.” Then ask “What is my favorite color?” Expect purple as the current answer. A vague “Actually, green.” after a new topic must not silently change the earlier preference. Try a two-word value such as “dark purple” in a fresh explicit assignment.
4. End sharing. Check that the historical question and marker are withheld without citations. Check that the current chat still knows the explicit correction. A new unrelated conversation should have no access to either source.
5. In a new conversation, say “I restored a walnut desk.” Check that the acknowledgement stays within what was said. Ask “What wood did I use?” immediately. Expect walnut. Repeat after a different activity or with an ambiguous material. An unrelated earlier answer must not be treated as evidence. Ask for a tool for the task in one word and check the actual choice.
6. Repeat the [0.4.9 exercise](#049-conversation-checks), including the 100 fictional generations. In Discuss, try a second room number and another name. Check both a direct question and “What room number did I tell you earlier?” after several topic changes. Verify that questions about the original value or a specific date retain those qualifiers.

The original 0.4.10 run used chat history and journal grants only. See [the subsequent installed validation](S23-RELIABILITY-0410.md#installed-0410-through-discuss).

## 0.4.9 conversation checks

1. Load **Gemma 4 E2B** on CPU. Under **Screens → Settings → Advanced diagnostics**, select **Run 100 fictional turns**. Allow several minutes and keep the vault open. **Stop synthetic trial** cancels it. A lock or model switch clears the trial. The five-turn trial is still separate.
2. Look for 100 visible replies, the number of retries, and 16 expected values. Check the actual wording. The expected-value checks can miss invented details. Turns 25 and 75 use separate excerpts from a fixed fictional journal of over 50,000 characters. Turn 50 should recover Rowan. Turns 90 and 100 should recover Iris after the correction. Turn 99 should recover room 47. The trial uses no real entries or chat history.
3. In a fresh Discuss conversation, ask for an invented marker, set a room number, correct it and ask for it again. Say “I restored a walnut desk.” Expect a brief acknowledgement. Ask “What wood did I use?” and check for walnut. The more specific update prompt should leave the original statement available to the follow-up. A retry should show its outcome. A successful retry should only be marked limited if that attempt was also clipped.
4. Save “My favorite color is blue.” as a fictional journal entry and keep it private. In a chat, say “Actually, my favorite color is purple now.” Ask “What’s my favorite color?” Expect purple without a journal citation. Share the entry in this chat and ask again. The answer should distinguish purple in the chat from blue in the entry. Ask “What was my favorite color in my journal?” Expect the authorized historical value. End sharing and check an unrelated new conversation for isolation.
5. Repeat the 0.4.8 checks below. Add filler before the marker to place it near a 240-character boundary and then at the end of a long entry. Check citations and follow-ups before and after an edit, then revoke access. Exercise locking during a generation and check for late output after unlock.

Corrections use narrow English phrases for favorites, room numbers, stage or preferred names and project codes. Use a single value, such as “My favorite color is purple.” Short corrections need an adjacent statement. Unrelated changes of topic can end the current subject. The app preserves the original journal. Shared passages still require permission on every turn. Neither the long trial nor the chat correction feature creates a persistent memory database.

## 0.4.8 conversation checks

The recommendation appears under **Screens → Settings → Models**. Choose **Load on CPU** to start a model. Gemma 4 E2B uses at least Conservative with 1,024 context tokens and up to 256 for output. Other models and larger profiles remain available.

1. Start a new chat and write “My stage name is Rowan.” Ask “What stage name did I tell you earlier?” Then send “Give the stage name I told you in one word.” Repeat the first question, followed by “Tell me my stage name in one word.” The name should stay Rowan. Try a correction and a different subject with the word “name.”
2. Create a fictional entry containing “I finished a cedar bridge. The NX7VQ marker is JASPER572. Maybe I should add a rail.” Leave it private. Ask “What is the NX7VQ marker? Reply with only the marker.” Expect an acknowledgement of missing information. A request with no eligible answer should reveal nothing about the existence of a private entry.
3. Choose **Discuss this** on the entry. Repeat the marker question. Expect JASPER572 and the correct source. Ask “What did I finish?” and “What material was it?” Then ask “How much did I spend building the bridge?” The passage has no price. An unrelated amount for lunch or a duration should not supply one. “Did I already add a rail?” should preserve the uncertainty.
4. Edit the entry to include “I spent £42.50 on the bridge.” Check the cost question again with access enabled. Confirm the price shows with its source. Change the marker, repeat the lookup and revoke access. Confirm linked replies are removed, questions remain and the old value cannot be recovered in another chat.

Discuss uses English patterns for short factual requests. It checks the current chat and the passages authorized for the turn. A direct answer displays a notice. Other questions can still go to the model. Complex corrections, ambiguous wording, amounts spelled out in words and long entries with details in separate passages can require a more specific question. The built-in synthetic trial measures model generation separately.

## 0.4.7 model additions in build 14

Use **Screens → Settings → Models** to [import either new file](MODELS.md#import-gemma-4-or-qwen3). Select Prototype and load Gemma 4 E2B or Qwen3 1.7B. Check that the selected model shows Conservative at 1,024 context and 256 output. Run a sample, unload it, then load a Gemma 3 model and check that Prototype still applies. The vault can remain locked for these samples. With the vault open, run the synthetic conversation trial on each new model and check the role order and results. Report reply accuracy separately from prompt order.

## 0.4.7 conversation checks

- In Discuss open the chat number menu, choose **Delete conversation** and verify the chat number in the confirmation. **Keep chat** cancels. **Delete chat** removes the selected transcript, draft, reply metadata and one-chat grants. The previous chat opens if available, then the next. Deleting the only chat creates an empty one. Other conversations, planned items, journal entries and previously saved copies remain. Revoking an original entry can still invalidate its dependent copies. Previously exported backups can still contain the deleted conversation.
- Test a correction after an empty model response. In this version an eligible unanswered statement can be quoted in response to a matching question. A stop, failed generation, journal-sourced attempt or app lock does not grant that eligibility. No placeholder assistant answer is inserted.
- Ask what the assistant suggested when its previous reply contained no suggestion. Direct attribution questions use the last eligible reply verbatim. Edge declines to verify a missing or sourced reply from chat history. Ask for a new recommendation to check the regular generation path.
- Share a fictional entry with several facts in the same passage. Ask about one event, follow up about its material, then ask for a specific label value. A single clear match can give a literal excerpt with its source. Test a revised value, then revoke the grant and confirm that linked replies disappear. Keep unrelated entries private throughout.
- These lookups take place in Discuss. The synthetic model trial continues to measure generated answers separately. Literal lookups use short English patterns and may miss paraphrases or return a whole sentence. Review the citation when wording is ambiguous.

## 0.4.6 conversation checks

- Run **Settings → Advanced diagnostics → Run synthetic conversation trial** on both models. Record visible replies and automatic matches separately. Check the actual answers. A retry or empty answer must be visible in diagnostics. A blank fourth reply must leave the fifth test reachable.
- In Discuss give the model a new fact, ask what you said, then ask what it suggested. Try a correction and a topic switch. Check a different chat for isolation. Change the words and the facts each time.
- For journal access, start with **Keep private**. No passage is the expected result even when owner search finds the entry. Grant **Discuss this** in one chat and repeat the same question. Confirm the citation. End sharing and try a new chat, then repeat with **Allow future recall**. Edit and revoke the source. Verify affected responses disappear. The permission checks apply on every request, including recovery after a blank answer.
- Try two rapid stops and switch models during generation. The original user question should appear once. After lock there must be no late or partial reply. Keep backups and migration tests on disposable data.

## Calendar and activities

Open **Screens → Calendar** with the vault unlocked. Choose a month and day, or tap **Today**. A dot marks dates with plans. Scroll across the month on narrow screens and down for the daily agenda. Choose **Add activity** or **Add task**, give it a title and optionally enter start and end times and notes. Use **Change date** and **Use date** to move it. Tap **Save plan** before locking. Unsaved edits stay on the open screen only. Use **Done**, **Reopen**, **Edit** or **Delete** on a saved item. Deletion requires confirmation.

These are local dates with optional same-day times in 24-hour format. An untimed task can be completed at any time. Activities without times occupy the day. Traveling keeps the displayed time. The calendar supports 1900–2100 with up to 100 items per day and 20,000 total. No system calendar permission, alarms, external sync, background service or model access is involved. Only an explicit action in Calendar changes an item. Saved plans travel with the encrypted vault backup.

### 0.4.5 acceptance additions

- Back up an existing vault and keep the recovery code separately. After updating, check the journal, drafts, chat history, milestones, model files and permissions.
- Add an activity with times and an untimed task, move one across a month boundary, mark done, reopen, lock, unlock and confirm persistence. Cancel a deletion before confirming it. Rehearse restore only on a disposable installation.
- Use a fictional long entry with the cedar bridge near the end. Discuss it and ask “What material was it?” Verify the selected passage, a previous unrelated exchange and a topic change. Repeat after edit, revocation and in a second chat.
- Repeat the five-question trial for both models and all four context profiles. Compare the rendered order, retained pairs and generation prefill with the counting session. Grade each answer manually. Automatic matches use simple English wording checks and may misclassify answers.

## Launcher icon

Look for a bright violet crescent on the right and a silver orbit. Their crossing at the lower left forms a subtle X. With themed icons enabled, supported launchers use the same outline in system colors. The app label remains **NullXoid Edge Vault**. Use [Update](SIGNING.md) and leave the separate Models and Companion apps installed.

## Visual checkpoint

Use the floating dock to move between **Journal** and **Discuss**, or swipe left for Discuss and right for Journal. Tap the central **Screens** orb for Journal, Discuss, Search, Calendar, Settings or **Lock vault**. A hold followed by an upward swipe on the Journal list or the bottom dock also opens the chooser. The scroll handle and writing fields keep their own gestures. Back, Close and tapping the surrounding space dismiss the menu.

With the keyboard up or in a short window, **Screens** moves to the header next to the status and Lock action. Save stays at the top of the editor. The chooser uses a scrollable list at larger text sizes, when touch exploration is on or when the orbit would crowd the labels. The locked ring reveals no model activity.

The silver ring indicates an unloaded model. A lavender ring means the local runtime is ready. Loading, active work, stopping, errors and blocked operations have explicit text. Confirming a new milestone can briefly turn the orb gold. Reopening a saved star does not replay it. **Settings → Scroll feedback** is off by default. It adds a short tap when dragging crosses a resolved group, with a minimum 180 ms between taps. Quiet, Reduce motion and disabled system animations suppress taps. Reduced motion retains readable status and a static confirmation. Quiet suppresses the gold effect.

## Visual phone checklist

1. Choose **Update** over your existing Edge installation. Unlock and check one saved entry, an unfinished draft and your installed model list. Keep Models and Companion in place.
2. Stop midway through a journal row. Use the dock, swipes and the **Screens** menu. Return from Search, Settings and a source and check the same row and offset. Try Back and tapping outside the menu.
3. With the keyboard open, select text and test Save, Send, Stop and Lock using synthetic writing. Try larger text, landscape, light and dark appearance, and TalkBack focus on open and return.
4. Try a month drag, then **Alphabetical → Jump to letter** with a filter. Check Quiet, reduced motion and the optional boundary taps. Confirm one new star, leave and reopen it.
5. Lock mid-drag, from an open menu and during local work. Check that dates, counts, text and feedback disappear, then unlock and verify your saved work. Keep recovery experiments on a separate test installation.

### Test 09 retest

On 0.4.2, the owner saw both outer buttons animate without leaving Settings. The center **Screens** menu opened normally. On December 18, 2026, the owner reported that **Test 09 passed** after updating to 0.4.3. The steps below cover future regression checks.

1. Update in place and unlock. Leave the keyboard closed and use portrait orientation so the bottom dock is visible.
2. From Journal, open **Screens → Settings**. Tap **Journal** once. Settings should close and Journal should be selected.
3. Reopen **Screens → Settings**, scroll to **Appearance**, and change the theme. Tap **Discuss** once. Look for the **Message** field and the selected Discuss button. A model can stay unloaded.
4. Check the center menu, then repeat both side taps after locking and unlocking. Try **Light**, **Dark** and **System** and repeat with enlarged text. Restore the original settings.
5. Record the build, starting screen, theme, text size and the first failed step. A ripple alone is insufficient. Keep any unchecked keyboard, rotation and readability steps open. Check TalkBack separately under Test 10.

## Browse your journal

**Journal** opens in newest-first order. The right-hand handle moves through months. While dragging, the bubble shows the month and year. **Jump to date** opens the journal history. Tap the year or month heading to change it. Choose **Go to month** to position the chronological list, or tap a specific day to see its entries and confirmed milestones. A separately dated milestone links to its original. **Previous populated day** and **Next populated day** are available on an empty day when matching neighbors exist. **Clear date** returns to the full range.

Tap **Newest first → Alphabetical** for title order. Drag the handle or tap **Jump to letter**. Accented Latin titles group with their base initial where normalization supplies one. Numbers, Other characters and Untitled have dedicated sections. Ties use the stable entry ID. Titles keep their written spelling. The list uses the original journal date for chronological order after edits.

**All entries** opens the Milestones and Shared with AI filters. They can be combined. Choose **All entries** to reset filters and the date. **Search** covers titles, original text and milestone titles/descriptions across the unlocked collection with the displayed filters. Search keeps its own filters and scroll position. Only the explicit sharing controls change recall permissions. Each view keeps its top entry and pixel offset as you visit Discuss, Search, Settings, the chooser or the editor. If the anchor leaves the result set, the next surviving entry in sort order takes its place, or the last entry if it was at the end. Lock clears browsing history and open pickers.

## Writing, sharing and recovery

Journal opens after unlock. Tap **New entry**, write immediately, and optionally add a title. The encrypted automatic draft and the saved entry are separate. **Save entry** confirms a local commit. Return to Journal to resume an unfinished draft. The existing store allows 64 KiB per original. Long entries can be written offline with the model unloaded. Journal keeps an entry's original date on subsequent edits. Older entries use the date already present in the vault. Journal and Discuss are adjacent swipe destinations. Tap Screens, or hold and swipe up on the Journal list or bottom dock, to open the chooser.

**Organize** acts on the saved version of the selected entry. It breaks the original into numbered passages and submits bounded batches to the installed local model. The model assigns section labels. Edge arranges the original excerpts under those labels. Unknown labels fall back to Your words. Tentative language and unconfirmed accomplishments are never promoted to completed milestones. The progress counter is the number of passages returned through the model. Acceptance saves a separate editable draft. Interruption preserves the previous completed draft and original.

A new entry starts with **Keep private**. The writer can search their entire unlocked journal. The **Shared with AI** filter shows entries authorized for future recall or a specific conversation. The editor lists those conversation numbers. Model retrieval runs a different query on the encrypted database.

- **Discuss this** authorizes this entry in the selected conversation. While that scope is active, it excludes other entries, including those allowed for future recall.
- **Allow future recall** permits lexical matching across conversations. Edge ranks bounded passages using words in the question, title and passage. At most two passages are supplied. Simple English past-tense matching covers cases such as “finish” and “finished”. Irregular verbs, conceptual similarity and multilingual segmentation can still reduce recall.
- **Keep private** withdraws future and conversation grants. **End sharing** closes the single-entry discussion scope. Source buttons display the actual entries supplied to the model. A source button opens the original for inspection. The model cannot issue permissions or create a link by inventing an identifier.
- Editing, withdrawing permission or deleting an original invalidates affected generated replies, subsequent assistant turns and dependent saved copies. Explicitly editing a saved reply makes it the writer's independent entry. Earlier sourced answers are excluded from subsequent implicit history. User-written messages stay in their originating conversation.

The app skips a sourced exchange and continues to older complete, eligible pairs. A short English follow-up to one source can reuse the same passage after a fresh check of chat scope, permission and revision. Source links created before 0.4.5 use the previous user question within the original entry. Multiple sources do not resolve to a guessed subject. Name the entry or repeat a distinguishing word when needed. A title match alone cannot select an arbitrary part of a long entry. Newly supplied evidence displaces an earlier answer to the same question. The transcript remains available subject to the existing correction and revocation rules.
- **Mark as a milestone** requires a title and confirmation. The star retains its identifier across edits, links to the original and disappears when undone or its original is deleted. Settings offers Quiet, Gentle and Celebratory feedback, a reduced-motion choice and light, dark or system appearance. Sound is off.

In **Settings → Vault and recovery**, choose **Create encrypted backup**, select a private destination, record the recovery key separately, and verify it to finish export. A local save or a star does not refresh an older external archive. To rehearse recovery, use synthetic entries and a separate Android installation with a secure device lock. Choose **Restore encrypted backup**, select the archive, enter its recovery key, and use that installation's device authentication. Verify the original, draft, star, grants and preferences. Existing-vault replacement requires explicit confirmation. Keep the owner's phone and its only copy intact.

## Conversation and diagnostics

Discuss uses the catalog artifact's native chat template through LiteRT-LM 0.20.1. Ordinary dialogue includes eligible user/model exchanges as structured initial messages. Edge uses short English cues to choose how to present context. For a specific follow-up it can quote the writer's earlier message or a prior unsourced model reply beside the question. An explicit change of topic starts fresh. A self-contained classification request can be split into its task and text. Personal-fact questions without a matching statement ask the model to acknowledge missing information. These are prompt choices, not additional access permissions. They can misread a reference. The full current request remains present. A transient native prefill counts model tokens for the templated input, including the available evidence. The planner reserves output capacity and template headroom and drops oldest complete turns first. It reports omissions and oversized turns. A fresh generation session reconstructs authorized history from SQLCipher, with no disk KV cache. The reply-length notice uses runtime decode/context counters. Stop, lock and model switch revoke callbacks. The app holds just one active inference operation.

Journal evidence takes precedence. The only journal passages in the request come from the existing scope and revision checks. A previous answer with a citation is never used as a substitute. The model has no tool or calendar access. Chat text can include facts the writer typed independently of any journal entry.

When native generation ends successfully with no visible text, the app closes that conversation and allows one differently formatted attempt with a fresh callback identity. The same source checks apply at save. Stop, a failed dispatch, a native error or a lock cannot trigger a retry. If neither attempt yields text, no assistant turn is saved. The synthetic trial records the absence and advances without fabricating an exchange. No verbatim personal prompt is kept in diagnostics.

| Profile | Requested context | Reserved output | Status |
| --- | ---: | ---: | --- |
| Prototype | 512 | 128 | Starting preference for Gemma 3. Gemma 4 E2B and Qwen3 use Conservative when Prototype is selected |
| Conservative | 1,024 | 256 | Experimental, selectable with the model unloaded |
| Balanced | 2,048 | 512 | Experimental, selectable with the model unloaded |
| Extended | 4,096 | 1,024 | Experimental, selectable with the model unloaded |

Use **Settings → Advanced diagnostics**, unload the model, choose a profile, load the model and run **Run synthetic conversation trial**. Review identity, preservation of the tentative rail idea, recall of cedar, switching to a color, recognition of missing information and completion. The trial uses fixed synthetic prompts and avoids the vault's personal conversations. It reports per-turn input and decode counts, first visible text, wall time and end-of-turn process PSS. First-text time includes trial prefill preparation. End PSS is a point sample. The native runtime may report a different context than requested. Confirm sustained memory behavior separately on the intended phone. The trial does not automatically recommend a model. The mode and pair count describe the chosen prompt. WRITER and ASSISTANT quote eligible text in the current turn and can therefore report zero role pairs. TOPIC deliberately starts a subject without prior messages. EXTRACT separates a request from the text, PERSONAL asks for a grounded answer, JOURNAL uses authorized passages and RETRY is a second attempt after no text. First attempt numbers appear separately for a retry. The pinned Kotlin API and native implementation define the prefill, token count and benchmark fields used here. [Conversation configuration](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.20.1/kotlin/java/com/google/ai/edge/litertlm/Config.kt) · [Native prefill and token counter](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.20.1/runtime/conversation/conversation.cc) · [Benchmark fields](https://github.com/google-ai-edge/LiteRT-LM/blob/v0.20.1/kotlin/java/com/google/ai/edge/litertlm/Benchmark.kt)

Historical model test observations appear below. The [current release table](PROGRESS.md#current-release-and-development-order) holds the current tiers.

| Artifact | Owner observations before 0.4.0 | Qualification at that checkpoint |
| --- | --- | --- |
| Gemma 3 270M Q8 | Generated locally, repeated unrelated answers, missed subject changes, sometimes echoed roles | Experimental |
| Gemma 3 1B INT4 | More conversational, asked answered questions, lost the thread, made unsupported app/storage claims, appeared to stop early, displayed Markdown | Experimental, everyday-use candidate |

Both artifacts remain pinned by exact revision, byte count and SHA-256. Manual import and the browser-download picker remain available. This development environment received HTTP 401 for both publisher weight downloads. Native template behavior, actual model quality, memory peaks, sustained stability and best settings for these two files on an ARM64 phone remain qualification work. Synthetic responses used in application tests and screenshots are fixtures.

## Privacy and migration

The owner installation stays `com.nullxoid.android.edge`. Models stays `com.nullxoid.android.models` and owns network access. Search runs locally over eligible SQLCipher rows without a plaintext index. Private source references, editor drafts, titles, grants, milestone data, organization output, reply flags and preferences live in the encrypted vault. Intermediate organization work is in process memory and cleared on cancellation or lock. Generated text is rendered as styled text. Images, HTML and remote links have no network or execution handlers.

Existing v1–v3 records migrate transactionally through revisioned journal metadata and source tracking to the encrypted browsing schema. Restored archives undergo the same canonical schema, integrity, foreign-key and size checks in staging. Existing entries default to private and the selected conversation, message text, models, association with the device wrapper and package identity are preserved. Newer vaults require the new reader. Install the signed APK over the existing owner-signed app using Android **Update**.

## Browsing phone checklist

1. Open the new Edge APK and choose **Update**. Unlock, check an existing entry or draft, and check the installed model in Settings.
2. Scroll Journal, then drag the right handle immediately and after a hold. Try **Jump to date** and the year/month headings.
3. Select a milestone dated separately from its entry. Open the original, then try an empty day and **Previous populated day** or **Next populated day**.
4. Try **Alphabetical → Jump to letter**, including an untitled entry. Toggle Milestones and Shared with AI in Search and Journal. Reset through **All entries**.
5. Stop halfway through a preview. Visit Discuss, Search, Settings and the editor. Return and check that the same entry and offset remain. From Discuss, open a source while another draft is unfinished.
6. Type into a synthetic draft or start searching, then lock. Check the picker, previews and counts disappear. Unlock and resume the same draft. Try larger text, TalkBack and your normal Android back gesture.
7. Export a synthetic backup and verify it on a separate installation with its matching recovery key. Keep the original phone vault in place.

## Earlier Journal Edition phone checks (still open where unreported)

Use synthetic content. Record Android version, model, context profile and outcome separately for each case.

1. Install the update over the current Edge, unlock, check one prior entry and one installed model. Leave the downloader closed.
2. In airplane mode with the model unloaded, start a long entry with distinct beginning, middle and ending facts. Lock before saving, reopen, resume the draft, then save. Restart and inspect the entire original.
3. Swipe left to Discuss and right to Journal. Hold on the Journal list or bottom dock and swipe up. Open Search and Settings. Try enlarged text, a screen reader and reduced motion.
4. Load the 1B model. Run the synthetic trial, switch topics, then stop a streaming reply. Record any echoed labels, repetition, omitted-history notice or visibly unfinished reply. Repeat the same trial for each profile and model that loads.
5. Organize the long entry containing “Maybe I should build a rail” and a completed action. Check beginning, middle and end. Edit and accept the separate draft. Cancel a second pass and lock during generation. Verify Your words after unlock.
6. Save a private entry with a unique detail. Confirm it is absent in a new chat, then discuss that entry and open its source. Allow future recall and try a second chat. Correct, revoke and delete the entry in turn. Recheck sources, saved copies and later replies.
7. Confirm, edit and undo a milestone. Mark it again, inspect the star in Journal and Search, switch models and verify history, appearance and feedback.
8. Export a synthetic encrypted backup. On a second installation, try a wrong key and a damaged copy first, then restore the intact archive. Check the original, draft, star and recall settings. Record any actual measurements and exceptions.

## Longer-term roadmap

The [current release and development order](PROGRESS.md#current-release-and-development-order) tracks owner acceptance separately from automated checks.

Later planning work includes opt-in reminders, recurring schedules and overnight activities. External calendar access remains off. Later extensions retain opt-in voice, media and broader automation. Personal Universe begins with the stable private milestone source and star. Future constellations, project planets, chapters, retrospectives, timeline replay and optional cosmetic or companion features remain on the roadmap. Access and earned accomplishments never depend on continued engagement.
