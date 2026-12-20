package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.JournalData
import com.nullxoid.android.edge.vault.Passage
import com.nullxoid.android.edge.vault.VaultMessage
import java.util.Locale

/** Literal lookups in Discuss. The caller supplies the current page and freshly authorized
 * passages. No database, model, other chats or remembered journal text are consulted here. */
internal object DiscussRecall {
    data class Answer(val text: String, val notice: String)

    private val access = Regex("""^(?:what is your name and |who are you and )?what can you (?:access|see|read)(?: here)?[?.!]*(?: use one sentence[.!]?)?$""")
    private val factual = Regex("""^(?:what|which|when|where|who|remind|recall|repeat|how many|how much)\b""")
    private val openEnded = Regex("""\b(?:should|could|would|recommend|advice|summarize|explain|why|imagine|suggest|compare|rewrite|plan|brainstorm)\b""")
    private val sentenceBreak = Regex("""(?<=[.!?])\s+|\n+""")
    private val onlyValue = Regex("""\b(?:reply|respond|answer|return)\s+(?:with\s+)?(?:only|just)\b""")
    private val assignment = Regex("""^(.{1,120}?)(?:\s+is\s+|\s*[:=]\s*)([\p{L}\p{N}][\p{L}\p{N}_-]{0,63})[.!]?$""", RegexOption.IGNORE_CASE)
    private val filler = setOf("write", "wrote", "reply", "respond", "only", "just", "please",
        "return", "answer", "which", "where", "who", "from", "this", "its", "tell", "more")

    private fun words(text: String) = JournalData.recallTerms(text) - filler
    private fun lower(text: String) = text.trim().lowercase(Locale.ROOT)

    fun chatOnly(question: String): Boolean {
        val q = lower(question)
        return access.matches(q) || (!JournalData.changesTopic(q) && ChatPrompts.asksAboutReply(q))
    }

    fun lookup(question: String, page: List<VaultMessage>, eligible: List<VaultMessage>,
               sources: List<Passage>): Answer? {
        val q = lower(question)
        if (JournalData.changesTopic(q)) return null
        if (access.matches(q)) return Answer(
            "I’m NullXoid, an offline assistant. I can use this chat and matching journal passages you allow. " +
                "I can’t browse your private entries, calendar, device or the internet.",
            "Edge access information.")
        val previous = page.getOrNull(page.lastIndex - 1)
        if (ChatPrompts.asksAboutReply(q)) {
            // Never jump over an unanswered question or re-publish a sourced reply without its grant.
            val prior = previous?.takeIf { it.role == "assistant" && it.sources.isEmpty() }
            val text = when {
                prior == null -> "I can’t verify that from an eligible previous reply in this chat."
                prior.body.length > 2048 -> "My previous reply is long. Please check the message directly above."
                else -> "My previous reply was “${prior.body}”"
            }
            return Answer(text, "Checked the previous reply in this chat.")
        }
        if (sources.isNotEmpty()) return journal(q, page, sources)
        if (!factual.containsMatchIn(q) || openEnded.containsMatchIn(q)) return null

        // Only the store can supply a standalone user row after a clean empty generation.
        // Keep it in chronological order, separate from the model's complete role pairs.
        val history = eligible.dropLast(1)
        val start = history.indexOfLast { it.role == "user" && JournalData.changesTopic(it.body) }
        val recent = history.drop(start.coerceAtLeast(0))
        val statements = recent.filter { it.role == "user" }.map { it.body }
        val last = recent.lastOrNull()
        val immediate = last?.role == "user" && last == previous && !last.body.trim().endsWith("?")
        val selected = ChatPrompts.writerQuote(statements, q, omitted = !immediate)
        val standalone = recent.indices.lastOrNull { i ->
            recent[i].role == "user" && recent[i].body.trim() == selected
        }
        val matchedEmpty = standalone != null && recent.getOrNull(standalone + 1)?.role != "assistant"
        val quote = when {
            immediate && (JournalData.isFollowUp(q) ||
                (selected != null && correction.containsMatchIn(lower(last.body)))) -> last.body
            matchedEmpty -> selected
            else -> null
        } ?: return null
        return if (quote.length <= 2048) Answer("You wrote “$quote”", "Quoted from your earlier message.") else null
    }

    private val correction = Regex("""^(?:correction|actually|i meant|sorry,? i meant)\b""")

    private fun journal(q: String, page: List<VaultMessage>, sources: List<Passage>): Answer? {
        val source = sources.singleOrNull() ?: return null
        if (!factual.containsMatchIn(q) || openEnded.containsMatchIn(q)) return null
        val sentences = source.text.split(sentenceBreak).map { it.trim() }.filter { it.isNotEmpty() }
        fun best(query: String): String? {
            val keys = words(query)
            val scores = sentences.map { it to words(it).intersect(keys).size }
            val score = scores.maxOfOrNull { it.second } ?: return null
            return scores.singleOrNull { it.second == score && score > 0 }?.first
        }
        // For "What material was it?" resolve the subject from the previous user
        // question, never from the generated answer. Stay inside the same checked passage.
        val previous = page.getOrNull(page.lastIndex - 1)
        val priorQuestion = page.getOrNull(page.lastIndex - 2)
        val sentence = best(q) ?: if (JournalData.isFollowUp(q) &&
            previous?.sources == listOf(source.id) && priorQuestion?.role == "user") {
            best(priorQuestion.body)
        } else null
        sentence ?: return null
        val value = if (onlyValue.containsMatchIn(q)) {
            assignment.matchEntire(sentence)?.takeIf { match ->
                words(match.groupValues[1]).intersect(words(q)).isNotEmpty()
            }?.groupValues?.get(2)
        } else null
        return Answer(value ?: "Your journal says “$sentence”", "Quoted directly from your shared entry.")
    }
}
