# Android validation · Edge 0.11.0 build 26

29 December 2026 · [Feature guide](../../../edge/NAVIGATION.md) · [Original plan](VALIDATION.md)

## Local results

| Check | Observed result |
| --- | --- |
| JVM | 167 Edge tests, including 12 new navigation and return-policy tests, and 25 Models tests passed. No failures, errors or skips. |
| Additional host checks | Java import and lifecycle checks, plan time and DST checks, planner SQLite checks and 14 JavaScript design tests passed. |
| Upgrade | An API 31 emulator installed the 0.10.1 debug fixture, created a synthetic vault, removed its staged archive and updated to build 26 in place. The UID and device wrapper were identical. Existing schema 16 records opened without restoring an archive. |
| Navigation | API 31 with 145% text and animations off, and API 37 at normal scale, passed the same navigation test. It includes dock roots, both swipe directions, Screens, Journal → Search → plan → original query and match → Journal, system Back, locked Settings, an explicit unlock, manual lock, grace refresh, interruption of an offer, hidden Search and Calendar cover. |
| The Climb | APIs 31 and 37 passed cancellation and retry of setup, overview → interruption → Habits, reflection review, selected and missing excerpt facts, reminder opt-out and manual lock. The two Ask once checks used the local excerpt checker with no model loaded. |
| Continuity | API 31 passed plan lookup, day review, conflict review, one committed move, Universe → entry → milestone and lock redaction. |
| Storage | API 31 passed Climb lifecycle, session corrections, reviewed movement, Universe paging and sources, reviewed planning and vault-wide search. |
| Packages | Gradle assembled ARM64 debug and unsigned release APKs. Both passed the packaged manifest, permission, backup, export, dependency and native ABI checks. No owner key or signing workflow was used. |

All 13 final instrumentation executions across 11 distinct cases passed. The five reports had identical app and test APK hashes and recorded successful cleanup. Separate development attempts are excluded from these totals.

The Android tests used only explicitly targeted, disposable x86_64 emulators. The runner installed a paired debug app and instrumentation package, used a synthetic screen credential and removed both packages after testing. The test APK captured only synthetic views with secure window flags still set.

## Issues caught during verification

- An early API 37 run stalled behind a System UI error dialog. The unobstructed setup and cancellation test passed on rerun.
- An early return from a Calendar link failed to restore Search. The Back handler now receives a fresh callback tied to the visit serial. Separate assertions verify the pane, query and result.
- The first added swipe test began within Journal's 48 dp fast-scroll target. The test now uses the measured list bounds to exercise the pager.

## Boundaries

The tests drove the controller's interruption methods directly and used Android's credential UI. They did not physically power off an S23, perform fingerprint authentication, measure launcher or Recents behavior, invoke a model or certify frame times. The wider accessibility, layout, predictive Back, long-list performance and hardware cases in the acceptance plan remain open. No result of the owner's 0.10.1 field trial is assumed.
