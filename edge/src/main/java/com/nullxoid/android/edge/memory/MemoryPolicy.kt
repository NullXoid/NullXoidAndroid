package com.nullxoid.android.edge.memory

/** A proposed fact is never a permission. The eventual review screen must bind
 * approval to this exact immutable proposal, scope, expiry and prior revision. */
internal sealed interface MemorySource {
    data object Manual : MemorySource
    class Journal(val entry: String, val revision: Long) : MemorySource {
        init { require(entry.isNotBlank() && revision > 0) }
    }
    class Writer(val conversation: String, val sequence: Long) : MemorySource {
        init { require(conversation.isNotBlank() && sequence > 0) }
    }
}

internal sealed interface MemoryScope {
    class Chat(val id: String) : MemoryScope { init { require(id.isNotBlank()) } }
    data object AllChats : MemoryScope
}

internal class Proposal(
    val topic: String, val value: String, val origin: MemorySource,
    val scope: MemoryScope, val expiresAt: Long? = null
) {
    init {
        require(topic.matches(Regex("[a-z][a-z0-9_.-]{0,63}")))
        require(value.isNotBlank() && value.length <= 256 && value.none { it.isISOControl() })
        require(expiresAt == null || expiresAt > 0)
        if (origin is MemorySource.Writer && scope is MemoryScope.Chat)
            require(origin.conversation == scope.id)
    }
}

internal class Revision(val id: String, val number: Long, val createdAt: Long,
                        val confirmedAt: Long, val fact: Proposal) {
    init { require(id.isNotBlank() && number > 0 && createdAt > 0 && confirmedAt >= createdAt) }
}

// Keep plaintext out of equality, generated toString(), diagnostics and model preferences.
// Resolve authorization from the live vault on every read and again at final commit.
internal enum class SourceAccess { DENIED, THIS_CHAT, ALL_CHATS }
internal enum class Approval { CANCEL, SAVE_IN_THIS_CHAT, SAVE_ACROSS_CHATS }

internal object MemoryPolicy {
    fun eligible(fact: Proposal, chat: String, now: Long, access: SourceAccess): Boolean {
        if (chat.isBlank() || now <= 0 || access == SourceAccess.DENIED ||
            fact.expiresAt?.let { now >= it } == true) return false
        return when (val scope = fact.scope) {
            is MemoryScope.Chat -> scope.id == chat
            MemoryScope.AllChats -> access == SourceAccess.ALL_CHATS
        }
    }

    fun approved(fact: Proposal, action: Approval): Boolean = when (fact.scope) {
        is MemoryScope.Chat -> action == Approval.SAVE_IN_THIS_CHAT
        MemoryScope.AllChats -> action == Approval.SAVE_ACROSS_CHATS
    }

    // Only current heads may participate. A revoked or expired head never
    // resurrects an older revision. Ambiguity at the same priority fails closed.
    fun select(heads: List<Revision>, topic: String, chat: String, now: Long,
               access: (MemorySource) -> SourceAccess): Revision? {
        val allowed = heads.filter {
            it.fact.topic == topic && now >= it.confirmedAt &&
                eligible(it.fact, chat, now, access(it.fact.origin))
        }
        val local = allowed.filter { it.fact.scope is MemoryScope.Chat }
        return if (local.isEmpty()) allowed.singleOrNull() else local.singleOrNull()
    }
}

/** Dormant until the vault schema, approval UI and provenance links ship together.
 * Implementations bind one unlocked epoch. Revalidate the caller's ticket and
 * source at commit, and invalidate dependent replies before changing a head. */
internal interface MemoryLedger {
    fun confirm(proposal: Proposal, action: Approval, previous: Revision? = null): Revision
    fun current(topic: String): Revision?
    fun forget(expected: Revision)
    fun revoke(source: MemorySource)
}
