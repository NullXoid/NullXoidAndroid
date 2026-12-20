package com.nullxoid.android.edge.memory

import org.junit.Assert.*
import org.junit.Test

class MemoryPolicyTest {
    private val alice = MemoryScope.Chat("chat-a")
    private val local = Proposal("color", "purple", MemorySource.Writer(alice.id, 11), alice, 120)
    private val shared = Proposal("color", "blue", MemorySource.Journal("journal-a", 12), MemoryScope.AllChats)
    private fun head(fact: Proposal, id: String = "memory") = Revision(id, 1, 50, 50, fact)

    @Test fun approvalMustMatchExactScope() {
        assertFalse(MemoryPolicy.approved(local, Approval.CANCEL))
        assertFalse(MemoryPolicy.approved(shared, Approval.CANCEL))
        assertFalse(MemoryPolicy.approved(local, Approval.SAVE_ACROSS_CHATS))
        assertFalse(MemoryPolicy.approved(shared, Approval.SAVE_IN_THIS_CHAT))
        assertTrue(MemoryPolicy.approved(local, Approval.SAVE_IN_THIS_CHAT))
        assertTrue(MemoryPolicy.approved(shared, Approval.SAVE_ACROSS_CHATS))
        assertThrows(IllegalArgumentException::class.java) {
            Proposal("color", "red", MemorySource.Writer("another-chat", 2), alice)
        }
    }

    @Test fun sourcePermissionAndExpirationAreRequiredEveryTime() {
        val active = head(local)
        fun selected(chat: String, time: Long, access: SourceAccess) =
            MemoryPolicy.select(listOf(active), "color", chat, time) { access }
        assertNull(selected("chat-a", 51, SourceAccess.DENIED))
        assertNull(selected("chat-b", 51, SourceAccess.ALL_CHATS))
        assertNull(selected("chat-a", 49, SourceAccess.ALL_CHATS))
        assertSame(active, selected("chat-a", 119, SourceAccess.THIS_CHAT))
        assertNull(selected("chat-a", 120, SourceAccess.ALL_CHATS))
        assertNull(selected("chat-a", 121, SourceAccess.ALL_CHATS))
        assertFalse(MemoryPolicy.eligible(shared, "chat-a", 51, SourceAccess.THIS_CHAT))
        assertFalse(MemoryPolicy.eligible(shared, "", 51, SourceAccess.ALL_CHATS))
    }

    @Test fun narrowerScopeWinsAndEqualPriorityConflictsFailClosed() {
        val entries = listOf(head(local), head(shared, "global"))
        fun get(inChat: String, heads: List<Revision> = entries) =
            MemoryPolicy.select(heads, "color", inChat, 100) { SourceAccess.ALL_CHATS }?.fact?.value
        assertEquals("purple", get("chat-a"))
        assertEquals("blue", get("chat-b"))
        assertNull(get("chat-b", entries + head(shared, "ambiguous")))
        assertNull(MemoryPolicy.select(entries, "unrelated", "chat-a", 100) { SourceAccess.ALL_CHATS })
        assertNull(MemoryPolicy.select(entries, "color", "chat-a", 100) { SourceAccess.DENIED })
    }

    @Test fun contentIsBoundedAndNotDumpedByDefault() {
        assertThrows(IllegalArgumentException::class.java) { Proposal("color", "a".repeat(257), MemorySource.Manual, alice) }
        assertThrows(IllegalArgumentException::class.java) { Proposal("bad key", "one", MemorySource.Manual, alice) }
        assertThrows(IllegalArgumentException::class.java) { Proposal("color", "a\nb", MemorySource.Manual, alice) }
        assertFalse(local.toString().contains("purple"))
        assertFalse(head(local).toString().contains("purple"))
        assertFalse(shared.origin.toString().contains("journal-a"))
    }
}
