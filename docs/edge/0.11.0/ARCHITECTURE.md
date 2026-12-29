# Edge 0.11.0 · Finding your way back

Design proposal · 29 December 2026 · [Walkthrough](review.html) · [Engineering decisions](CONTRACT.md) · [Acceptance plan](VALIDATION.md)

## What we want to change

A person finds a walk in Search, opens its plan and changes their mind. One Back returns to that exact search result. A second returns to the screen they searched from. They can always reach Calendar, Journal and Discuss with one tap. Locking the phone ends that journey immediately. After reopening Edge and unlocking the vault, the person can choose a fresh section if they enabled that option.

The proposal is based on **0.10.1 build 25** at `1c1662942aa8d88f962073715006414050b6798c`. It assumes no result from the ongoing 24-hour trial. The design introduces no vault migration, new permissions, model changes, background service or Android task manipulation. Keep schema 16, the current encrypted archives, grants and Models companion as they are.

## Three decisions

### 1. Make the main destinations visible

The current dock has Journal, Screens and Discuss. Calendar is the first screen on unlock but it has no permanent dock target. Give **Calendar · Journal · Discuss · Screens** four aligned positions. Keep the original orb for Screens, header Search and Lock, and the Journal ↔ Discuss swipe within those two roots. Memory and Settings remain available through Screens. Keep all six named destinations there. A scrollable list replaces the orbital arrangement in the proposal. It puts touch, keyboard and TalkBack in the same order.

| Action | Proposed result |
| --- | --- |
| Choose a different main destination | Start that section. End the previous caller chain. Preserve independent saved drafts. |
| Choose the active root | Do nothing. From a detail, return to its section root after the normal dirty-state check. No destructive second-tap behavior. |
| Header Search or Screens → Search | Push once over the actual caller. Choosing Search again stays put. |
| Open a reference | Push one caller. Read by identity and current revision. Back returns focus to the same row when still present. |
| Back in a nested view | Dismiss the keyboard, then the top sheet or local detail, then a caller. One layer per committed action. |
| Back at a different top level | Return to Calendar. Back at the Calendar root delegates to Android. No path depends on an offscreen pager index. |
| Back while locked | Let Android handle the task. Do not reveal the previous route. Android confirmation and recovery keep their own cancellation rules. |

The current day, routine or habit tab stays selected on a same-session link return. An explicit Calendar root action opens today. Preserve the existing date shortcut and the timer link as detail jumps. Never show an unguarded timer when Calendar is covered. If the keyboard hides the dock, keep Screens in the compact header.

### 2. Separate opening Edge from unlocking the vault

In the prior S23 trial, secure lock, key rejection and redaction passed. The launcher appeared after device unlock. The runner brought the existing trial activity forward before app confirmation. This is evidence for **manual re-entry**. It does not establish why the launcher appeared or that Edge can control what Samsung foregrounds.

- If Android resumes Edge, show the protected gate immediately. If Android stays at Home or another app, wait for the owner to choose Edge. No launch from a broadcast, task reorder, overlay, notification or automatic biometric prompt.
- Show a single neutral locked screen with **Unlock vault**, the existing backup recovery route and operation-specific feedback. Keep new vault setup, recovery, model tools and unavailable-credential help reachable. No last section, title, draft badge, model reply or return hint appears on that screen. Do not hide the existing cancel/retry escape route.
- Cold launch, manual **Lock vault**, process death and failed or cancelled authentication start fresh. Default to Calendar after opening, respecting Calendar cover and any required recovery step.
- Offer **Settings → Navigation → Offer to return after unlock**, off by default. With the switch on, an automatic interruption may keep one short-lived section choice in memory. After the controller permits private UI, present **Continue to Habits** or **Start in Calendar**. Back and expiry take the second action. No private page loads underneath the choice. Selecting either consumes the offer.

**Example** · From The Climb, an interruption can offer Habits. It cannot reopen the habit, a setback, a reflection or Ask once. A normal Back within an uninterrupted session can return to the precise prior view. This difference lets the user predict how much context is kept.

| Interrupted surface | Possible fresh target after opt-in |
| --- | --- |
| Today, dated day or plan detail | Calendar today. Skip a redundant Calendar choice in the native UI. |
| Routine list, habit list, The Climb overview | Routines or Habits on today's Calendar |
| Journal browser, Personal Universe or a star | Journal browser or the current month of Personal Universe |
| Idle Discuss or Memory overview | Ordinary Discuss landing or Memory overview, with normal visibility checks |
| Search, editor, reflection, Ask once, model work, recording, Memory detail, Settings, any pending action, modal or unknown screen | No offer. Open Calendar through its normal cover. |

These are proposed defaults. Five minutes is the **maximum lifetime for a shortcut**, independent of auto-lock. No content or authority survives in it. Existing draft persistence remains independent. The return path never applies an interrupted move, starts a timer, replays feedback, sends a message, starts recording, selects a model or accepts a memory.

### 3. Give movement a consistent meaning

Use [the existing arrival primitive](../../../edge/src/main/java/com/nullxoid/android/edge/EdgeControls.kt) with one animation owner per transition. Keep the dock, safe insets and header positions stable. Change the selected destination at the same commit as the incoming content. Never animate an outgoing private composition across lock.

| Change | Treatment | Focus and feedback |
| --- | --- | --- |
| Root change | 165 ms, rise 7 dp | Announce one heading. The swipe itself owns movement during pager gestures. |
| Link / Back | 165 ms, 12 dp along / against reading direction | Restore the opener by key. Mirror in RTL. |
| Screens, review or picker | 210 ms, rise 14 dp | Focus heading or first action. Return focus to the opener on dismissal. |
| Lock, hide, cover, authentication boundary | Immediate replacement, no fade, screenshot or shared element | Remove old semantics, focus, keyboard and temporary text. |
| Reduced motion or system animations off | No translation, shimmer or lingering fade | Selection, labels and live status still convey state. Keep Quiet independent. |

Keep Back, Search, Close and Lock compact with distinct symbols and spoken names. Keep text for unlocking, confirming, saving and destructive actions. Use a 48 dp minimum interactive area, 24 dp glyphs and a visible selected state beyond color. At enlarged text or short height move to a compact icon dock with accessible names and a visible page title. Screens always has full text. Let long labels wrap. Announce prompt errors once. Provide Light, Dark and AMOLED tokens. Do not hard-code the concept artwork into Compose.

## How to evaluate it

The [offline concept](review.html) uses fictional data and a simulated clock and authentication. Use the controls below the phone on narrow screens or alongside it on desktop. The Concept buttons stay outside the Android proposal. The [delivery plan](VALIDATION.md) separates design evidence from native checks. Keep the current phone build untouched until a later implementation is ready for isolated testing.
