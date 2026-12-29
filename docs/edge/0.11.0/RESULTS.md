# Local design results · 29 December 2026

**Baseline** · Local design worktree on the same source as 0.10.1 build 25. The [reference model](navigation.js) contains no Android access. The examples are synthetic. No phone, vault, model runtime, APK or signing job participated in these checks.

| Check | Result |
| --- | --- |
| [Navigation decisions](check_navigation.cjs) | 14 tests passed. Includes a deterministic 20,000-event sweep with bounded stacks and no visible frames in protected phases. |
| Back and identity | Checked caller bounds, cancelled Back, root fallback, repeated actions and discarded stale tickets. A browser path distinguished two fictional plan selections across nested Search. |
| Return policy | Checked default off, manual lock, automatic interruption ordering, cutoff at five minutes, stale confirmation, revocation, process death, cover, sensitive routes, eligible sections and opt-out. |
| [Interactive prototype](check_review.cjs) | Passed the four configurations below. Checked focus restoration, multiple callers, lock redaction, optional return, expiry, manual lock, cancellation, Ask once isolation, Calendar cover, three themes, minimum button boxes, horizontal overflow and reduced motion. |
| Offline scope | Only local file requests were observed. No localStorage or sessionStorage entries were created in the isolated browser contexts. |

| Viewport | Root text | Motion |
| --- | ---: | --- |
| 390 × 844 | 100% | Standard |
| 1280 × 960 | 100% | Standard |
| 360 × 800 | 145% | Reduced |
| 320 × 760 | 200% | Reduced |

An initial layout let artwork overflow a card. A later visual review found the alternate Calendar action below the fold at 200% text. The updated card clips its illustration and the return panel uses shorter copy and smaller margins. The tests now check for both actions fitting in the panel. These are CSS measurements and simulated interactions. Real Compose layout, the IME, TalkBack, predictive Back, secure windows, S23 foreground behavior, biometric prompts and device frame times still need [native validation](VALIDATION.md).

## Reproduce

Use Node with the Playwright module and installed Chrome. Python 3 is needed only for the portable package. Run in this folder.

```text
node --test check_navigation.cjs
node check_review.cjs
python -B package_design.py ../portable
```

Pass an optional output directory to the browser check for preview images. Set the environment variable `REVIEW_FILE` to an absolute path to run the same tests against the self-contained HTML. The ZIP includes the source, design documents, previews, runnable checks and checksums.
