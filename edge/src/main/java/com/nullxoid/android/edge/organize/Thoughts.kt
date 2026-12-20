package com.nullxoid.android.edge.organize

import java.util.regex.Pattern

internal enum class OutputMode(val title: String) {
    GROUP("Group my thoughts"), SUMMARY("Summarize"), PLAN("Plan next steps"), REWRITE("Rewrite for clarity")
}
internal enum class Label(val title: String) {
    WORDS("Your words"), STATEMENT("Statement"), IDEA("Idea"), GOAL("Goal"), PROJECT("Project"),
    DECISION("Decision"), QUESTION("Question"), CONCERN("Concern"), STEP("Possible step"),
    REPORTED("Reported accomplishment")
}
internal enum class Stance(val title: String) {
    STATED("Stated"), TENTATIVE("Tentative"), ASKED("Asked"), UNCLEAR("Unclear")
}
internal enum class Choice { REVIEW, KEEP, SKIP }
internal enum class Origin { EXCERPT, EDIT, SUGGESTION }
internal enum class Slot { DRAFT, SAVED }

internal sealed interface Source {
    class Entry(val id: String, val revision: Long) : Source
    class Chat(val id: String, sequences: List<Long>) : Source {
        val messages = sequences.toList()
        val key = messages.joinToString(",")
        init {
            require(messages.size in 1..12 && messages.first() > 0)
            require(messages.zipWithNext().all { (a,b) -> a < b })
        }
    }
}

// Text-bearing classes deliberately have no generated toString or saved-state representation.
internal class Reading(val source: Source, val bodies: List<String>) {
    init {
        val count = (source as? Source.Chat)?.messages?.size ?: 1
        require(bodies.size == count && bodies.all { it.isNotBlank() })
        require(bodies.sumOf { it.toByteArray().size } <= 65536)
        if (source is Source.Chat) require(bodies.all { it.toByteArray().size <= 16384 })
    }
    fun quote(span: Span) = bodies[span.body].substring(span.start,span.end)
    val boundaries by lazy { bodies.map(Ranges::boundaries) }

    // One scan per body, even for a long page with many possible action labels.
    private val quoted by lazy { bodies.map { body ->
        var straight = false
        var curved = false
        var angle = false
        BooleanArray(body.length) { index ->
            when (body[index]) {
                '"' -> straight = !straight
                '“' -> curved = true
                '”' -> curved = false
                '«' -> angle = true
                '»' -> angle = false
            }
            straight || curved || angle
        }
    } }
    fun insideQuote(span: Span) = quoted[span.body][span.start]
}

internal data class Span(val body: Int, val start: Int, val end: Int)
internal data class Tag(val label: Label, val stance: Stance)
internal val unclassified = Tag(Label.WORDS,Stance.UNCLEAR)
internal class Card(val number: Int, val span: Span, val tag: Tag, val choice: Choice = Choice.REVIEW,
                    val origin: Origin = Origin.EXCERPT, val wording: String? = null) {
    fun decide(next: Choice) = Card(number,span,tag,next,origin,wording)
}
internal data class Stamp(val id: String, val version: Long)
internal class Sheet(val stamp: Stamp, val total: Int, val fallback: Int, val cards: List<Card>) {
    val remaining = cards.count { it.choice == Choice.REVIEW }
    val kept = cards.count { it.choice == Choice.KEEP }
    val ready get() = remaining == 0 && kept > 0
}
internal class Review(val input: Reading, val mode: OutputMode, val draft: Sheet?, val saved: Sheet?)
internal sealed interface Change {
    class Stage(val cards: List<Card>, val fallback: Int) : Change
    class Decide(val numbers: Set<Int>, val choice: Choice) : Change
    class Edit(val number: Int, val tag: Tag, val text: String?, val suggestion: Boolean = false) : Change
    class Remove(val slot: Slot) : Change
    data object Accept : Change
    data object Reopen : Change
}

/** Exact UTF-16 ranges, including separators. Never find a quote by searching the body. */
internal object Ranges {
    const val LIMIT = 1024
    // Android's ICU regex implementation and the JVM both support extended grapheme clusters.
    private val cluster = Pattern.compile("\\X")
    fun boundaries(text: String): BooleanArray {
        val edges = BooleanArray(text.length+1)
        edges[0] = true
        val scanner = cluster.matcher(text)
        while (scanner.find()) edges[scanner.end()] = true
        return edges
    }
    fun plan(input: Reading): List<Span> {
        fun split(sentences: Boolean): List<Span> = buildList {
            for ((index,body) in input.bodies.withIndex()) {
                val edges = input.boundaries[index]
                var start = 0
                while (start < body.length) {
                    val limit = minOf(start+320,body.length)
                    var end = start
                    var space = start
                    for (p in start+1..limit) {
                        if (!edges[p]) continue
                        end = p
                        val ch = body[p-1]
                        if (ch.isWhitespace()) space = p
                        if (sentences && (ch == '\n' || ch == '\r' ||
                            (ch in ".!?。！？" && (p == body.length || body[p].isWhitespace())))) {
                            while (end < limit && body[end].isWhitespace() && edges[end+1]) end++
                            if (body.substring(start,end).isNotBlank()) break
                        }
                    }
                    if (end == start) { // A single oversized cluster is kept verbatim, never sliced.
                        end = limit
                        while (!edges[end]) end++
                    } else if (end < body.length && end == limit && space > start+160) end = space
                    add(Span(index,start,end))
                    if (size > LIMIT) return@buildList
                    start = end
                }
            }
        }
        val parts = split(true)
        return if (parts.size <= LIMIT) parts else split(false).also { require(it.size <= LIMIT) }
    }

    fun halve(reading: Reading, span: Span): List<Span>? {
        val text = reading.quote(span)
        val edges = boundaries(text)
        val mid = (1 until text.length).filter { edges[it] }.minByOrNull { kotlin.math.abs(text.length/2-it) }
            ?: return null
        return listOf(span.copy(end=span.start+mid),span.copy(start=span.start+mid))
    }

    fun validate(input: Reading, sheet: Sheet, slot: Slot) {
        require(sheet.total in 1..LIMIT && sheet.fallback in 0..sheet.total)
        require(sheet.cards.size in 1..sheet.total && sheet.stamp.version in 1..Int.MAX_VALUE.toLong())
        val ends = IntArray(input.bodies.size)
        val boundaries = input.boundaries
        var last = 0
        var source = 0
        var bytes = 0
        for (card in sheet.cards) {
            val s = card.span
            require(s.body in source..input.bodies.lastIndex && card.number in last+1..sheet.total)
            source = s.body
            last = card.number
            require(s.start >= ends[source] && s.end in s.start+1..input.bodies[source].length)
            require(boundaries[source][s.start] && boundaries[source][s.end])
            if (slot==Slot.DRAFT) require(s.start==ends[source]) else require(card.choice==Choice.KEEP)
            ends[source] = s.end
            val text = input.quote(s)
            require(ThoughtRules.allowed(input,s,card.tag))
            require((card.wording==null) == (card.origin==Origin.EXCERPT))
            card.wording?.let {
                require(it.isNotBlank() && '\u0000' !in it && it.toByteArray().size<=4096)
                if (card.origin==Origin.SUGGESTION) require(ThoughtRules.safeRewrite(text,it))
            }
            bytes += (card.wording ?: text).toByteArray().size
            require(bytes<=120000)
        }
        if (slot==Slot.DRAFT) require(sheet.cards.size==sheet.total &&
            input.bodies.indices.all { ends[it]==input.bodies[it].length })
    }
}
