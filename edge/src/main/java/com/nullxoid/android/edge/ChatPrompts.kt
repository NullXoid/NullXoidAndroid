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
    private val update = Regex("""^(?:(?:actually|correction)[:,]?\s+)?(?:i (?:restored|made|built|finished|completed|repaired|bought|painted|planted|play|enjoy|prefer|like)|my [\p{L} -]{1,48} is)\s+[\p{L}\p{N}][\p{L}\p{N} '’-]{0,80}[.!]?$""")
    private val needsContext = Regex("""\b(?:it|that|those|these|this|they|them|its|their|there|then|too|also|again|instead|same|earlier|other|another|you|your|above|before|and|but|or)\b""")
    private val toolRequest = Regex("""^(?:please )?(?:name|suggest|give me) (?:a|one) tool for (?:that|this|the) (?:job|task|project) in one word[.!?]?$""")
    private val workQuestion = Regex("""(?i)^(?:what|which item) did i (just )?(restore|paint|repair|build)[?.!]*(?: reply in a few words[.!]?)?$""")
    private val work = Regex("""(?i)^i (?:restored|made|built|repaired|painted|planted|finished|completed) .+""")
    private val personalReference = Regex("""(?i)\b(?:my|me|mine|our|us|ours|myself|we|i)\b""")
    private val wood = Regex("""(?i)\b(?:walnut|oak|maple|cedar|ash|pine|birch|teak|elm|cherry|mahogany|spruce|beech|hickory|rosewood|redwood|poplar)\b""")
    private val woodQuestion = Regex("""(?i)^(?:what|which) (?:type of |kind of )?wood did i (?:use|mention)[?.!]*$""")
    private val woodObject = Regex("""(?i)^(?:wood|wooden|desk|table|box|frame|stool|chest|bench|tray|cabinet|chair|shelf|door|bridge|board|plank|floor|furniture)\b""")
    private val qualified = Regex("""(?i)\b(?:not|without|no|never|fake|imitation|colored|colour|color|stain|finish|paint|veneer|maybe)\b""")
    private val locator = Regex("""\b(?:marker|identifier|code)\b""")
    // A self-contained update is not an invitation to continue the last question.
    // Keep requests, follow-ups and multi-clause writing on the normal history path.
    internal fun standaloneUpdate(query: String): Boolean {
        val line = query.trim().lowercase(Locale.ROOT)
        return line.length <= 140 && update.matches(line) && !needsContext.containsMatchIn(line)
    }

    internal fun workUpdate(text: String) = standaloneUpdate(text) && work.matches(text.trim())

    fun priorWork(question: String, writers: List<String>): String? {
        val ask = workQuestion.matchEntire(question.trim()) ?: return null
        val prefix = when (ask.groupValues[2].lowercase(Locale.ROOT)) {
            "restore" -> "I restored "
            "build" -> "I built "
            "repair" -> "I repaired "
            else -> "I painted "
        }
        val candidates = writers.asReversed().asSequence()
            .takeWhile { ask.groupValues[1].isEmpty() || !JournalData.changesTopic(it) }
        val last = candidates.firstOrNull { it.trimStart().startsWith(prefix, true) } ?: return null
        return last.takeIf { workUpdate(it) && !qualified.containsMatchIn(it) }
    }

    // Only change the grammatical subject when the rest can be kept verbatim.
    fun acknowledgeWork(text: String): String? {
        if (!workUpdate(text)) return null
        val predicate = text.trim().drop(2)
        if (personalReference.containsMatchIn(predicate)) return null
        return "You " + predicate.trimEnd('.', '!') + "."
    }

    fun mentionedWood(query: String, previousStatement: String): String? {
        if (!woodQuestion.matches(query) || !workUpdate(previousStatement)) return null
        if (qualified.containsMatchIn(previousStatement)) return null
        val match = wood.findAll(previousStatement).singleOrNull() ?: return null
        val noun = previousStatement.substring(match.range.last + 1).trimStart()
        return match.value.takeIf { woodObject.containsMatchIn(noun) }
    }
    private val organize = Regex("""[.!?]\s+(?:please\s+)?(?:categorize|group|classify|organize|separate|outline|extract)\b""", RegexOption.IGNORE_CASE)
    private val priorReference = Regex("""\b(previous|earlier|history|above|your|last reply|conversation|chat)\b""")
    private val word = Regex("""[\p{L}\p{N}]+""")
    private val request = Regex(
        """^(?:(?:please|kindly)[,\s]+)?(?:what|when|which|whose|where|who|why|how|is|are|was|were|do|does|did|""" +
        """can|could|would|will|should|give|show|tell|return|name|list|say|answer|respond|reply|repeat|recall|""" +
        """remind|remember|guess|explain|describe|summarize|suggest|write|rewrite|use|find|check|read|quote|""" +
        """extract|print|provide|state|restate|share|format|translate|display)\b(?!\s*[:=])""")
    internal val shortCorrection = Regex("""^(?:actually|correction|i meant|sorry,? i meant)[:,]?\s+([\p{L}\p{N}_-]{1,64})[.!]?$""", RegexOption.IGNORE_CASE)
    private val directRequest = Regex("""^(?:please\s+)?(?:tell|give|show|repeat|recall|remind|return)\s+(?:(?:me|us)\s+)?(?:my\b|our\b|.*\bi (?:told|mentioned|said|wrote)\b)""")
    private val common = setOf("earlier", "said", "mention", "mentioned", "what", "where", "when",
        "which", "just", "that", "tell", "told", "wrote", "this", "about", "from", "with", "your", "have", "please",
        "give", "show", "word", "words", "only", "reply", "answer", "repeat", "previously", "again")
    private fun terms(text: String) = word.findAll(text.lowercase(Locale.ROOT)).map { it.value }
        .filter { it.length > 3 && it !in common }.toSet()

    internal fun asksAboutReply(query: String): Boolean =
        recall.containsMatchIn(query) && askingAboutReply.containsMatchIn(query)

    // A request can end in a period. Apply the same filter to matched, fallback
    // and clean-empty turns so an instruction cannot become the writer's fact.
    internal fun isStatement(text: String): Boolean {
        val line = text.trim().lowercase(Locale.ROOT)
        return line.isNotEmpty() && !line.endsWith('?') && !JournalData.changesTopic(line) &&
            !request.containsMatchIn(line)
    }

    internal fun asksAboutWriter(query: String) = writer.containsMatchIn(query)

    internal fun requestsFact(query: String) = directRequest.containsMatchIn(query)

    internal fun writerQuote(statements: List<String>, question: String, omitted: Boolean): String? {
        val query = question.trim().lowercase(Locale.ROOT)
        if ((!recall.containsMatchIn(query) && !directRequest.containsMatchIn(query)) ||
            askingAboutReply.containsMatchIn(query)) return null
        val explicit = asksAboutWriter(query)
        val keys = terms(query)
        // Prefer subject coverage, then recency. "Band name" shouldn't
        // displace "stage name" solely because the word "name" overlaps.
        var best = 0
        var index = -1
        for (i in statements.indices.reversed()) {
            val prior = statements[i]
            if (!isStatement(prior)) continue
            val score = terms(prior).count { it in keys }
            if (score > best) {
                best = score
                index = i
                if (best == keys.size) break
            }
        }
        if (index < 0) {
            if (omitted || (!explicit && !reference.containsMatchIn(query))) return null
            index = statements.lastIndex
            if (index < 0 || !isStatement(statements[index])) return null
        }
        // A short correction belongs only to the immediately preceding fact.
        while (index < statements.lastIndex &&
            shortCorrection.matches(statements[index + 1].trim().lowercase(Locale.ROOT))) index++
        val text = statements[index].trim()
        if (PrivatePrompt.bytes(text) > 480) return null // Keep long exchanges in the normal token budget.
        return text
    }

    private fun escape(text: String) = text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
            .replace("\r", "\\r").replace("<", "\\u003c")

    fun currentHistory(context: PrivatePrompt): PrivatePrompt {
        val filtered = ChatFacts.withoutSuperseded(context.history)
        if (filtered.size == context.history.size) return context
        return PrivatePrompt(context.instruction, filtered, context.question, true, context.synthetic, context.mode)
    }

    // Pick whole, eligible exchanges BEFORE tokenization. A standalone locator
    // needs the authorized passage and question, not a transcript of unrelated guesses.
    fun journal(context: PrivatePrompt, quotes: String): PrivatePrompt {
        val query = context.question.trim().lowercase(Locale.ROOT)
        val follow = JournalData.isFollowUp(query) || priorReference.containsMatchIn(query)
        val pairs = context.history
        val keep = if (locator.containsMatchIn(query) && !follow && !asksAboutWriter(query) &&
            !Regex("""\b(my|our|compare)\b""").containsMatchIn(query)) emptyList() else {
            val keys = terms(query)
            val start = if (asksAboutWriter(query)) 0 else
                pairs.indexOfLast { JournalData.changesTopic(it.user()) }.coerceAtLeast(0)
            val matches = pairs.indices.reversed().asSequence().takeWhile { it >= start }
                .filter { i -> (follow && i == pairs.lastIndex) ||
                    (isStatement(pairs[i].user()) && terms(pairs[i].user()).any { it in keys }) }
                .take(3).toList().asReversed()
            matches.map { pairs[it] }
        }
        return PrivatePrompt(context.instruction, keep, context.question,
            context.omittedHistory || keep.size < pairs.size, context.synthetic, context.mode).withEvidence(quotes)
    }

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
        if (standaloneUpdate(q)) return focused(Mode.UPDATE, q,
            "You are NullXoid. Restate only the writer's update in one short sentence starting with You or Your. " +
                "Keep the names, numbers and details exact. No introduction, guesses, consequences or questions.")

        val boundary = context.history.indexOfLast { JournalData.changesTopic(it.user()) }
        val recent = context.history.drop(boundary.coerceAtLeast(0))
        priorWork(q, context.history.map { it.user() })?.let {
            return focused(Mode.WRITER, "Statement: ${escape(it)}\nQuestion: $q\nName the item in the statement:")
        }
        if (toolRequest.matches(lower)) {
            val task = recent.lastOrNull()?.let { last ->
                priorWork(last.user(), context.history.dropLast(1).map { it.user() })
            } ?: recent.asReversed().firstOrNull { isStatement(it.user()) }?.user()
            if (task != null && workUpdate(task)) return focused(Mode.WRITER,
                "Work: ${escape(task)}\nQuestion: $q\nTool:",
                "Name one physical tool suitable for this work. Answer with one concrete noun. Exclude actions and processes.")
        }
        val lastReply = recent.lastOrNull()?.model()
        if (!context.omittedHistory && lastReply != null && PrivatePrompt.bytes(lastReply) <= 480 &&
            recall.containsMatchIn(lower) && askingAboutReply.containsMatchIn(lower)) {
            return focused(Mode.ASSISTANT, "Text: ${escape(lastReply)}\nQuestion: $q\nAnswer:")
        }
        val candidates = if (asksAboutWriter(lower)) context.history else recent
        val quote = writerQuote(candidates.map { it.user() }, lower, context.omittedHistory)
        if (quote != null) {
            val subject = ChatFacts.statedSubject(quote)
            // With one assignment in hand, asking the model to search an absent
            // transcript again can produce a denial or a guessed number.
            // Only recast exact, unqualified requests about that same assignment.
            if (subject != null && lower.removeSuffix("?") == "what $subject did i tell you earlier") {
                return focused(Mode.WRITER, "Earlier I wrote: \"${escape(quote)}\"\nQuestion: What is my $subject?",
                    PrivatePrompt.IDENTITY)
            }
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
