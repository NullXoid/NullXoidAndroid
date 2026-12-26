# NullXoid Edge 0.7.1 · Field register

26 December 2026 · Build 21 · Local candidate on `codex/edge-071-field-refinements`

Baseline 0.7.0 build 20 at `c26a568d659512343addb3b2a0e7e34854afbd92`. Add dated observations against the IDs below. Tests cover the named cases only. The Android 17 upgrade, restore and extended screen suites used synthetic data. Android 12 also exercised a 200-message transcript, long Journal recall, recovery of memory and thought organization, and a 5,000-entry journal. Physical owner acceptance remains open.

## Phase 1 · Launch, navigation and timing

| ID | Status | Behavior and evidence |
| --- | --- | --- |
| UI-01 | Implemented and tested | Calendar opens first. The Android 17 test verified a secure window, hidden draft across lock and explicit Resume draft. An optional Calendar cover starts off. |
| UI-02 | Implemented | Tap the top date for today or a Journal writer or group date for that day. |
| UI-03 | Implemented | Swipe left on the app header for Calendar. Android 17 verified horizontal Journal and Discuss paging, 13 dock routes, back dismissal and the chooser. Check edge gestures on One UI. |
| UI-04 | Implemented | Holding the dock or Journal list arms an outline and glow. Swipe up 48 dp. A short drag stayed in Journal and a held upward drag opened the chooser on Android 17. Release, early motion, another finger or cancellation clears the feedback. |
| UI-05 | Implemented | A short destination transition respects reduced motion. Selected state remains visible and exposed to accessibility. |
| UI-06 | Partial | Larger tab and weekday targets. Tested draft, lock, recording entry point and timer at 145% text with animations off. Keyboard placement, fast scroll and light and dark theme selection also passed at normal scale. Full action inventory, gesture conflicts and TalkBack traversal remain open. |
| CT-01 | Implemented and unit tested | Automatic, 12-hour and 24-hour display across schedule, task, habit and Journal times. Choice stored locally. Elapsed counters stay elapsed. |
| CT-02 | Implemented and partially tested | Tap the time picker or Clear a boundary. Android 17 exercised the picker for an optional deadline and end-only scheduling, cleared a start time and checked that Plan again kept the end. Keyboard options depend on Android. Host checks cover all minutes, partial times, noon, midnight, overnight, invalid ranges and DST. |
| ST-01 | Implemented and tested | Pause stops accumulation. Finish stops the segment before review. |
| ST-02 | Implemented and tested | Finish works from running and paused. Resume appears when paused. Interrupted timers require review. |
| ST-03 | Implemented and tested | Review includes available start and stop, duration, links, editable minutes and Save session. Cancel leaves the timer paused. Discard requires confirmation. Notes support a reflection. No mood field. |
| ST-04 | Implemented and tested | Correct whole minutes before or after saving. Under a minute, choose a correction or untimed log. Tracking caps at 24 hours. Invalid logged intervals require correction or clearing. |
| ST-05 | Implemented | A title-free shortcut outside Calendar shows elapsed time when unlocked, with room above the content. Hidden in compact layout and with the keyboard up. |
| ST-06 | Partial verification | SQLCipher retains the time anchor, boot number and start. Unverified intervals require review. Tested simulated boot changes and reopening. Physical reboot, clock changes and endurance pending. |
| ST-07 | Implemented and tested | A single transaction links a log and removes the timer. Tested repeat-save rejection, logged minutes, reuse, overnight edits and deletion. |
| ST-08 | Implemented and tested | Android 12 and 17 verified one two-minute session and an open task. Android 12 also confirmed the persisted running and stopped states and closed the two-minute detail sheet before moving to Journal. |

## Phase 2 · Planning and natural time

| ID | Status | Behavior and evidence |
| --- | --- | --- |
| RT-01 | Partial | Optional relationships retained. Routine now opens its linked task directly. Revisit assignment placement during the trial. |
| RT-02 | Implemented and tested | Up next sorts this day's open plans by user priority, overdue tasks and deadline or start, with untimed work last. Mark priorities to override. No inferred dependencies, AI ordering or cross-date backlog. |
| RT-03 | Implemented and tested | Preserve independent creation, routine and activity links, habit reuse, Plan again and corrections. Link and accounting checks passed, including a visible 25-minute routine log reusing one habit tap. |
| RT-04 | Tested | Journal remains available without planner setup or a model. Private reflections and separate voice entries preserve drafts. |
| CT-03 | Implemented and tested | Daylight accepts manual coordinates and an IANA zone. Dawn and sunrise are distinct. No location access. |
| CT-04 | Implemented and tested | Sunset and dusk are separate. Civil twilight at −6° is the initial choice. Nautical and astronomical alternatives are available. Absent events show a dash. |
| CT-05 | Implemented and unit tested | A routine can use one solar event with an offset up to 12 hours either way in five-minute steps. New sessions resolve on demand. Saved times remain fixed. Missing events leave time unset. No alarms. |

Daylight uses [NOAA solar calculations](https://gml.noaa.gov/grad/solcalc/calcdetails.html) and [USNO definitions](https://aa.usno.navy.mil/faq/RST_defs). The sunrise and sunset threshold is −0.833°. Tests compare 20 slots with the [USNO one-day service](https://aa.usno.navy.mil/data/api), allowing three minutes on reported times. The locations include New York across seasons and DST, Sydney and Tromsø. Midnight offsets and polar daylight are also covered. Results assume a level horizon. Weather, terrain and very brief events near a polar boundary can affect accuracy. Plans keep the reviewed local clock time even if the device zone changes.

## Phase 3 · Voice quick entry

| ID | Status | Behavior and evidence |
| --- | --- | --- |
| VJ-01 | Partial verification | Secure editor recorder with explicit permission, pause, resume, stop and cancel. Opening the sheet did not grant permission. Live capture, interruption, denial and long dictation need hardware checks. |
| VJ-02 | Probe implemented, recognition blocked | On-device service check and test-only creation and language probe. Android 12 and Android 17 test images returned no provider. No fallback to general speech recognition. |
| VJ-03 | Blocked for private speech | Two Google services appeared on the S23. No Samsung recognition service appeared in the query. No S23 recognizer was invoked. Provider privacy, offline language availability and delayed transmission remain unverified. |
| VJ-04 | Partial | Save audio, manually entered text or both. No automatic transcript. Verified encrypted write, exact readback after reopening, deletion, rollback and invalid length rejection. Real mic and speaker tests remain. |
| VJ-05 | Implemented | Optional Journal home shortcut in Settings. All three per-habit action slots are preserved. |
| VJ-06 | Host experiment only | `experiment/edge-whisper` has a reproducible synthetic benchmark. No merge or bundled weights. Hardware comparison, power, heat and vocabulary tests remain. |
| VJ-07 | Partial | Display elapsed time and bytes. Bound capture memory, check free space and preserve data on failure. Real low-disk and sustained-load testing remain. |

## Future media

| ID | Status | Scope |
| --- | --- | --- |
| MM-01 | Design only | PDF import and later reading or analysis |
| MM-02 | Design only | MP4 import and later playback or transcription |
| MM-03 | Design only | More audio, image and text types, OCR and annotation |
| MM-04 | Design only for imports | Lifecycle, picker boundary and attachment-specific consent. The recorder uses existing encrypted attachments now. |

See [voice and future attachment design](ATTACHMENTS.md).

## Compatibility

Schema 14 adds four tables for timer context, location, routine offsets and priorities after the existing 11 → 12 → 13 migrations. The earlier 0.8.0 source-link proposal needs the next available version, currently 15, and a fresh baseline. Never run the earlier experimental SQL against a vault. Preserve a verified pre-upgrade encrypted backup before a future installation.
