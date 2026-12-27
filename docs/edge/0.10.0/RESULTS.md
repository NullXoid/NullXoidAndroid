# Local design checks · 27 December 2026

Baseline `de17c3e` on `codex/edge-0100-the-climb`. Synthetic input only. The [validation plan](VALIDATION.md) covers later Android work.

| Check | Observed result |
| --- | --- |
| Schema 15 baseline | All 64 CREATE statements matched the 0.9.0 checkout. Empty host database opened with foreign keys enabled. |
| [Reference progression](check_progress.cjs) | 15 passed. Includes 100,000 taps on 500 dates, 3,000 generated daily prefixes, order independence, conflicting answers, mistaken records, missing days and prior-note eligibility. |
| [Proposed storage](check_schema.py) | 12 passed using disposable in-memory SQLite. Six extra objects brought the proposed schema to 70. Includes cancellation rollback, unchanged v15 history and grants, stale revisions, deletes, link removal, invalid rows and a host database copy. |
| [Offline interaction](check_review.cjs) | Four configurations passed. Includes the recovery sequence, turning off a note, the marker and Ask once preview, linking and unlinking, an opt-in sample note, mixed-day review, Undo, Monitor, reduced motion and reset. No external page requests or browser storage entries were observed. |

| Viewport | Root text size | Motion |
| --- | ---: | --- |
| 1280 × 960 | 100% | Enabled |
| 390 × 844 | 100% | Enabled |
| 360 × 800 | 145% | Reduced |
| 320 × 760 | 200% | Reduced |

An early browser test targeted the Day 7 control behind a dialog. The harness now scopes actions to the open dialog first. Manual inspection also found a truncated habit chooser and crowding above the runner at large text sizes. The narrow layout separates text and illustration. Both enlarged-text runs check that the drawing begins below the description.

## Reproduce from this directory

Run with Node, Python 3, Playwright available to Node, and an installed Chrome. The browser checks open only a local preview in an isolated offline context. The optional final argument to `check_review.cjs` is a screenshot output directory.

```text
node --test check_progress.cjs
python -B check_schema.py
node check_review.cjs
```

Inside the repository, `python -B ../0.9.0/check_baseline.py` also compares the previous empty fixture to the Kotlin schema. The standalone design bundle includes that fixture beside the host tests for offline use.

The browser represents interaction design. The JavaScript reducer runs on arrays. The SQL tests exercise ordinary SQLite with fictional rows. No Android code was built or deployed for this proposal. SQLCipher migration, real archive compatibility, Keystore, input methods, TalkBack, native motion, performance and model isolation remain unverified. No S23 data or vault was read.
