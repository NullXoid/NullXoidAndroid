# Thought organization in Edge 0.6.0

Build 19 is a development build. Its first vault open upgrades SQLCipher schema 11 to 12. Keep a pre-upgrade encrypted backup and its recovery code separately. A 0.5.0 installation cannot open a schema 12 database. The debug variant shares the disposable test package ID with earlier debug builds.

## Try it with fictional writing

In **Journal**, save an entry, reopen it, and choose **Organize**. Alternatively, in **Discuss**, open the chat menu and choose **Organize my messages**. Check up to 12 of your own sent messages in one conversation. Older pages retain the current selection. Selecting a previous group reopens those specific messages. **Show original** displays the source text.

Try the following entry.

> Maybe I could build a folding bench. How much lumber would I need? I decided to keep the old vise. I haven’t built the bench.

Choose **Review excerpts only** to work without a model. With a loaded local model, **Suggest English labels on device** requests categories and certainty for numbered quotations. Classification is experimental. Review each quotation even when the label looks plausible.

| Mode | What to review |
| --- | --- |
| Group my thoughts | Filter by category or show only items awaiting a decision. |
| Summarize | The first excerpt from each of up to five categories appears first. Select the complete passages you want to retain. |
| Plan next steps | Possible steps appear first in source order. The remaining material is still available. Saving creates no calendar items. |
| Rewrite for clarity | Use **Edit** to add your own wording next to the quotation. Automatic rewriting is disabled pending separate evaluation. |

Use **Keep** or **Skip** on each passage. Tap a selected choice again to clear it. **Apply edit** changes only this view and returns the item to review. Each applied action updates the encrypted draft. Pending field text disappears on dismissal or lock.

**Review options** offers an explicit count before skipping all remaining items, including hidden categories. Save requires a decision on every item and at least one kept item. Replacing a saved view requires confirmation. **Edit a copy** starts another complete review from the saved items and the original, without restoring skipped notes.

## Storage and boundaries

- One entry revision or a sorted list of writer message IDs identifies a source. The combined limit is 64 KiB of UTF-8, with a limit of 16 KiB per message. The model sees only the selected bodies. No other history, reply, grant, memory, title or chat draft accompanies them.
- Each source and mode can have one review draft and one saved view. Earlier outlines retain their original text and acceptance flag. A title, body or recall policy change that invalidates the entry removes its organized records. Deleting a chat removes the views attached to it. Existing backups retain their snapshots.
- Edge tracks half-open UTF-16 ranges into each original. It verifies boundaries, complete draft coverage, source and message role, order, versions and choices. Quotations always come from the original. Annotations are stored separately. Each annotation allows 4 KiB. A view has at most 1,024 cards and a 120,000-byte content budget.
- The local model gets up to six passages and 400 UTF-16 units per batch. The backend counts the templated prompt. Measured overflow splits the batch or passage. One clean empty response can retry with the same isolated prompt. The per-run budget is 256 attempts, including retries. Missing, unsupported, ambiguous or unprocessed classifications stay in **Your words**. The English evidence rules are conservative heuristics. They cannot verify truth or reliably identify every language.
- A failed engine or cancelled run leaves earlier completed work in place. Before committing, the vault verifies the current source, versions of both slots, unlock session and active operation. Saving removes skipped cards and promotes the draft in one transaction. Vault limits are 32 distinct selections per chat, 20,000 sets and 100,000 cards, subject to database capacity.
- Organization never grants Discuss access, adds memories, marks milestones or schedules tasks. No global thought management screen is included.

## Validation before an owner build

Run `./gradlew testDebugUnitTest assembleDebug assembleDebugAndroidTest assembleRelease` in `edge`. Model examples use scripted responses. The disposable Android suite includes `organizationLifecycle`, `organizationRecovery` and a controlled model check. Run these on an isolated test installation before testing any owner upgrade.

1. Upgrade a disposable schema 11 vault. Inspect an earlier accepted outline, create a new draft, lock, unlock and resume. Save, regenerate, interrupt, then verify both versions.
2. Try the same words at different positions, a multi-page chat selection and a long entry containing combining marks, emoji and CRLF. Check the first, middle and final quotes against **Show original**.
3. Verify that an assistant message cannot be selected. Edit a source title, revoke recall, delete a conversation, and restore an encrypted backup. Check which views remain after each operation.
4. Repeat using Gemma 4 E2B and Qwen3 1.7B INT4. Record only aggregate label and fallback counts, retries, time and memory. Examine any false decision, reported accomplishment, missing text or late write before release.
5. Check portrait, landscape, large text, keyboard navigation and lock during inference. Confirm the signed upgrade retains the expected package identity and existing vault on a disposable device.
