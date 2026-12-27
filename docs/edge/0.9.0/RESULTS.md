# Local design checks · 27 December 2026

Baseline `codex/edge-080-connected-planning` at `a48008a687e9af9bf9c690e4a641450489253aae`. Its only change since the signed 0.8.0 build at `6f7563b` is in Android instrumentation. The design worktree is `codex/edge-090-architecture`.

| Check | Observed result |
| --- | --- |
| Synthetic model evidence | Four archived 100-turn trials checked against their hashes and eight quoted records. Qwen3 missed turn 62 on both versions. Gemma 4 preserved both words on both. This verifies the reproduction and leaves E-07 open. |
| Baseline | All 64 CREATE statements matched the empty host fixture extracted from the checkout. Schema 15 loaded with foreign keys enabled. The existing `edge/checks/planner-sql.py` suite also passed, including rollback and reopen through schema 15. |
| Reference model | **21/21** Python tests passed with Python 3.10.15 and SQLite 3.45.3. The tests exercised the proposed narrow write and milestone reads against synthetic data. |
| Interactive walkthrough | All four profiles passed offline in headless Chrome 159.0.8154.113 with Playwright 1.62.1. The page loaded only the local HTML file and left browser local and session storage empty. |

| Browser viewport | Root text | System motion | Result |
| --- | --- | --- | --- |
| 1250 × 935 | 100% | On | Pass |
| 390 × 844 | 100% | On | Pass |
| 360 × 780 | 145% | Reduced | Pass |
| 320 × 690 | 100% | Reduced | Pass |

The browser checks covered incoming animation direction and requested durations, Back and focus, a list scroll return, overlapping and clear moves, acceptance reset, cancel, a deadline, rapid taps, the lock simulation, a refreshed search result and Universe → Journal → Back. They also toggled reduced motion inside the demo. During development the lock simulation attempted to read a cleared list. The final version passed both single and rapid-action lock cases.

The SQLite checks include adjacent-day intersections, a fully occupied target day, 20,000 total plans, unchanged priority and source rows, unlink and deletion, a timer starting during review, duplicate submissions, changed blockers, rollback after the SQL statement, daylight saving transitions, multi-page milestone selection and exclusive month bounds.

## Reproduce locally

Open a terminal in this directory. The Python checks require Python 3.10+ with IANA time zone data for America/New_York. If the system lacks that database, Python can use the `tzdata` package. The browser test requires Node, Playwright and Chrome. Opening the walkthrough requires only a browser.

```text
python -B check_baseline.py
python -B check_design.py
node check_review.cjs
```

The first command compares the fixture with Kotlin if run from the design checkout. The portable copy checks the fixture and excerpts alone. Supply `--archive` and a local output directory containing the original synthetic trials to verify the four source files. The export command `python -B check_baseline.py --export` is for regenerating the empty fixture in the source checkout. The optional first argument to the Node script is a screenshot directory.

## Limits

The test app is a browser concept. It uses a scripted search, two dates, one conflict, fixed time options and fictional stars. The lock button illustrates dismissal only. The host model substitutes a predicate for the Android commit gate. Browser dimensions and text scaling do not measure Compose layout or TalkBack. These checks did not exercise native app performance, SQLCipher, authentication, model generation, actual encrypted restore or a phone. Those checks remain in [the validation plan](VALIDATION.md).
