# NullXoid Edge · The Climb

**0.10.0 design review** · [Open the offline walkthrough](review.html) · [Phone preview](previews/recovery-390.png)

Everything in the walkthrough is fictional. It runs in a browser with local files, no vault, no real messages and no model. Open `review.html` alongside its three JavaScript files. In the ZIP, extract the whole folder first. Refresh or use the circular arrow to restore the examples.

## Try these paths

| Goal | Example |
| --- | --- |
| Stop | Choose **Late-night scrolling → I slipped**. Open the Day 7 note, preview **Ask once**, close, then **Next day → I resisted**. Look for 1 current, 30 best and 48 in all. |
| Build | Choose **Morning walk → I made a start**. The run stays at 12. Finishing the walk later that day adds exactly one day. |
| Reduce | Choose **Afternoon coffee → I chose tea → Review milestone → Leave a sample note → Save and show at setbacks**. Close, then choose **Next day → I had coffee**. Try **Stop showing this**. Repeat from reset with a private note for comparison. |
| Monitor | Choose **Focus breaks**. Log a pause, then a second one on the same date. Compare the number of observations with the number of dates. |

Use **How it works → Reset and try a mixed day** to resolve two opposing records and inspect History. The pause button reduces motion. At a marker, preview a Journal star connection and unlink it. The sample uses a fixed fictional star and preset notes. Calendar and Ask once stop at previews.

## Design package

- [Product architecture](ARCHITECTURE.md) covers progression, four environments, phone navigation and feature boundaries.
- [Engineering contract](CONTRACT.md) maps reads, writes, proposed schema 16, visibility, cancellation and integrations onto build 23.
- [Delivery and validation](VALIDATION.md) separates the six implementation phases and future Android acceptance checks.
- [Executed checks](RESULTS.md) records what ran locally and what still needs an Android build.
- [Scoring oracle](progress.js) and [schema proposal](proposal-16.sql) are review aids with executable tests.

**Phone concepts** · [Stop](previews/stop-390.png) · [Recovery](previews/recovery-390.png) · [Build](previews/build-390.png) · [Reduce](previews/reduce-390.png) · [Monitor](previews/monitor-390.png) · [Large text](previews/recovery-320.png) · [Desktop comparison](previews/recovery-1280.png)

These browser concepts were designed against 0.9.0, build 23 and vault version 15. See [the Android implementation](../../../edge/THE-CLIMB.md) for build 24, migration behavior and testing scope.
