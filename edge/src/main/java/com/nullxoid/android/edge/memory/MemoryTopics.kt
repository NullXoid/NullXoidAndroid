package com.nullxoid.android.edge.memory

import java.util.Locale

internal enum class Category(val label: String) {
    IDENTITY("Identity"), PREFERENCES("Preferences"), PROJECTS("Projects"),
    GOALS("Goals"), RELATIONSHIPS("Relationships"), DECISIONS("Decisions")
}

// No fact or source text in generated toString methods or saved navigation arguments.
internal class WriterRef(val chat: String, val sequence: Long)
internal class MemoryItem(val revision: Revision, val category: Category, val chatNumber: Long?, val sourceNumber: Long?)
internal class MemorySnapshot(
    val enabled: Boolean, val generation: Long, val chat: String, val number: Long,
    val items: List<MemoryItem>, val nextExpiry: Long?, val sourceText: String? = null
) {
    val heads = items.distinctBy { it.revision.id }
    fun collision(proposal: Proposal, previous: Revision?) = heads.any {
        it.revision.id != previous?.id && it.revision.fact.topic == proposal.topic &&
            it.revision.fact.scope.key() == proposal.scope.key()
    }
}

internal fun MemoryScope.key() = (this as? MemoryScope.Chat)?.id
internal sealed interface MemoryChange {
    class Switch(val enabled: Boolean) : MemoryChange
    class Forget(val expected: Revision) : MemoryChange
    class Save(val reviewed: Proposal, val category: Category, val action: Approval, val previous: Revision?) : MemoryChange
}

internal class MemoryUse(val revision: Revision, val generation: Long)
internal class MemoryMatch(val topic: String, val direct: Boolean)

internal object MemoryTopics {
    private val words = Regex("[a-z0-9]+")
    private val assignment = Regex("""(?i)^(?:(?:actually|correction)[:,]?\s+)?my ([a-z][a-z0-9 -]{0,62}?) is (?:now )?(.+?)(?: now)?[.!]?$""")
    private val reserved = setOf("it", "this", "that", "me", "my", "you", "i", "the", "memory", "journal")
    private fun normalize(s: String) = s.lowercase(Locale.ROOT)
        .replace("favourite", "favorite").replace("colour", "color").replace('’', '\'')
    fun key(label: String): String? {
        val text = normalize(label.trim()).removePrefix("my ")
        if (!text.matches(Regex("[a-z][a-z0-9 _-]{0,63}"))) return null
        return words.findAll(text).joinToString("_") { it.value }.takeUnless { it in reserved }
    }
    fun label(key: String) = key.replace('_', ' ')
    fun suggestion(text: String): Pair<String, String>? {
        val line = text.trim()
        val match = assignment.matchEntire(line) ?: return null
        val topic = key(match.groupValues[1]) ?: return null
        val value = match.groupValues[2].trim()
        if (value.length !in 1..256 || value.endsWith('?') || value.any { it.isISOControl() }) return null
        return topic to value
    }

    private val avoid = Regex("""\b(journal|diary|entry|calendar|yesterday|earlier|previous|previously|original|originally|formerly|used to|last time|told you|did i|change topic|forget|delete|ignore|instead|don't|do not|never|without)\b""")
    private val advice = Regex("""^(?:please )?(?:help|plan|suggest|recommend|brainstorm|write|draft|outline|organize|use|how can i|how should i|what can i|what should i|give me)\b""")

    /** Match a named topic only. Never expand general chat, source questions or bulk requests. */
    fun match(text: String, topics: Collection<String>): MemoryMatch? {
        if (text.length > 360) return null
        val q = normalize(text.trim()).trimEnd('?', '.', '!').replace(Regex("\\s+"), " ")
        if (avoid.containsMatchIn(q)) return null
        val targets = topics.distinct().mapNotNull { topic ->
            val name = label(topic)
            val subject = Regex.escape(name)
            val direct = Regex("""^(?:(?:what is|what's|who is|who's|tell me|remind me of) my (?:current |saved )?|what do you remember about (?:my )?|recall (?:my )?)$subject(?: now| currently)?$""").matches(q) ||
                topic == "preferred_name" && q in setOf("what is my name", "what's my name", "what should you call me")
            val reference = Regex("""\bmy (?:saved )?$subject\b""").containsMatchIn(q)
            if (direct || (reference && advice.containsMatchIn(q))) MemoryMatch(topic, direct) else null
        }
        return targets.singleOrNull()
    }

    /** Newer explicit assignments in this conversation always suppress the saved value. */
    fun local(topic: String, writers: List<String>): String? {
        val i = writers.indexOfLast { suggestion(it)?.first == topic }
        if (i < 0) return null
        var value = checkNotNull(suggestion(writers[i])).second
        for (next in writers.drop(i + 1)) {
            val corrected = Regex("""(?i)^(?:actually|correction|i meant)[:,]?\s+([\p{L}\p{N}_-]{1,64})[.!]?$""")
                .matchEntire(next.trim()) ?: break
            value = corrected.groupValues[1]
        }
        return value
    }
}
