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
    private val label = Regex("""\b(?:marker|code|identifier)\b""")
    private val named = Regex("""\b(?:my|our)\b|\bthe\b.*\b(?:marker|code|identifier)(?:[?!.]|$|\s+in\b)""")
    private val cost = Regex("""\b(?:costs?|price|spend|spent|paid|pay|payment|expense)\b""")
    private val priceQuestion = Regex("""\b(?:costs?|price|payment|expense)\b|^how much (?:money |did |do |have |was )|^what did (?:i|we) (?:spend|pay)\b""")
    private val amount = Regex(
        """[$£€¥₹]\s*\d|\b(?:usd|eur|gbp|cad)\s*\d|""" +
        """\b\d+(?:[.,]\d+)?\s*(?:dollars?|cents?|pounds?|euros?|usd|eur|gbp|cad)\b|""" +
        """\b(?:paid|cost|price|spent)\s+(?:was\s+|is\s+)?\d+(?:[.,]\d+)?(?=\s+(?:on|for|to|building)\b|[.!]?$)""")
    private val clause = Regex(""";\s*|\s+(?:and|but|while)\s+(?:i |we )?""")
    private val expenseTerms = setOf("how", "much", "money", "amount", "building", "build", "there", "total", "does")
    private val completion = Regex("""^(?:did|have|has)\s+(?:i|we)\b""")
    private val tentative = Regex("""\b(?:maybe|might|could|should|considering|possibly|perhaps|planning to)\b""")
    private val generatedDetail = Regex("""^(?:who|where|when|how many)\b|\b(?:colou?r|date|time|location|size|weight|height|distance)\b""")
    private val material = Regex("""\b(?:made (?:of|from)|material|wood(?:en)?|cedar|maple|oak|walnut|pine|steel|stone|metal|brick|glass|concrete|plastic|iron|copper|bamboo)\b""")
    private val assignment = Regex("""^(.{1,120}?)(?:\s+is\s+(?:now\s+)?|\s*[:=]\s*)([\p{L}\p{N}][\p{L}\p{N}_-]{0,63})(?:\s+now)?[.!]?$""", RegexOption.IGNORE_CASE)
    private val filler = setOf("write", "wrote", "reply", "respond", "only", "just", "please",
        "return", "answer", "which", "where", "who", "from", "this", "its", "tell", "more",
        "my", "our", "we", "earlier", "give", "one", "word", "words", "told", "say", "said", "about")

    private fun words(text: String) = JournalData.recallTerms(text) - filler
    private fun lower(text: String) = text.trim().lowercase(Locale.ROOT)
    private fun labelRequest(q: String) = label.containsMatchIn(q) &&
        (onlyValue.containsMatchIn(q) || named.containsMatchIn(q))
    private fun missing() = Answer("I don’t know from the information available here.", "No verified answer found.")
    private fun assignmentValue(sentence: String, query: String): String? {
        val keys = words(query)
        val match = assignment.matchEntire(sentence) ?: return null
        return match.groupValues[2].takeIf { keys.isNotEmpty() && words(match.groupValues[1]).containsAll(keys) }
    }

    fun chatOnly(question: String): Boolean {
        val q = lower(question)
        return access.matches(q) || ChatPrompts.standaloneUpdate(q) || ChatPrompts.shortCorrection.matches(q) ||
            (!JournalData.changesTopic(q) && ChatPrompts.asksAboutReply(q))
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
        if (sources.isEmpty()) {
            ChatPrompts.acknowledgeWork(question)?.let { return Answer(it, "Restated your update.") }
            // The previous exchange must be the actual adjacent, eligible pair.
            // Never jump over a cancelled, cited, unrelated or revoked turn.
            val statement = page.getOrNull(page.lastIndex - 2)
            if (statement?.role == "user" && previous?.role == "assistant" && previous.sources.isEmpty() &&
                eligible.takeLast(3).map { it.body } == listOf(statement.body, previous.body, question)) {
                ChatPrompts.mentionedWood(q, statement.body)?.let {
                    return Answer(it, "Quoted from your earlier message.")
                }
            }
        }
        if (ChatPrompts.asksAboutReply(q)) {
            // Never jump over an unanswered question or re-publish a sourced reply without its grant.
            val prior = previous?.takeIf { it.role == "assistant" && it.sources.isEmpty() && it.memoryTopic == null }
            val text = when {
                prior == null -> "I can’t verify that from an eligible previous reply in this chat."
                prior.body.length > 2048 -> "My previous reply is long. Please check the message directly above."
                else -> "My previous reply was “${prior.body}”"
            }
            return Answer(text, "Checked the previous reply in this chat.")
        }
        ChatFacts.answer(q, eligible, sources)?.let { return it }
        if (sources.isNotEmpty()) return journal(q, page, sources)
        if ((!factual.containsMatchIn(q) && !ChatPrompts.requestsFact(q)) || openEnded.containsMatchIn(q)) return null

        // Only the store can supply a standalone user row after a clean empty generation.
        // Keep it in chronological order, separate from the model's complete role pairs.
        val history = eligible.dropLast(1)
        ChatPrompts.priorWork(question, history.filter { it.role == "user" }.map { it.body })?.let {
            return Answer("You wrote “$it”", "Quoted from your earlier message.")
        }
        val start = history.indexOfLast { it.role == "user" && JournalData.changesTopic(it.body) }
        val recent = if (ChatPrompts.asksAboutWriter(q)) history else history.drop(start.coerceAtLeast(0))
        val statements = recent.filter { it.role == "user" }.map { it.body }
        val last = recent.lastOrNull()
        val immediate = last?.role == "user" && last == previous && ChatPrompts.isStatement(last.body)
        val selected = ChatPrompts.writerQuote(statements, q, omitted = !immediate)
        // Never echo a question's label as its value or reveal that an unshared entry exists.
        // A fact supplied in this chat is still usable without a journal grant.
        val value = selected?.let { assignmentValue(it, q) }
        if (labelRequest(q) && value == null) return missing()
        val standalone = recent.indices.lastOrNull { i ->
            recent[i].role == "user" && recent[i].body.trim() == selected
        }
        val matchedEmpty = standalone != null && recent.getOrNull(standalone + 1)?.role != "assistant"
        val quote = when {
            value != null && (labelRequest(q) || ChatPrompts.asksAboutWriter(q) || ChatPrompts.requestsFact(q)) -> selected
            immediate && (JournalData.isFollowUp(q) ||
                (selected != null && correction.containsMatchIn(lower(last.body)))) -> last.body
            matchedEmpty -> selected
            else -> null
        } ?: return null
        if (quote.length > 2048) return null
        val short = onlyValue.containsMatchIn(q) || "in one word" in q
        return Answer(if (short && value != null) value else "You wrote “$quote”", "Quoted from your earlier message.")
    }

    private val correction = Regex("""^(?:correction|actually|i meant|sorry,? i meant)\b""")

    private fun journal(q: String, page: List<VaultMessage>, sources: List<Passage>): Answer? {
        val source = sources.singleOrNull() ?: return null
        if (openEnded.containsMatchIn(q)) return null
        val sentences = source.text.split(sentenceBreak).map { it.trim() }.filter { it.isNotEmpty() }
        if (completion.containsMatchIn(q)) {
            val subject = words(q) - setOf("already", "have", "has", "yet")
            val line = sentences.singleOrNull { subject.isNotEmpty() && words(it).containsAll(subject) } ?: return null
            if (!tentative.containsMatchIn(lower(line))) return null
            return Answer("Your journal says “$line” That doesn’t confirm it was done.", "Checked your shared entry.")
        }
        if (!factual.containsMatchIn(q)) return null
        if (generatedDetail.containsMatchIn(q)) return null
        val followUp = JournalData.isFollowUp(q)
        val priorQuery = if (followUp && page.getOrNull(page.lastIndex - 1)?.sources == listOf(source.id)) {
            page.getOrNull(page.lastIndex - 2)?.takeIf { it.role == "user" }?.body
        } else null
        if (priceQuestion.containsMatchIn(q) && cost.containsMatchIn(q)) {
            // Require monetary evidence and the requested subject together. A year,
            // duration, marker number or a price for something else is insufficient.
            val subject = words(cost.replace(q, " ")) - expenseTerms
            val priorTerms = priorQuery?.let(::words).orEmpty()
            val prices = sentences.filter { line ->
                clause.split(lower(line)).any { part ->
                    val terms = words(part)
                    amount.containsMatchIn(part) && terms.containsAll(subject) &&
                        (subject.isNotEmpty() || !followUp || terms.any { it in priorTerms })
                }
            }
            if (prices.isEmpty()) return missing()
            return prices.singleOrNull()?.let { quoted(it) }
        }
        if (labelRequest(q)) {
            val matches = sentences.mapNotNull { line -> assignmentValue(line, q)?.let { line to it } }
            val (sentence, value) = matches.singleOrNull() ?: return missing()
            return quoted(sentence, if (onlyValue.containsMatchIn(q)) value else null)
        }
        fun best(query: String): String? {
            val keys = words(query)
            if (keys.isEmpty()) return null
            return sentences.singleOrNull { words(it).containsAll(keys) }
        }
        // For "What material was it?" resolve the subject from the previous user
        // question, never from the generated answer. Stay inside the same checked passage.
        val sentence = best(q) ?: if (priorQuery != null && words(q) == setOf("material")) {
            best(priorQuery)?.takeIf { material.containsMatchIn(lower(it)) }
        } else null
        sentence ?: return null
        return quoted(sentence, if (onlyValue.containsMatchIn(q)) assignmentValue(sentence, q) else null)
    }

    private fun quoted(sentence: String, value: String? = null) =
        Answer(value ?: "Your journal says “$sentence”", "Quoted directly from your shared entry.")
}
