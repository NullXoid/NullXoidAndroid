package com.nullxoid.android.edge.vault

import java.time.LocalDate
import java.util.Locale

internal enum class SearchArea(val label: String) {
    JOURNAL("Journal"), DISCUSS("Discuss"), CALENDAR("Calendar"), THOUGHTS("Thoughts"), MEMORY("Memory")
}

internal data class PlanTarget(val id: String, val revision: Long)

internal sealed interface Destination {
    class Entry(val id: String?): Destination
    class Conversation(val id: String, val number: Long, val sequence: Long?): Destination
    class Calendar(val day: LocalDate, val tab: Int = 0, val plan: PlanTarget? = null,val climb:ClimbTarget?=null): Destination
    class Memory(val id: String): Destination
}

internal class SearchSnapshot(val epoch: Long, val version: Long, val now: Long, val expiry: Long?) {
    fun current() = expiry == null || System.currentTimeMillis() < expiry
}

internal class SearchHit(val snapshot: SearchSnapshot, val source: SearchSource, val row: Long,
                         val title: String, val label: String, val snippet: String, val rank: Int, val planId: String? = null) {
    val key get() = source.name+"-"+row
}

internal class SearchRecord(val target: Destination, val title: String, val label: String,
                            vararg text: String?) {
    val fields = text.filterNotNull().filter { it.isNotBlank() }
}

/** Literal Unicode simple casing, including supplementary letters. No regex or SQL wildcards. */
internal class SearchText(input: String) {
    val query = input.trim()
    val folded = foldSearchText(query)
    private val ascii = folded.all { it.code < 128 }
    init { require(query.isNotEmpty() && query.safeCalendarText(JournalBrowse.MAX_SEARCH_BYTES)) }

    fun index(text: String): Int {
        if (text.length < query.length) return -1
        if (ascii && text.all { it.code < 128 }) {
            return text.lowercase(Locale.ROOT).indexOf(folded)
        }
        return foldSearchText(text).indexOf(folded)
    }

    fun match(record: SearchRecord, snapshot: SearchSnapshot, source: SearchSource, row: Long): SearchHit? {
        val heading = index(record.title)
        val rank = when {
            heading == 0 && record.title.length == query.length -> 0
            heading == 0 -> 1
            heading > 0 -> 2
            else -> 3
        }
        val caption = clip(record.title,heading,88)
        val snippet = if (heading >= 0) clip(record.fields.firstOrNull().orEmpty(),0,156) else {
            val part = record.fields.firstNotNullOfOrNull { field ->
                val at = index(field)
                if (at < 0) null else clip(field,at,156)
            }
            part ?: if (index(record.label) >= 0) "" else return null
        }
        return SearchHit(snapshot,source,row,caption,record.label,snippet,rank,(record.target as? Destination.Calendar)?.plan?.id)
    }

    private fun clip(value: String, at: Int, limit: Int): String {
        var start = maxOf(0,at-limit/4)
        if (start > 0 && value[start].isLowSurrogate()) start--
        var end = minOf(value.length,start+limit)
        if (end < value.length && value[end].isLowSurrogate()) end--
        return (if (start > 0) "…" else "")+value.substring(start,end).trim().replace('\n',' ')+
            (if (end < value.length) "…" else "")
    }
}

internal fun foldSearchText(text: String): String = buildString(text.length) {
    var p = 0
    while (p < text.length) {
        val cp = text.codePointAt(p)
        appendCodePoint(Character.toLowerCase(Character.toUpperCase(cp)))
        p += Character.charCount(cp)
    }
}
