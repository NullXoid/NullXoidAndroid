# Edge 0.10.1 · The Climb refinements

Build 25 follows 0.10.0 build 24. It keeps the Android application ID, vault schema 16, encrypted backup format and model catalog. See the [user guide](../../../edge/THE-CLIMB.md).

## Ask once

A reflection can contain both “The tram marker is MARBLE672” and “The museum marker is RIVER981”. If the selection contains only the tram sentence, a question about the museum must yield no value. A plausible answer copied from the wrong subject still fails this test.

1. Validate the exact substring and both 1,024-byte limits. Inspect only the selection and question for evidence. Review shows the text and the route before confirmation.
2. For recognized English lookups, match the requested field and subject in a single positive statement. The narrow grammar supports a single value after “is”, “was”, a colon or an equals sign. Repeated identical facts agree. Multiple subjects, conflicting values, uncertain wording or an unsupported lookup can lead to abstention. A requested UNKNOWN is shown verbatim. This path makes zero model calls and needs no loaded model.
3. For open reflection, use one fresh private local model request. The result is labeled separately. The model can still make mistakes, and the English matcher does not recognize every factual phrasing.
4. Both paths retain the before and after checks for vault access, source revision, selected model, date, time zone, display preference and five-minute lifetime. Closing the sheet discards the answer. No transcript or memory is created.

## Incremental progress

The existing history index bounds the SQL query by habit, goal and date. SQL returns the classified event count, first binary-ordered success ID, reset flag and explicit choice per date. The existing reducer still controls scoring, milestones and pausing on unresolved days.

- Each open vault keeps at most eight recent series and 1,024 checkpoints per series. It stores a checkpoint every 16 classified dates and at the requested end date. Checkpoints contain counters, milestone IDs, outcomes and dates. They contain no note text or habit labels.
- An unchanged date can reuse the complete result. Later dates resume from the latest earlier checkpoint. Earlier requests never borrow progress from the future.
- Recording, removing, reclassifying and resolving a check-in invalidate the affected suffix. Session edits invalidate both dates. Link validation stops at the latest linked milestone and skips later changes.
- A write can discard cached work even if rolled back. A write transaction cannot publish provisional progress. Closing a vault or replacing its generation discards the cache. The first read after reopening groups the history again.

## Android confirmation

Setup, unlock and recovery have distinct titles and subtitles. A pending request shows a live status and cancel control while the app is visible. The control waits one second to avoid accidental double taps during Android’s launch animation. Canceling clears the request and stale callbacks are ignored. Android still accepts a strong biometric or the device credential. Edge never records the method.

## Regression coverage

- `ReflectionGroundingTest` covers the three missing museum phrasings, a real selection boundary, unsupported values, instructions, conflicting and duplicate statements, and isolation from native inference.
- `LongConversationTest` and `DiscussRecallTest` cover competing journal facts in both orders, an unrelated recent reply and a current correction across 100 exchanges.
- `ClimbTest` compares checkpoints with the event reducer for every goal. `JournalBrowsingChecks` covers moves, rollback, reclassification, duplicate taps, conflict resolution, archive restore, reopen and a ledger at the 100,000-event limit.
- `VaultDeviceChecks.upgradeExistingV16WithoutRestore` checks an in-place update from a disposable build 24 fixture. `climbScreens` checks the named system prompt, cancellation, retry, selected facts, missing facts, lock redaction and return.

## Local validation

December 28, 2026 · 180 JVM tests passed across Edge and its downloader. The 14 checks passed on each x86-64 emulator across the original run and the focused UI rerun, including creating the build 24 fixture and upgrading it to build 25 without restoring a backup. The app UID and device key wrapper were unchanged. The runner removed both test packages and its temporary credential on each emulator.

| 100,000 check-ins | First read | Median of 15 repeat reads | Read after editing today |
| --- | ---: | ---: | ---: |
| API 31 | 262.67 ms | 4.58 ms | 12.07 ms |
| API 37 | 266.81 ms | 3.45 ms | 8.78 ms |

One fictional series spans 500 days with 200 taps per day. Each timing covers one Climb data read after vault open, including history and daily projections. The edited sample follows a reclassification that creates a mixed day. It excludes the write itself. The test verifies resolution and identical progress after a fresh open.

The API 31 walkthrough used standard text. API 37 used 145% text and disabled Android animator duration. The automation canceled a visible setup prompt, retried, authenticated with an emulator credential, verified both excerpt answers, locked the vault and authenticated again. An early test canceled in the same frame as launch and left a stale Android prompt. The first API 37 run also timed out while searching for the setup title. The test now checks the current accessibility tree of a focused Android window and verifies both titles. The walkthrough was rerun on each emulator with a new test APK and the identical app APK.

The host checks also passed SQL migration and rollback, offline model catalog consistency, model lifecycle, time ranges and ARM64 package inspection. The local release build is unsigned. Physical Samsung fingerprint behavior, S23 timings and live Gemma output still require a separate hardware run.
