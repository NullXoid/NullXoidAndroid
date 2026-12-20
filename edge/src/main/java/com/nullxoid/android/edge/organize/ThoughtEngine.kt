package com.nullxoid.android.edge.organize

internal class Reply(val text: String, val clipped: Boolean = false, val tooLarge: Boolean = false,
                     val attempts: Int = 1)

/** All intermediate state belongs to a cancellable run. Never commit a prefix. */
internal object ThoughtEngine {
    const val MAX_CALLS = 256
    suspend fun organize(input: Reading, model: Boolean, progress: (Int,Int) -> Unit,
                         classify: suspend (List<String>) -> Reply): Change.Stage {
        val pending = ArrayDeque(Ranges.plan(input))
        val cards = mutableListOf<Card>()
        var calls = 0
        var batchLimit = 6
        while (pending.isNotEmpty()) {
            progress(cards.size,cards.size+pending.size)
            val spans = mutableListOf<Span>()
            var length = 0
            while (pending.isNotEmpty() && spans.size<batchLimit) {
                val s = pending.first()
                val nextLength = length + (s.end-s.start)
                if (nextLength>400 && spans.isNotEmpty()) break
                length = nextLength
                spans.add(pending.removeFirst())
            }
            val texts = spans.map(input::quote)
            // Reserve a retry before every request. Oversize indivisible clusters stay exact.
            val reply = if (model && length<=400 && calls+2<=MAX_CALLS && texts.any { it.isNotBlank() })
                classify(texts) else null
            if (reply!=null) {
                require(reply.attempts in 1..2)
                calls+=reply.attempts
                if (reply.tooLarge) {
                    if (spans.size>1) {
                        batchLimit = (spans.size+1)/2
                        spans.asReversed().forEach(pending::addFirst)
                        continue
                    }
                    if (cards.size+pending.size+2<=Ranges.LIMIT) {
                        val parts = Ranges.halve(input,spans.single())
                        if (parts!=null) {
                            parts.asReversed().forEach(pending::addFirst)
                            continue
                        }
                    }
                }
            }
            val tags = if (reply==null || reply.tooLarge) List(spans.size) { unclassified }
                else ThoughtRules.parse(texts,reply.text,reply.clipped)
            spans.forEachIndexed { i,s ->
                val tag = tags[i].takeIf { ThoughtRules.allowed(input,s,it) } ?: unclassified
                cards.add(Card(cards.size+1,s,tag))
            }
            batchLimit = 6
        }
        progress(cards.size,cards.size)
        return Change.Stage(cards,cards.count { it.tag==unclassified })
    }
}
