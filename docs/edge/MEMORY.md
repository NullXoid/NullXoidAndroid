# Memory in Edge 0.5.0

**Memory starts off.** Unlock the vault and go to **Screens → Memory**. This is the management center for the whole vault, including facts limited to individual conversations. You can review and forget existing memories while recall is off. Turning it on allows Discuss to use the approved facts listed here, subject to their scope and expiry.

## Try it with a fictional project

1. Choose **Turn on memory** and confirm. Choose **Add memory**.
2. Enter **Project code** as the topic and **HARBOR-573** as the fact. Pick **Projects**. The other categories are Identity, Preferences, Goals, Relationships and Decisions. Categories organize the list.
3. New facts default to **Chat N only**. To try recall in a different conversation, choose **All chats**. Set an expiry of **1 day**, or choose 7, 30 or 90 days or **Never**.
4. Choose **Review before saving**. Check the value, source, scope and time. **Back to editing** lets you revise it. Confirm with **Save across all chats**. For a private fact, the confirmation says **Save in Chat N** instead.
5. In Discuss, start a new chat with a model ready and ask “What is my project code?” The answer should say “HARBOR-573” and carry the **Saved memory · project code** label. The exact lookup runs locally. For a generated answer, try “Draft a short heading using my project code.” Check whether the model followed the request separately.
6. Open **Memory**, search for the topic and select **Review memory**. Edit the value and confirm the replacement. Look at **Version history** and ask the question again in a fresh chat. Use **Forget memory** and confirm when finished.

You can also tap **Remember** below one of your own messages in Discuss. “My favorite color is turquoise.” can prefill a topic and value. Edit the suggestion before approving it. For other phrasing, enter the topic and value yourself. **View original message** opens the exact writer message from the review screen. A saved fact can differ from that message.

## What Discuss can use

- A topic is a short English label beginning with a letter. Use ASCII letters, digits, spaces, hyphens or underscores, up to 64 bytes. The key ignores case, normalizes separators and accepts “favourite colour” as “favorite color”. The fact is one nonempty line, up to 256 UTF-16 code units. A few generic topics such as “journal” are reserved.
- Ask about a single named topic. “What is my favorite color?” and “What should you call me?” for **Preferred name** are supported. This version uses phrase matching. Paraphrases, implicit references and questions about several topics can miss. Historical, journal and explicit chat-only questions follow separate routes.
- A matching assignment in the eligible writer messages of this conversation takes precedence. Next comes an approved fact for this chat, then an approved all-chat fact. Editing a saved value does not rewrite a message. A chat correction does not edit the saved value.
- A direct answer uses the value itself. A matching planning or writing request supplies the model with one quoted fact and the question. This path omits other history and journal passages. Generated wording can still be wrong. The topic label identifies replies tied to a saved revision.
- The app saves only a reviewed manual entry or a reviewed fact originating in a writer message. Journal grants, journal edits, assistant messages and ordinary chat turns never create memories. Journal-to-memory extraction is deferred in the [backlog](BACKLOG.md).

## What changes or disappears

| Action | Effect inside the current vault |
| --- | --- |
| Edit and approve | Keeps the prior revision in history and removes replies linked to the old value. Topic and source stay fixed. To rename a topic, save a new fact and forget the old one. |
| Turn off memory | Keeps the saved facts for review. Removes linked replies across all chats and stops recall. Turning it on again allows future use. |
| Forget memory | Removes the fact, its complete version history and linked replies across chats. |
| Reach expiry | Blocks recall at the deadline. Cleanup runs on open and relevant reads. The open Memory and Discuss screens also watch the deadline. An expired current revision removes the entire chain and linked replies. Expiring a historical revision removes that revision. |
| Delete a chat | Removes memories tied to its writer messages or scoped to that chat, including ties in older revisions. This can remove an all-chat memory and its replies in other chats. |
| Restore a backup | Removes linked replies and pauses memory. Review the restored list before enabling it again. |

**Original messages survive forgetting, expiry and disabling.** They may still answer questions through ordinary conversation history. Separate journal entries keep their existing permissions. Forgetting a fact cannot change an exported backup. Restoring an older archive can bring back a fact that was forgotten later. Forget unwanted records before re-enabling memory.

## Storage and checks

Back up the vault and keep its recovery code separately before the first unlock in 0.5.0. Opening schema 10 upgrades it to 11 within SQLCipher. Older builds cannot open the upgraded database. The portable archive format is unchanged.

[MemoryData](../../edge/src/main/java/com/nullxoid/android/edge/vault/MemoryData.kt) stores the on/off state and change counter in `memory_state`, revisions in `memories`, and the reply-to-revision association in `memory_links`. The vault allows 256 current facts and 2,048 revisions total. A topic can have one current fact per scope. The [policy](../../edge/src/main/java/com/nullxoid/android/edge/memory/MemoryPolicy.kt) selects only eligible current revisions. A stale review, missing writer, mismatched scope approval or lost unlocked session prevents the write.

[Discuss](../../edge/src/main/java/com/nullxoid/android/edge/PrivateChat.kt) checks the active conversation, revision, change counter and eligibility again when saving a linked reply. It withholds generated text until the commit succeeds. A linked reply is excluded from later prompt history and one-tap journal saves. [Topic matching](../../edge/src/main/java/com/nullxoid/android/edge/memory/MemoryTopics.kt) and [turn construction](../../edge/src/main/java/com/nullxoid/android/edge/MemoryTurn.kt) are independent of the selected model.

[Android checks](../../edge/src/androidTest/java/com/nullxoid/android/edge/vault/JournalBrowsingChecks.kt) exercise the production store and recovery on disposable data. The earlier [prototype](../../edge/src/androidTest/java/com/nullxoid/android/edge/vault/DisposableMemoryLedger.kt), including its simulated journal sources, remains in the test package. See the [device checklist](JOURNAL.md#050-memory-checks) and [build evidence](VERIFICATION.md#persistent-memory).
