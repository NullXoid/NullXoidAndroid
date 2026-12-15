# NULLXOID EDGE — VISUAL CHECKPOINT AGENT PROMPT

Prepared December 14, 2026. This activates the previously approved “Implement next” visual phase of the development supplement.

## Owner update and authorization

The owner reports: **“So far tests passed”** and has authorized proceeding.

Record this as a positive owner-reported result for the phone checks performed so far. The report does not identify every case, measurement or model/profile tested. Keep unreported phone checks, TalkBack, recovery/failure-path acceptance and real-weight model qualification individually pending. Do not turn this update into a claim that every release gate has passed.

Proceed with the floating navigation dock, NullXoid Orb, orbital menu and restrained browsing polish. Continue through implementation, verification and a reviewable signed test build. Routine reversible work within this scope is already authorized; do not stop for another design-direction confirmation.

## Baseline and preservation

- Repository: https://github.com/NullXoid/NullXoidAndroid
- Branch: `codex/edge-runtime-prototype`
- Production project: `edge/`
- Latest inspected head: `e4c557f707456619030c71186fdeb1417db372ec`
- Delivered functional build: Edge **0.4.1 (7)**, source `5d7382c029bd792943608e7782d3573a2cd583df`.
- Delivered APK SHA-256: `785e690d29f19f37d85a22bed81521004882c607c48beae7e6fa53b978cd2bc9`.
- Existing verification: [all 14 jobs passed](https://github.com/NullXoid/NullXoidAndroid/actions/runs/49311750090), including 38 JVM tests, synthetic large-journal navigation, recovery and signed-update checks.

Inspect the current head, working tree, repository instructions and subsequent owner reports before editing. These commits are evidence checkpoints, not reset targets. Reconcile work already completed rather than duplicating it.

Read the current development supplement, master plan, agent handoff and `docs/edge/PROGRESS.md`, `JOURNAL.md`, `VERIFICATION.md`, `SIGNING.md` and `VAULT.md`.

Preserve the existing bounded journal browsing, full-collection search, date/title filters, stable entry IDs, scroll anchors, encrypted drafts, source opening, sharing rules, milestone records, themes, feedback choices, native inference and recovery. Keep the existing package, owner signer, installed models, separate Models downloader and Companion intact. No storage/query or runtime rewrite is required for this visual assignment.

## 1. Close the small browsing verification gap

Before or alongside the visual changes, add a focused rendered UI test that actually selects a letter, **Numbers** and **Untitled**, verifies the reached entry/section, and exercises alphabetical fast-scroll dragging. Include an active filter case. The current test opens and closes the letter picker; database ordering/rank tests already exist. Retain those tests.

Clarify the current hold-up gesture instructions: the chooser can be invoked from the Journal list or bottom navigation area, and **Screens** provides a visible tap alternative. Preserve usable gesture activation areas as the dock changes. Do not restore a recognizer that steals text selection or fast-scroll drags.

## 2. Implement the floating dock

Use a compact floating dock with restrained translucency, rounded edges and a central NullXoid Orb. Build on the current native Compose navigation and state ownership.

Use **Journal — Orb — Discuss** as the starting arrangement: Journal and Discuss remain immediate labeled destinations; the orb opens the full labeled screen menu. Retain an easy Lock vault action. Adjust the arrangement only where measured layout/accessibility constraints require it, and explain that choice in the handoff.

Replace redundant navigation chrome carefully. Avoid simultaneous competing old and new bottom bars. Keep the current destination clearly indicated and retain a discoverable text label such as **Screens** or **Navigate** for opening the menu.

Respect system navigation insets, small screens, landscape and one-handed use. The dock must not cover the final journal rows, editor controls, chat composer, Send, Stop or recovery controls. Reserve layout space rather than painting controls over writing.

When the keyboard is open, prioritize the editor or composer. Hide or compact the dock as needed while keeping a visible navigation action available. Preserve keyboard dismissal, selection handles, unsaved drafts, source-opening safeguards and normal Back behavior. Do not shrink the usable writing area unnecessarily.

## 3. Implement the NullXoid Orb and screen menu

The orb is a small black-hole form with a lavender event horizon. Keep its appearance clear and restrained at phone size. Avoid a full animated space scene or expensive continuous blur.

Tapping the orb opens an orbital/radial menu with these functioning, plainly labeled destinations:

- Journal
- Discuss
- Search
- Settings

Keep **Lock vault** clearly accessible as an action. Do not add Calendar or Universe placeholders. Orb navigation and the existing horizontal swipes must reach the same screen state and preserve the same scroll/draft behavior.

Opening the menu transfers accessibility focus into it. Selecting a destination, tapping outside or pressing Back dismisses it predictably. Restore focus appropriately when it closes. Provide a linear menu arrangement when radial positioning cannot fit large text, screen-reader navigation or a constrained display. Every action must remain usable without a custom gesture.

Keep locked-state navigation generic. Lock dismisses the menu and all private overlays immediately; no previous entry titles, dates, counts or milestone labels may remain visible.

## 4. Drive orb feedback from actual app state

| State | Visual treatment | Required behavior |
| --- | --- | --- |
| No model loaded | Silver ring | Explicit unloaded status |
| Model ready | Lavender ring | Ready only when the runtime is actually ready |
| Loading or AI processing | Restrained progress treatment or subtle particles | Clear loading/working label; respect motion settings |
| Successful milestone confirmation | Brief golden acknowledgement | Trigger once after a successful user-confirmed save, respecting feedback preferences |
| Stopped, failed or blocked | Clear readable status | Do not leave a misleading ready or processing appearance |
| Vault locked | Closed ring with a lock symbol | Lock takes precedence; no private activity information |

Color and animation supplement text and accessible descriptions. Do not advertise ready state because a model file merely exists. Do not replay milestone celebrations when reopening an entry, changing screens or restoring an archive. Clear transient effects on lock/background and reject stale callbacks.

## 5. Polish browsing and appearance

Retain the established charcoal, black, lavender, purple, silver and white palette with matching **System/Light/Dark** support. Use gold sparingly for confirmed milestones. Keep body text easy to read, backgrounds quiet and controls identifiable.

Polish the existing fast-scroll control with a lavender orb handle, translucent date bubble and brief appearance/disappearance transitions. Preserve its real drag target, correct date/letter destinations, cancellation and latest-request behavior. Distinguish the scroll handle visually from the main navigation orb.

Add optional restrained haptic feedback at meaningful group boundaries, never on every pointer movement. Preserve Quiet/Gentle/Celebratory and reduced-motion choices and honor disabled Android animations. Keep scroll haptics optional and easy to disable. Persist any new preferences inside the encrypted vault, with the required schema and recovery changes if a new stored field is introduced.

Maintain minimum 48 dp interactive targets, readable contrast and screen-reader labels. Keep reduced-motion screens fully functional with static state indicators. Avoid permanent idle particle loops. Optional left-handed dock/rail placement may be investigated, but it must not hold up this checkpoint.

## 6. Validation tied to the changed behavior

Use synthetic content and the existing large-journal fixture. Run the applicable required workflow gates and targeted regressions for:

1. Each menu destination, selected-state indication, Back/outside dismissal and accessible fallback.
2. Journal↔Discuss swipes and the hold-up chooser without conflicts with list dragging, the rail, text selection or Android Back gestures.
3. Exact entry/offset restoration through dock/menu navigation, utilities, editor return and source opening; retain dirty-draft protection.
4. Editor and Discuss with keyboard visible, standard and enlarged text, small/constrained layouts, and light/dark themes. Save, Send, Stop and Lock remain reachable.
5. Lock during an open menu, active date bubble, animation, query or AI operation; late callbacks cannot reintroduce private UI or effects.
6. Actual model-state labels and milestone acknowledgement, including reduced motion and quiet feedback. Synthetic runtime states test UI behavior without proving real-model quality.
7. No material browsing responsiveness regression against the functional baseline on a named, comparable test environment. Report measurement method; do not claim phone smoothness or peak memory from emulator snapshots.
8. Packaging/privacy boundaries and same-signer update continuity; exercise migration/backup/restore if any persisted data or preference format changes.

Capture synthetic screenshots of Journal, Discuss, the open orb menu, editor/composer with the keyboard, fast scrolling, large-text fallback and locked state. Include both themes where appearance differs. Preserve production secure-window protections; use the existing test screenshot mechanism.

## 7. Keep the scope bounded

This assignment covers visual navigation, feedback and interaction polish for implemented functionality. Calendar, tasks, scheduling, external calendar access, Time Warp, expanded Personal Universe, XP economies, companions, voice/media and broader automation remain deferred.

Edge retains no INTERNET permission, analytics or remote fallback. Keep the downloader separate. New UI must not change sharing grants or model recall scope. The 270M remains experimental and 1B remains an experimental everyday-use candidate until separately qualified.

Prioritize newly reported integrity, privacy, recovery or core usability defects if they appear. The owner's partial positive phone report authorizes this next phase without closing unreported acceptance cases.

## 8. Deliver a reviewable visual checkpoint

Work in small checkpoints: browsing test follow-up; dock/menu structure; visual states and scroll feedback; verification and packaging. Continue to an installable result rather than stopping at a mockup or another plan.

Return:

- A concise account of the implemented design and any material tradeoffs.
- Changed files and source commit, with actual test results and known limitations.
- Synthetic light/dark screenshots showing the new interactions.
- An owner-signed APK with an increased version code, verified package/certificate continuity, SHA-256 and in-place **Update** instructions.
- A short phone checklist focused on the new controls and transitions.
- Updated master plan, agent handoff and repository documentation. Record the owner's “tests passed so far” report accurately, make the visual checkpoint current, and preserve outstanding phone/model gates.

Do not merge to main or publish a public release without authorization. Do not perform destructive testing on the owner's vault. Finish with a concrete test build and clearly identified remaining owner checks.

**Development principle:** Make it work. Make it reliable. Make it beautiful. Then make it extraordinary.
