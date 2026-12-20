package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.JournalData
import com.nullxoid.android.edge.vault.Passage
import com.nullxoid.android.edge.vault.VaultMessage
import java.util.Locale

/** Resolve narrow, explicit assignments only. No cache, inference from replies or journal writes. */
internal object ChatFacts {
    private const val subject = """(favou?rite [\p{L}-]+|stage name|preferred name|room number|project code)"""
    private val statement = Regex("""(?i)^(?:(?:actually|correction|i meant)[:,]?\s+)?my $subject is (?:now )?([\p{L}\p{N}_-]{1,64})(?: now)?[.!]?$""")
    private val current = Regex("""(?i)^(?:what(?: is|['’]s)|which is|tell me) my (?:current )?$subject(?: now| currently)?[?!.]*(?: (?:in one word|reply with only the value)[.!]?)?$""")
    private val historical = Regex("""(?i)^what (?:is|was) my $subject (?:in|according to) my journal[?!.]*$""")
    private val breaks = Regex("""(?<=[.!?])\s+|\n+""")
    private val invalid = setOf("unknown", "unsure", "not", "maybe", "none", "it", "that", "now", "undecided")
    private fun normalize(text: String) = text.lowercase(Locale.ROOT)
        .replace("favourite ", "favorite ").replace("colour", "color")
    private fun key(m: MatchResult) = normalize(m.groupValues[1])
    private fun parse(text: String) = if (text.length <= 160) statement.matchEntire(text.trim()) else null
    private fun value(m: MatchResult) = m.groupValues[2].takeUnless { it.lowercase(Locale.ROOT) in invalid }

    fun answer(query: String, eligible: List<VaultMessage>, refs: List<Passage>): DiscussRecall.Answer? {
        val past = historical.matchEntire(query)
        val topic = key(past ?: current.matchEntire(query) ?: return null)
        val authorized = refs.flatMap { it.text.split(breaks) }.mapNotNull(::parse)
            .filter { key(it) == topic }.mapNotNull(::value).distinctBy { it.lowercase(Locale.ROOT) }
        val old = authorized.singleOrNull()
        fun unknown() = DiscussRecall.Answer("I don’t know from the information available here.", "No verified answer found.")
        if (past != null) return if (old == null) unknown() else
            DiscussRecall.Answer("Your shared journal records “$old”.", "Checked your shared entry.")

        val recent = eligible.dropLast(1).asReversed().asSequence().filter { it.role == "user" }
            .takeWhile { !JournalData.changesTopic(it.body) }.map { it.body.trim() }.toList()
        val index = recent.indexOfFirst { text -> parse(text)?.let { key(it) == topic } == true }
        val last = recent.getOrNull(index)?.let(::parse)
        if (last == null && old != null)
            return DiscussRecall.Answer(old, "Checked your shared entry.")
        if (last == null && authorized.size > 1) return unknown()
        // Preserve the normal writer-quote and clean-empty paths for non-conflicting requests.
        if (refs.isEmpty() && !topic.startsWith("favorite ")) return null
        if (last == null) return if (topic.startsWith("favorite ")) unknown() else null
        // Only an adjacent writer correction inherits a subject. Ignore generated guesses.
        val corrected = recent.take(index).asReversed().map { ChatPrompts.shortCorrection.matchEntire(it) }
            .takeWhile { it != null }.lastOrNull()?.groupValues?.get(1)
        val now = (corrected ?: value(last))?.takeUnless { it.lowercase(Locale.ROOT) in invalid }
            ?: return unknown()
        if (old == null || old.equals(now, true) || "one word" in query || "only the value" in query)
            return DiscussRecall.Answer(now, "Checked your earlier message.")
        return DiscussRecall.Answer("$now. Your shared journal says “$old”, but you said “$now” in this chat.",
            "Used your chat update and checked the shared entry.")
    }

    // Exclude superseded pairs and subsequent answers about the stale value from generation.
    // Keep the transcript intact. Never replace a writer fact with an assistant guess.
    fun withoutSuperseded(history: List<PrivatePrompt.Pair>): List<PrivatePrompt.Pair> {
        val newer = mutableSetOf<String>()
        return history.asReversed().filter { pair ->
            val text = pair.user().trim()
            val assigned = parse(text)
            when {
                assigned != null -> newer.add(key(assigned))
                newer.isEmpty() || JournalData.changesTopic(text) -> true
                else -> normalize(text).let { normalized -> newer.none { it in normalized } }
            }
        }.asReversed()
    }
}
