package com.nullxoid.android.edge

import com.nullxoid.android.edge.PrivatePrompt.Mode
import com.nullxoid.android.edge.vault.JournalData
import java.util.Locale

/** Uses eligible chat text only. Never looks up a journal or calendar item. */
internal object ChatPrompts {
    private val writer = Regex("""\b(?:i|we)\s+(?:(?:just|previously|earlier|already)\s+)?(?:say|said|mention(?:ed)?|tell|told|wrote|write|describe[d]?|share[d]?|ask(?:ed)?|call(?:ed)?|use[d]?|pick(?:ed)?|choose|chose|decide[d]?|want(?:ed)?)\b""")
    private val recall = Regex("""\b(?:what|when|which|where|who|how|remind|recall|remember|repeat)\b""")
    private val askingAboutReply = Regex("""\b(?:your (?:previous |last |earlier )?(?:answer|reply|suggestion)|you (?:answered|replied|wrote|said|suggested|told|recommended|mentioned)|did you (?:just |previously |earlier )?(?:answer|reply|write|say|suggest|tell|recommend|mention))\b""")
    private val personal = Regex("""^(?:what|when|where|which|who|how (?:old|many|much))\b.*\b(?:my|our)\b""")
    private val reference = Regex("""\b(?:it|that|those|they|them|its|this)\b""")
    private val shortStatement = Regex("""^[^.!?\n]{1,64}[.!]?$""")
    private val organize = Regex("""[.!?]\s+(?:please\s+)?(?:categorize|group|classify|organize|separate|outline|extract)\b""", RegexOption.IGNORE_CASE)
    private val priorReference = Regex("""\b(previous|earlier|history|above|your|last reply|conversation|chat)\b""")
    private val word = Regex("""[\p{L}\p{N}]+""")
    private val common = setOf("earlier", "said", "mention", "mentioned", "what", "where", "when",
        "which", "just", "that", "tell", "told", "wrote", "this", "about", "from", "with", "your", "have", "please")
    private fun terms(text: String) = word.findAll(text.lowercase(Locale.ROOT)).map { it.value }
        .filter { it.length > 3 && it !in common }.toSet()

    internal fun asksAboutReply(query: String): Boolean =
        recall.containsMatchIn(query) && askingAboutReply.containsMatchIn(query)

    internal fun writerQuote(statements: List<String>, query: String, omitted: Boolean): String? {
        if (!recall.containsMatchIn(query) || askingAboutReply.containsMatchIn(query)) return null
        val explicit = writer.containsMatchIn(query)
        val keys = terms(query)
        val candidates = statements.asReversed().map { it.trim() }
        // Prefer the latest matching statement, never promote an assistant guess to a fact.
        val match = candidates.firstOrNull { prior ->
            !prior.endsWith("?") && terms(prior).any { it in keys }
        }
        val text = match ?: candidates.firstOrNull()?.takeIf {
            !omitted && !JournalData.changesTopic(it) && (explicit || (reference.containsMatchIn(query) && !it.endsWith("?")))
        } ?: return null
        if (PrivatePrompt.bytes(text) > 480) return null // Keep long exchanges in the normal token budget.
        return text
    }

    private fun escape(text: String) = text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
            .replace("\r", "\\r").replace("<", "\\u003c")

    fun prepare(context: PrivatePrompt): PrivatePrompt {
        if (context.mode != Mode.CHAT) return context
        val q = context.question
        val lower = q.trim().lowercase(Locale.ROOT)
        fun focused(mode: Mode, body: String, instruction: String = ""): PrivatePrompt {
            if (PrivatePrompt.bytes(body) > PrivatePrompt.MAX_QUESTION_BYTES) return context
            return PrivatePrompt(instruction, emptyList(), body, context.omittedHistory || context.history.isNotEmpty(),
                context.synthetic, mode)
        }
        if (JournalData.changesTopic(q)) return focused(Mode.TOPIC, "Question: $q\nAnswer:")

        val boundary = context.history.indexOfLast { JournalData.changesTopic(it.user()) }
        val recent = context.history.drop(boundary.coerceAtLeast(0))
        val lastReply = recent.lastOrNull()?.model()
        if (!context.omittedHistory && lastReply != null && PrivatePrompt.bytes(lastReply) <= 480 &&
            recall.containsMatchIn(lower) && askingAboutReply.containsMatchIn(lower)) {
            return focused(Mode.ASSISTANT, "Text: ${escape(lastReply)}\nQuestion: $q\nAnswer:")
        }
        val candidates = if (writer.containsMatchIn(lower)) context.history else recent
        val quote = writerQuote(candidates.map { it.user() }, lower, context.omittedHistory)
        if (quote != null) {
            if (shortStatement.matches(quote) && quote.count { it == ' ' } < 5)
                return focused(Mode.WRITER, "Text: ${escape(quote)}\nQuestion: $q\nAnswer:")
            return focused(Mode.WRITER, "Earlier I wrote: \"${escape(quote)}\"\nQuestion: $q", PrivatePrompt.IDENTITY)
        }
        if (personal.containsMatchIn(lower)) {
            val body = "Question: $q\nAnswer:"
            if (PrivatePrompt.bytes(body) <= PrivatePrompt.MAX_QUESTION_BYTES) {
                return PrivatePrompt("Answer using only the supplied text. Say \"I don't know\" if the answer is missing.",
                    recent, body, boundary > 0 || context.omittedHistory, context.synthetic, Mode.PERSONAL)
            }
        }

        // Separate an embedded text from its trailing instruction so the models do not list the instruction as a fact.
        val directive = organize.find(q)
        if (directive != null && directive.range.first >= 24 &&
            !priorReference.containsMatchIn(lower)) {
            val start = directive.range.first + 1
            val task = q.substring(start).trimStart()
            val text = q.substring(0, start)
            return focused(Mode.EXTRACT, "Task: $task\nText: $text\nAnswer in short bullet points:")
        }
        return if (boundary <= 0) context else PrivatePrompt(context.instruction, recent, q, true, context.synthetic)
    }
}
