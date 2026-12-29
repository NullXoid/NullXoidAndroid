# NullXoid Edge 0.11.0 · Navigation and return after lock

**[Android implementation · build 26](../../../edge/NAVIGATION.md)** · [Android validation](ANDROID-RESULTS.md) · [Open the interactive concept](review.html) · [Desktop preview](previews/calendar-1280.png) · [Return choice](previews/return-390.png)

Branch `codex/edge-0110-architecture` starts from 0.10.1 build 25, commit `1c16629`. The engineering plan and offline prototype below record the design stage. The Android implementation is on the same branch. The vault format is unchanged. All examples are fictional. The preview simulates authentication without collecting credentials.

## Take a two-minute tour

1. **Search and return.** Choose the first example. Open **Walk the ridge**, then Back twice. The first step returns focus to that search result. The next takes you to Journal. Use the top arrow or Escape.
2. **Return after lock.** The second example enables the optional shortcut for this scenario. Press **Simulate screen off → Reopen Edge → Unlock vault → Simulate approval → Continue to Habits**. The habit list opens with no selected record. Repeat with **+5 minutes** or the header lock icon. Calendar opens after approval instead.
3. **Interrupt Ask once.** The third path starts on a fictional answer. Turn the screen off and return. Neither the answer nor a shortcut to the reflection survives.
4. **Explore the shell.** Use Calendar, Journal, Discuss and Screens. Try **Screens → Settings** to switch the shortcut on and try Calendar cover. Reset restores the default examples. The controls below the phone on small screens move alongside it on desktop.

## Proposed decisions

- Give Calendar a permanent dock position. Keep Search one tap away and use the orb for a labelled Screens menu.
- Return to the exact caller while the session remains visible. Let Back from a secondary root return to Calendar. Let Android handle Back from Calendar.
- After an automatic interruption, offer a fresh section only if the owner enabled the option and the vault permits private UI. Keep the shortcut in RAM for at most five minutes. Manual lock clears it.
- Preserve the current vault and model boundaries. A device unlock never initiates a forced foreground launch. The owner chooses when to reopen Edge.

[Product and visual design](ARCHITECTURE.md) · [Android contract](CONTRACT.md) · [Rollout and acceptance tests](VALIDATION.md) · [Local results and reproduction](RESULTS.md)

[Calendar](previews/calendar-390.png) · [Screens](previews/screens-390.png) · [The Climb](previews/climb-390.png) · [Locked](previews/locked-390.png) · [After unlock](previews/return-390.png) · [Large text](previews/return-320.png) · [Light theme](previews/light-390.png)

The portable HTML file runs on its own. For the source edition, keep `review.html`, the two JavaScript files and `review.css` together. No account, network, Android device or model is required.
