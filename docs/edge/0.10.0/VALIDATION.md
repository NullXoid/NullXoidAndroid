# Delivery plan and acceptance criteria

Start from 0.9.0 build 23, commit `de17c3e`. All Android checks below are future work. [Executed checks](RESULTS.md) exercise only the design fixtures and browser. Each phase should be independently reviewable. Keep the baseline app ID, model catalog, existing grants and prior migration definitions under change detection.

## 1 · Progress engine

- Port [the reducer](progress.js) to pure Kotlin. Compare the same records in different insertion orders. Verify the 30 → 0 → 1 run with 47 → 47 → 48 total, blank weeks, HOLD then WIN, repeat taps, opposing outcomes, deferred reviews, repeated thresholds, zero-stamp records and clocks moving across local midnight.
- Add an independent check with generated sequences. Verify total counts distinct credited dates, best never falls on append-only later dates, a RESET cannot decrease lifetime total, and Monitor has no positive or negative streak. Distinguish changing an existing day from appending a new one.
- Use the same ID under new wording and a new ID with old wording. Test hidden buttons, routine suggestions, all four goals, an explicit goal switch and a return to an earlier series. Never reinterpret an old tap. Freeze a consent prompt if a mapping changed.

## 2 · Encrypted history, outcomes and reflections

- Bring up empty v16 on disposable Android 12 and 17 emulators. Prepare a populated v15 vault with a build 23 test APK, including retired actions, manual and session taps, overnight activities, known Journal grants, Memory, a draft, two stars and a running timer. Keep one separately verified v15 archive. Upgrade with the same isolated package and signer. Compare UID, key wrapper and logical rows, with zero new classifications.
- Exercise safe staged v15 restore and a v16 round-trip with private notes, flags, unresolved dates, picks and links. Check record bounds and exact schema validation. Try interrupted DDL, unexpected index, bad reference, overlong note, unsupported version, full disk and an archive with an incorrect secret. Preserve existing live data on every failed restore. A v15 reader must refuse v16.
- Race two writes, edit an action while its sheet is open, reject stale previews, double-tap Save, cancel under the commit gate and simulate a lost success acknowledgement. No duplicate scores. Move a session-created tap across days, recheck both resolutions, detach a manual overnight tap and exercise existing Day Review and Move restrictions.
- Test note create, edit, delete and explicit reuse. A new note, a replacement under the same ID or a changed revision cannot inherit old disclosure consent. Verify limiting cases at 2,048 bytes with supplementary characters and at the final free note slot.

## 3 · Native environments and motion

Build the four original Compose landscapes with deterministic geometry. Compare small and large widths, portrait and landscape, dark, light and AMOLED, 100%, 145% and 200% fonts, RTL, TalkBack and Switch Access. Each visible marker is reachable by a 48 dp control or equivalent list entry. Check selection when several labels would collide. No clipping, flashing, color-only signals or forced motion. Confirm one entrance per navigation, one earned step per committed day, no motion on reopen, and no animation when system or Edge motion is off. Keep the daily check-in available without opening the illustration.

## 4 · Recovery and check-in editing

Exercise Day 7 preference, another eligible marker as fallback, no permission, permission withdrawn, deleted source and multiple conflicting events. An eligible note must belong to the current series, be older than the setback and match the revalidated revision. Revoke while the card opens. Check a correction that changes an earlier point, Undo after confirmation, cancelling a deletion preview and correcting a log while reading a different series. Confirm no pressure message for Monitor, open days or missed intervals. Screen lock and background must clear temporary text, content descriptions, pending approvals and return anchors immediately.

## 5 · Calendar, Journal, Search and Universe

- Review a new personal milestone, cancel the link, link an existing star, rename it, move it between months, remove the link in both directions, delete each source independently and recreate the same title. Verify an unrelated Journal draft survives. A different title match never substitutes for the selected source. Validate dates around daylight-saving transitions.
- A covered Calendar offers no climb counts, link controls or snippets. Test literal Search with duplicate labels, emoji, hidden Calendar, a stale note revision and Back to the same result. Enable Calendar → Habits → Climb → Journal → Back and Universe → star → Climb → Back. Handle a missing caller gracefully.
- A recovery plan starts blank. Test cancel, overlap, correction and save with an existing timer. No hidden title copy, implicit check-in, automatic reschedule, generated Journal entry, model access or durable Memory. Re-run build 23 navigation, planner, conversation, search and migration suites.

## 6 · Optional inference and S23 measurements

1. Prove isolation with a fake backend first. Fill unrelated notes, Journal, Memory, chat, activity titles and metadata with distinct synthetic canaries. Inspect the captured in-memory request in tests. Only the selected excerpt and question may appear as user content. Snapshot message, grant, link, memory and draft tables before and after. Check no model loaded, token limits, blank output, timeout, cancellation, day change and a late callback after locking. Never put prompts in logs.
2. With a future user-authorized disposable hardware package, run the same checks with Gemma 4 and Qwen3 separately. Load an unrelated conversation before and after. A new turn must not recall the excerpt. Keep the existing Qwen3 E-07 quality issue separate. If isolation fails, leave Ask once disabled and retain the offline experience.
3. On API 31, API 37 and then the S23, measure 30 paired warm journeys and 5 cold opens against 0.9.0. Use 0, 1,000 and 100,000 mixed taps with a worst case concentrated in one series. Record actual display rate, p50/p95 latency, frame deadline misses, peak memory, native model residency and idle frames separately. Proposed targets are feedback within 100 ms, no continuous rendering after the scene settles, less than 5% missed frames during motion, and no new main-thread database work. Treat these as targets until measured.
4. Verify secure screen lock, fingerprint return, background, process termination and no visible private frame or stale accessibility node. Use only synthetic data in a separate package. Remove the trial data when finished. This plan schedules no phone activity.

**Release evidence.** Keep test counts, ABI and artifact hashes, upgrade and restore outcomes, sanitized frame summaries and synthetic screenshots. Any unexpected disclosure, destructive migration, unconfirmed write, duplicated lifetime credit or lost unrelated draft blocks that feature. Revisit the plan after field feedback. No owner signing, installation or version bump belongs to this design commit.
