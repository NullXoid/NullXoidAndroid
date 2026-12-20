# User-controlled memory for Edge

**Status in 0.4.10** · The approval and retrieval rules are implemented. An Android test exercises an encrypted prototype. The installed app has no memory store, no memory screen and no path that turns a conversation or journal passage into a saved preference. Vault schema 10 stays in use. These are the foundations for the proposed 0.5.0 release.

## What a correction means

Suppose a journal entry says the writer likes blue. In a conversation, the writer says “Actually, my favorite color is purple now.” In 0.4.10 a supported current-color question can still use purple after a topic change in that same eligible chat. A question about the entry can report blue if the entry is authorized. Ending access removes the journal evidence. The correction never edits the journal or silently becomes a preference for other chats.

The future review screen could offer to save purple. It must show the exact text, source, scope, expiry and any fact it replaces. The writer can cancel, save for this chat or deliberately allow use across chats. A journal grant by itself never authorizes a save. Saving something for a single chat never expands source permissions.

## Implemented contracts

[MemoryPolicy.kt](../../edge/src/main/java/com/nullxoid/android/edge/memory/MemoryPolicy.kt) contains the domain types, pure rules and the interface for an unlocked store.

| Type | Meaning |
| --- | --- |
| `Proposal` | A normalized topic key, nonempty value of up to 256 UTF-16 code units without control characters, source, scope and optional expiry. A proposal is inert. |
| `MemorySource` | Manual input, an exact journal entry and revision, or a writer's conversation and message sequence. The source types exclude assistant responses. A production adapter must verify the actual row and author. |
| `MemoryScope` | One chat or all chats. A chat-scoped writer proposal must target its originating chat. |
| `Approval` | Cancel, save in this chat or save across chats. The action has to match the proposed scope. A future UI must bind a single decision to the exact reviewed proposal and previous revision. |
| `Revision` | A stable ID, increasing revision number, original creation time, confirmation time and immutable proposal. A correction adds a revision. |
| `SourceAccess` | Live authorization for the requested chat. Denial prevents use. An all-chat fact requires all-chat source access. |
| `MemoryLedger` | Confirm, read the current value, forget a specific head or revoke a source. Each implementation must belong to one unlocked vault session. |

Look up only the newest revision per ID. Reject future confirmations, expired values, missing access and the wrong scope. An eligible chat-specific value takes priority over a general one. If multiple eligible values have the same winning priority, return no result. An expired head cannot revive an older revision of that ID. No text search, embedding or model call is needed to select an approved fact by topic.

## Proposed flow for 0.5.0

```mermaid
flowchart TD
    A[Manual text, writer message or authorized journal revision] --> B[Review exact proposal and scope]
    B -->|Cancel| C[Discard proposal]
    B -->|Confirm| D{Session, source and revision still valid?}
    D -->|No| C
    D -->|Yes| E[Invalidate affected replies and commit new revision together]
    E --> F[(Encrypted vault)]
    G[Question in an unlocked chat] --> H[Look up current revisions for the topic]
    F --> H
    H --> I{Scope, source and expiry still valid?}
    I -->|No| J[Exclude the fact]
    I -->|Yes| K{Single winner at highest eligible priority?}
    K -->|No| J
    K -->|Yes| L[Resolve any newer correction in this chat]
    L --> M[Recheck access and link the reply to its evidence]
    N[Forget, revoke, edit or expire] --> O[Invalidate linked replies and purge affected records]
    O --> F
```

Only the pure rules and disposable database checks below run today. The review, prompt and reply integration in this diagram describes the intended production behavior.

## Encrypted prototype

[DisposableMemoryLedger.kt](../../edge/src/androidTest/java/com/nullxoid/android/edge/vault/DisposableMemoryLedger.kt) lives in the Android test source set. It creates `memory_fixture` only in a disposable SQLCipher vault. The instrumentation test uses a separate `linked_fixture` table to simulate replies that depend on a saved fact. There is no production migration.

A confirmation checks the approval, source, scope and previous ID and revision. It invalidates dependent records before a correction and rechecks eligibility and the unlocked session before commit. Losing the session during invalidation rolls back the entire write. Forget removes the entire revision chain. Revoking a journal source removes all chains that refer to that entry, including older revisions. Revoking a writer source targets a specific message. Expiry blocks reads. The fixture requires an explicit purge to delete expired rows.

[Policy tests](../../edge/src/test/java/com/nullxoid/android/edge/memory/MemoryPolicyTest.kt) cover scope, sources, revisions, ambiguity and expiry. The [encrypted Android test](../../edge/src/androidTest/java/com/nullxoid/android/edge/vault/JournalBrowsingChecks.kt) exercises close and reopen, two chats, cancel, denied scope expansion, lock rollback, stale writes, expiry, forget, access changes and journal edits. The prototype denies writer sources in its database adapter until real message provenance is available.

## Before enabling memory in 0.5.0

1. **Review and management.** Start with memory off. Show current and historical values, sources, scopes and expiry. Provide edit, forget and disable controls. Require a fresh decision when the text, source, expiry, scope or prior revision changes. Never derive consent from a model reply. Treat memory text as data.
2. **Source enforcement.** Resolve the journal revision and policy or the original writer message in the unlocked database. Stop on a missing, deleted, private or superseded source. Recheck at lookup, prompt construction, display and persistence. A live chat correction should win over an older saved value for current questions in that chat. Ask before changing the stored value. Use explicit historical evidence for historical questions.
3. **Real dependencies.** Record the memory ID and revision on each derived reply. Invalidate dependent replies, indexes, caches and pending generations in the same operation as an edit, forget, expiry, source deletion or revocation. A lock must clear plaintext, pending review and outstanding work. Do not put fact text in logs, model settings or diagnostics.
4. **Migration and recovery.** Version the production schema only when the UI and lifecycle are ready. Test an upgrade from schema 10, interrupted writes, backup and restore, clock changes and a purge of expired data before retrieval. Specify how older backups handle forgotten facts and renewed consent before enabling restore.
5. **Acceptance.** Exercise real writer and journal permissions, scope changes, overlapping saves, chat deletion, grant removal during inference, model switches, lock and reopen, and both models on the S23. Repeat the long conversation and extended thermal test. Keep production activation gated until these checks pass.
