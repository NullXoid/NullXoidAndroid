# Edge 0.11.0 · Navigation and return after lock

Local Android implementation · Build 26 · [Design](../docs/edge/0.11.0/ARCHITECTURE.md) · [Acceptance plan](../docs/edge/0.11.0/VALIDATION.md)

## Finding your way back

Calendar, Journal and Discuss have their own dock buttons. **Screens** opens a single list with all three, Search, Memory and Settings. The orb remains the Screens button. With the keyboard open or little vertical space, look for it at the top. Large text and narrow layouts use icons with spoken names in the dock. Screens always spells out the destinations.

Try opening Journal, searching for a plan and choosing **Open day**. Back returns to the matching search results, then Journal, then Calendar. At the Calendar root, Android handles Back. Choosing a different main section clears the old path. Choosing Calendar from Habits or Routines returns to the current day. A Journal ↔ Discuss swipe changes sections when the pager settles.

The active destination and up to eight callers live in `EdgeVisits`. Each committed change advances a visit number. The pager maps its two indices explicitly and cannot supply the Back destination. Editors and feature-specific sheets retain their own controls. Search, Calendar, Discuss and Personal Universe keep their existing visible-session bookmarks and validate sources when opening a link. A late result from an old visit cannot initiate a new route.

## Returning after a lock

By default the vault opens in Calendar. Turn on **Settings → Navigation → Offer to return after unlock** to get a choice after an automatic interruption. Open Edge yourself if Android stays on Home. After a screen lock, tap **Unlock vault** and confirm in Android. A return during the configured background grace period uses the existing vault policy.

| Last eligible view | What Continue opens |
| --- | --- |
| Routines or Habits | Today's matching tab |
| The Climb overview | Habits list, with no selected habit |
| Journal or Personal Universe | Journal browser or the current Universe month |
| Idle Discuss or Memory overview | Ordinary Discuss landing or Memory overview |

**Start in Calendar**, Back, expiry or a second interruption clears the choice. Manual **Lock vault**, cancellation, recovery, replacement of the task and process death also clear it. Covering Calendar blocks its shortcuts, including the cross-screen timer. Sensitive views such as a journal editor, Search, a reflection or Ask once have no shortcut. Ordinary encrypted draft saving is independent.

Only the switch is persisted. The controller holds an optional section enum and an elapsed-time expiry in memory for up to five minutes from the first interruption. Authorization, screen visibility and Calendar cover are checked separately. The protected gate replaces the shell before a choice is made. It cannot start an Android prompt, foreground the app, replay a write or send a message by itself.

## Motion

A root change rises 7 dp. A linked screen travels 12 dp along the reading direction and returns the other way. Screens rises 14 dp. A drag owns its transition. Unlock, lock and the section choice replace the screen directly. App and system motion settings apply independently of Quiet feedback.

## Development checks

- Run `gradlew.bat :testDebugUnitTest :downloader:testDebugUnitTest` from this directory. `EdgeNavigationTest` covers pure routing, visit identity, allowlisted targets, first-interruption timing and revocation.
- Build emulator APKs with `gradlew.bat -PedgeEmulator=true :assembleDebug :assembleDebugAndroidTest`. Use only an isolated x86_64 test installation with a freshly provisioned synthetic credential and disposable vault. The debug ID is shared with older previews.
- The `VaultDeviceChecks` methods `navigationScreens`, `climbScreens` and `continuityAndUniverse` each require a fresh fixture. They drive Android's credential prompt. The new cases call the controller's screen-off and background paths directly to test interruption ordering. The Climb checks use the excerpt checker without model inference.
- Keep physical screen-off, Samsung launcher behavior, biometric confirmation, TalkBack, predictive Back, device performance and owner-signed updates as separate checks. An emulator pass does not certify these.

Schema 16, archives, permissions, model catalog and the companion version are unchanged.
