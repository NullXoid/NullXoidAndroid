# Proposed Android contract · 0.11.0

[Design](ARCHITECTURE.md) · [Reference state machine](navigation.js) · [Validation](VALIDATION.md)

## What the current code actually does

Paths below are relative to [the Edge package](../../../edge/src/main/java/com/nullxoid/android/edge). These findings are from build 25. The [build 26 implementation](../../../edge/NAVIGATION.md) uses the existing EdgeVisits as the single route owner. The following proposal records the design stage.

| Current owner | Observed behavior | Change in 0.11.0 |
| --- | --- | --- |
| `EdgeActivity.kt` · `EdgeScreen` | `utility` and pager index choose the visible page. `follow` pushes a caller but `choose` usually clears the stack. With no caller, `goBack` sets `utility=null`. This exposes whichever pager page was last selected, even from Calendar. | One route reducer decides the destination and Back result. A pager draws or emits gestures. It cannot decide a fallback destination. |
| `EdgeVisits.kt` | Eight bounded callers, Calendar bookmarks, a chat position and direction already exist. Editor return, deferred entry requests, Search and Universe have separate owners. | Reuse these owners for visible content. Put references, return focus and a unique visit number in a single bounded path. No second competing return stack. |
| `EdgeNavigation.kt` | `page != null \|\| visits.available` enables Back. Journal and Discuss occupy a separate pager. Screens has orbital and linear presentations. | Derive Back availability, dock selection, headings and gestures from the route. Retain a single accessible Screens list. |
| `EdgeControls.kt`, `NullXoidOrb.kt` | `arrive` animates only incoming content. `NavigationFeedback` already checks app and system motion, open state and independent celebration rules. | Reuse the code. Assign one motion owner to each transition and suppress effects during revocation. |
| `vault/VaultController.kt` | `background` advances the epoch, clears private UI, cancels work and may briefly retain authorization according to auto-lock. `screenOff` always locks. Credential UI can temporarily cover the activity. | Keep this the sole access authority. Distinguish auto-lock, manual lock, prompt, recovery, timeout and revocation reasons. Navigation cannot extend authorization. |
| `EdgeApplication.kt`, `PrivateChat.kt` | Screen-off is observed by the app. Revocation stops chat and organization, resets trial state and unloads the selected model. | Retain cancellation, clear collectors and never reload or resend on return. |
| `vault/VaultPanel.kt`, `FieldShell.kt`, `CalendarPage.kt` | The panel handles setup, confirmation, recovery and cancel delay. Calendar cover is a separate preference. The shell reads timer data when private UI is allowed. | Place the gate **above** the shell, editor, pager and dialogs. Do not start timer or content reads while showing an offer. Recheck cover before fetching or displaying Calendar data. |

## One visible navigation owner

```mermaid
flowchart TD
  L[Android lifecycle and VaultController] --> G{May draw private UI?}
  G -->|No| P[Hidden, locked, prompt or recovery UI]
  G -->|Yes| O{Valid optional section?}
  O -->|Yes| U[Fresh choice with no private page behind it]
  O -->|No| R[Visible navigation session]
  U -->|Choose once| R
  B[Back, dock, swipe, links, chooser] --> R
  R --> A[Root, bounded callers and local overlay]
  A --> Q[Read current source via readForScreen]
  Q --> V{Epoch, visit and source still current?}
  V -->|Yes| D[Render incoming screen and restore focus]
  V -->|No| X[Discard or show unavailable]
```

1. Introduce a pure `EdgeNavigator.reduce(state, event)` next to `EdgeVisits`. Use a **closed** route type. Roots are Calendar with validated tab, Journal, Discuss, Memory and Settings. Search is a pushed destination even when opened from Screens. Distinguish a root selection from a reference to a specific item in the same section. An intent extra is never an internal route.
2. A visible frame holds `visitId, route, parentKey, focusKey, listAnchor`. A route can carry a stable ID and expected revision **only while authorized and visible**. Keep at most eight callers plus the active frame. Evict oldest first. Keep editor drafts, query text, model output, pending writes and loaded records in existing feature owners. Retire the old `returnPage` and `returnCards` branches when their paths have parity tests. No saved-state or navigation argument contains a private frame.
3. Bind the hierarchy to the current authorized epoch. Dispose the old tree synchronously on hide. Key the pager to the visible session and initialize it from the chosen root. Ignore framework-restored indices until mapped. Explicitly map Journal and Discuss rather than depending on enum ordinal. A user swipe commits once on settle. A programmatic pager move carries the current transition number and must not dispatch a second root event. Disable swipes behind overlays, blocked editors and pending work. Cancelled gestures leave the stack unchanged.
4. Render slow destinations with a neutral placeholder. Use `VaultController.readForScreen` for cancellable work. A result needs matching controller epoch, visible and authorized state, route serial, request number, source ID and revision or corresponding snapshot. Invalidate earlier work on rapid taps, a committed Back or a superseding edit even within one epoch. Never treat a matching title or recycled index as identity. On a stale row, refresh the parent, announce unavailability, then focus the nearest remaining row or heading. A late read must never navigate.
5. Resolve Back once in this order. Android prompt or picker owns its own surface. Then IME, secure sheet or chooser, local edit/selection, pushed frame, non-Calendar root, system. Local guards may refuse a transition. Consume one committed gesture only. Preview a cancelled system Back without mutating state or capturing private bitmaps. Returning from an unsaved draft uses the existing guard. No automatic Save or Discard.
6. Root buttons end the caller chain only after a successful leave. Preserve draft storage, stop or retire work using its current owner, and do not let a pending edit callback reopen the editor. A consumed review never becomes a navigable frame. With an uncertain write, re-read the source and offer inspection instead of retrying the write.

### Same-session contracts

| Journey | Revalidation and return |
| --- | --- |
| Search → plan → Back | `SearchSession` owns query and scope. Validate `SearchSnapshot`, plan ID and revision. Use `CalendarVisit` to expand only the matched plan. On Back restore the same result key and scroll offset, or refresh if the version changed. |
| Journal → Universe → star → source | Recheck `UniverseVisit` zone, month, star ID, cursor and current entry. Respect deferred draft handling. Back unwinds one level, restoring the source row. |
| Habits → The Climb → reflection → Ask once | One prior screen at a time. Dismissing Ask once discards its answer. No draft or transcript in navigation. Keep reminder opt-out, corrections and conflict resolution intact. |
| Discuss → citation → Back | Preserve the current chat position by conversation, page and sequence. Revalidate expiry, permission and source. No re-selection or generation on Back. |
| Connections → Memory, Calendar or Journal | Recheck the live card and linked destination. An unlinked or covered target cannot surface an old preview. |
| Day review → move → receipt | Use the existing planning session and commit guard. Return to the day after a successful write. Never reopen a consumed approval. |

## Interrupted sessions

The proposed option is a local UI preference, **off by default**. Persist only that Boolean with appearance settings. The sole temporary value is `ReturnOffer(area: ReturnArea, expiresAtElapsedMs: Long)`. Use an allowlist of Routines, Habits, Journal, Universe, Discuss and Memory. No custom string, date, selected object, row ID, scroll offset, draft, inferred activity, content, capability or caller path belongs in the value. A reflection, recording, pending move, active model operation, query, editor or other sensitive overlay vetoes the underlying page. Calendar today is already the fallback.

- Let the controller own one transient slot per live task. It is invalidated on task replacement. A feature publishes only a safe enum or null when the visible route **commits**. Clear eligibility before opening any sheet, beginning a sensitive operation, changing cover or entering an unresolved transition. Never inspect the old UI asynchronously to discover the last page. Unknown states yield null.
- When the application loses visibility, use that enum synchronously inside the revocation boundary. Keep it at most five minutes from the **first** interruption using `SystemClock.elapsedRealtime()`. Boundaries are exclusive. Hide then screen-off, screen-off then hide and later timer expiry must not refresh the deadline. Schedule best-effort expiry, recheck on every resume and use, and clear on invalid time. A route hint cannot change the existing lock timer, press Unlock, bypass credentials or keep the database open.
- Separate explicit `lock()` from screen-off, idle and background before attaching a shortcut. Today they share lock paths. Existing public Lock actions always discard. Clear the slot on cancel, failure, unexpected key or generation change, task finish or replacement, opt-out, setup, import, export, restore, recovery, shutdown or loss of secure device state. Retain no route through process death, disk, logs, preferences, saved state, crash analytics, screenshot, notification or launcher shortcut. No new alarm or receiver.
- Android authentication can hide the activity. Preserve the existing pending-auth identity and cancellation signal. A matching credential transition may finish opening the vault, but it never captures a second return target. If visibility is ambiguous, drop the offer. Existing credential success while hidden is handled only through `resumeAuthentication` after foreground. Keep the one-second cancellation guard and the current pending-auth deadline. There is exactly one prompt per explicit action.
- Require current foreground, unlocked device, authorized vault, `VaultPhase.OPEN`, `unlocked.value`, `step == NONE` and no recovery choice. A matching biometric callback alone is insufficient. Foreground refresh during the existing grace period can already satisfy this predicate. Do not add an extra authentication step. After actual screen-off, require the ordinary explicit vault unlock. Never log a credential or claim which method Android accepted.
- Before mounting the private tree, consume a still-valid offer through an explicit selection. Bind the UI event to the current visit serial and expiry. Back, skip or expiry consumes it into today's Calendar. A second interruption during the choice discards it. Recheck Calendar cover before resolving, opening, searching, counting or announcing a related target. Covered Calendar requires its independent reveal. A choice opens a fresh root with no prior stack. Universe uses the current month. Discuss uses the existing landing behavior, with no generation or previous scroll restoration. Access to Memory never enables it.
- Keep `FLAG_SECURE`, secure dialogs, foreground checks and epoch invalidation. The neutral gate must replace content in the same state change that removes access. Remove stale semantics nodes, pending focus, clipboard actions, keyboard targets and the previous frame. Preserve setup, restore and the existing locked model-management tools behind explicit navigation. No private pane, feedback or timer is composed behind the gate.

## Integration and rollback

Use the standard app and preview packaging only when an Android implementation is requested. No new dependency, SQL, schema, archive field, URI grant, runtime permission, service or model catalog change is proposed. Existing auto-lock choices remain immediate on leaving, one minute or five minutes. Turning the new switch off clears the transient slot immediately. The ordinary Calendar-first path must still work if the feature is disabled or fails to resolve.

The [JavaScript model](navigation.js) exercises routing decisions with abstract labels and simulated callbacks. It has no credential, data reader, real-time authorization, timer service, Android task or ability to open the vault. The remaining native work and failure cases are in [Validation](VALIDATION.md).
