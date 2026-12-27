# NullXoid Edge 0.9.0 · Design review

[Open the interactive walkthrough](review.html) in a local browser. It runs offline with fictional data. The 0.8.0 phone trial is separate.

1. **Transitions** — Open *Print the proof* and press Back or Esc. Check where focus returns. Try **Reduce motion** with the same path.
2. **Day review** — Choose **Review day → Move** beside *Print the proof*. Monday has a 15-minute overlap. Try the 11:00 opening, review the change and view the destination day. Reset and try the lock icon during confirmation.
3. **Universe** — Select a bright star or its list row. Open the journal entry and return twice. The same star should still be selected.

Use **Reset demo** to restore all examples. The walkthrough represents selected interactions and uses no vault or model. It includes no installer.

| Document | Purpose |
| --- | --- |
| [Architecture](ARCHITECTURE.md) | Product decisions, transition behavior, Calendar example and milestone scope |
| [Engineering contract](CONTRACT.md) | Kotlin integration points, state lifetime, exact fields, transaction and monthly read |
| [Validation plan](VALIDATION.md) | Ordered implementation slices, future Android checks and optional field observations |
| [Local results](RESULTS.md) | Executed checks, commands and limits |
| [Qwen3 case E-07](E-07.json) | Synthetic evidence from 0.7.1 and 0.8.0. Deferred independently of the design. |

**Concept previews** · [Calendar](previews/calendar.png) · [Move](previews/move.png) · [Universe](previews/universe.png)

The proposal keeps schema 15. The included [empty database definition](baseline-15.sql), [reference logic](move_reference.py), [baseline verifier](check_baseline.py), [contract tests](check_design.py) and [browser checks](check_review.cjs) let the next implementation compare behavior without using personal data.
