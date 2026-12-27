package com.nullxoid.android.edge.vault

import android.database.Cursor
import android.os.CancellationSignal
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId

internal enum class JournalSort { DATE, TITLE }

internal data class BrowseQuery(
    val sort: JournalSort = JournalSort.DATE,
    val milestones: Boolean = false,
    val shared: Boolean = false,
    val search: String = "",
    val day: LocalDate? = null,
    val zone: ZoneId = ZoneId.systemDefault()
) {
    init {
        require(search.length <= JournalBrowse.MAX_SEARCH_BYTES && search.toByteArray(Charsets.UTF_8).let {
            val fits = it.size <= JournalBrowse.MAX_SEARCH_BYTES
            it.fill(0)
            fits
        }) { "Search text is too long" }
    }
}

internal data class BrowseRow(
    val id: String, val title: String, val preview: String, val date: Long,
    val starTitle: String?, val starDay: Long?, val section: Int, val sortKey: String
)
internal data class StarCursor(val stamp: Long,val entry: String)
internal data class SkyPoint(val id: String,val cursor: StarCursor,val title: String,val day: LocalDate)
internal data class SkyPage(val points: List<SkyPoint>,val next: StarCursor?,val total: Int,
                            val earlier: YearMonth?,val later: YearMonth?)
internal data class DateCounts(val entries: Int, val milestones: Int)

internal class JournalBrowse(private val db: SQLiteDatabase, private val signal: CancellationSignal) {
    companion object {
        const val MAX_SEARCH_BYTES = 4096
        const val PREVIEW_CHARACTERS = 160
        const val MAX_PAGE_SIZE = 96
        private const val ROW = "j.entry,j.title,substr(e.body,1,$PREVIEW_CHARACTERS),j.created,s.title,s.day,o.section,o.sort_key"
    }

    private data class Restriction(val sql: String, val args: List<String> = emptyList())
    private enum class Event(val column: String) { ENTRY("j.created"), STAR("s.day") }

    // Half-open civil-date boundaries become inclusive millisecond ranges. The next midnight
    // is resolved independently, including 23/25-hour days and zones with midnight transitions.
    private fun milliseconds(instant: Instant): Long = try { instant.toEpochMilli() }
        catch (_: ArithmeticException) { if (instant.isBefore(Instant.EPOCH)) Long.MIN_VALUE else Long.MAX_VALUE }

    private fun range(first: LocalDate, endExclusive: LocalDate, zone: ZoneId): LongRange =
        milliseconds(first.atStartOfDay(zone).toInstant())..milliseconds(endExclusive.atStartOfDay(zone).toInstant().minusMillis(1))

    private fun localDate(millis: Long, zone: ZoneId) = Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    // stars.day is a journal timestamp in milliseconds. Calendar plans use a different unit.
    fun universe(month: YearMonth, zone: ZoneId, after: StarCursor?=null): SkyPage {
        val bounds=range(month.atDay(1),month.plusMonths(1).atDay(1),zone)
        val args=mutableListOf(bounds.first.toString(),bounds.last.toString())
        val count=db.rawQuery("SELECT count(*) FROM stars WHERE day BETWEEN ? AND ?",args.toTypedArray(),signal)
            .use { check(it.moveToFirst()); it.getInt(0) }
        fun neighbor(previous: Boolean): YearMonth? {
            val order=if(previous) "< ? ORDER BY day DESC" else "> ? ORDER BY day"
            val boundary=if(previous) bounds.first else bounds.last
            return db.rawQuery("SELECT day FROM stars WHERE day $order LIMIT 1",arrayOf(boundary.toString()),signal)
                .use { if(it.moveToFirst()) YearMonth.from(localDate(it.getLong(0),zone)) else null }
        }
        val more=if(after==null) "" else {
            require(after.stamp in bounds)
            args+=after.stamp.toString()
            args+=after.entry
            " AND (s.day,s.entry)>(CAST(? AS INTEGER),?)"
        }
        val points=mutableListOf<SkyPoint>()
        db.rawQuery("""SELECT s.id,s.entry,s.day,s.title FROM stars s JOIN journal j ON j.entry=s.entry
            WHERE s.day BETWEEN ? AND ? $more ORDER BY s.day,s.entry LIMIT 33""",args.toTypedArray(),signal).use { c ->
            while(c.moveToNext()) points+=SkyPoint(c.getString(0),StarCursor(c.getLong(2),c.getString(1)),
                c.getString(3),localDate(c.getLong(2),zone))
        }
        return SkyPage(points.take(32),if(points.size>32) points[31].cursor else null,count,neighbor(true),neighbor(false))
    }

    fun milestone(point: SkyPoint): String? =
        db.rawQuery("SELECT description FROM stars WHERE id=? AND entry=? AND day=? AND title=?",
            arrayOf(point.id,point.cursor.entry,point.cursor.stamp.toString(),point.title),signal)
            .use { if(it.moveToFirst()) it.getString(0) else null }

    private fun order(q: BrowseQuery): String = when (q.sort) {
        JournalSort.DATE -> "j.created DESC,j.entry"
        JournalSort.TITLE -> "o.section,o.sort_key,o.entry"
    }

    /** All owner-facing queries use exactly this membership predicate. Read queries never grant access. */
    private fun select(
        q: BrowseQuery, columns: String, extra: Restriction? = null, tail: String = "",
        original: Boolean = false, prefix: String = "", prefixArgs: List<String> = emptyList(),
        from: String = "journal j", includesStar: Boolean = false
    ): Cursor {
        val where = ArrayList<String>()
        val args = ArrayList(prefixArgs)
        if (q.milestones) where += "s.entry IS NOT NULL"
        if (q.shared) where += "(j.recall=1 OR EXISTS(SELECT 1 FROM grants g WHERE g.entry=j.entry))"
        val needle = q.search.trim()
        if (needle.isNotEmpty()) {
            val folded = JournalIndex.searchKey(needle)
            where += """(instr(COALESCE(o.title_fold,lower(j.title)),?)>0 OR
                instr(COALESCE(o.body_fold,lower(e.body)),?)>0 OR
                instr(COALESCE(o.star_fold,lower(s.title)),?)>0 OR
                instr(COALESCE(o.description_fold,lower(s.description)),?)>0)"""
            repeat(4) { args += folded }
        }
        q.day?.let {
            val window = range(it, it.plusDays(1), q.zone)
            where += "(j.created BETWEEN ? AND ? OR s.day BETWEEN ? AND ?)"
            repeat(2) { args += window.first.toString(); args += window.last.toString() }
        }
        if (extra != null) {
            where += extra.sql
            args.addAll(extra.args)
        }
        val sql = buildString {
            append(prefix).append(" SELECT ").append(columns).append(" FROM ").append(from)
            append(" JOIN journal_order o ON o.entry=j.entry")
            if (!includesStar) append(" LEFT JOIN stars s ON s.entry=j.entry")
            if (original || needle.isNotEmpty()) append(" JOIN entries e ON e.id=j.entry")
            if (where.isNotEmpty()) append(" WHERE ").append(where.joinToString(" AND "))
            if (tail.isNotEmpty()) append(' ').append(tail)
        }
        signal.throwIfCanceled()
        return db.rawQuery(sql, args.toTypedArray(), signal)
    }

    private fun count(q: BrowseQuery, restriction: Restriction?): Int =
        select(q, "count(*)", restriction).use { c -> check(c.moveToFirst()); c.getInt(0) }

    fun count(q: BrowseQuery) = count(q, null)

    private fun row(c: Cursor) = BrowseRow(c.getString(0), c.getString(1), c.getString(2), c.getLong(3),
        if (c.isNull(4)) null else c.getString(4), if (c.isNull(5)) null else c.getLong(5),
        c.getInt(6), c.getString(7))

    fun page(q: BrowseQuery, offset: Int, limit: Int = 32): List<BrowseRow> {
        require(offset >= 0 && limit in 1..MAX_PAGE_SIZE)
        return select(q, ROW, tail = "ORDER BY ${order(q)} LIMIT $limit OFFSET $offset", original = true).use { c ->
            buildList { while (c.moveToNext()) { signal.throwIfCanceled(); add(row(c)) } }
        }
    }

    private fun lookup(q: BrowseQuery, id: String): BrowseRow? =
        select(q, ROW, Restriction("j.entry=?", listOf(id)), original = true).use { c ->
            if (c.moveToFirst()) row(c) else null
        }

    fun summary(id: String) = lookup(BrowseQuery(), id)

    /** Resolve current identity first. After removal, the old tuple points to its next surviving neighbor. */
    fun rank(q: BrowseQuery, anchor: BrowseRow): Int {
        val current = lookup(q, anchor.id) ?: anchor
        val before = when (q.sort) {
            JournalSort.DATE -> Restriction("(j.created>? OR (j.created=? AND j.entry<?))",
                listOf(current.date.toString(), current.date.toString(), current.id))
            JournalSort.TITLE -> Restriction("(o.section,o.sort_key,o.entry)<(CAST(? AS INTEGER),?,?)",
                listOf(current.section.toString(), current.sortKey, current.id))
        }
        return count(q, before)
    }

    fun sections(q: BrowseQuery): Map<Int,Int> =
        select(q, "o.section,count(*)", tail = "GROUP BY o.section ORDER BY o.section").use { c ->
            buildMap { while (c.moveToNext()) put(c.getInt(0), c.getInt(1)) }
        }

    fun monthRank(q: BrowseQuery, month: YearMonth): Int {
        require(q.sort == JournalSort.DATE)
        val window = range(month.atDay(1), month.plusMonths(1).atDay(1), q.zone)
        return count(q, Restriction("j.created>?", listOf(window.last.toString())))
    }

    private fun eventSource(event: Event) = if (event == Event.STAR)
        "stars s JOIN journal j ON j.entry=s.entry" else "journal j"

    private fun closest(q: BrowseQuery, event: Event, ascending: Boolean, boundary: Long?): Long? {
        val restriction = boundary?.let {
            Restriction(event.column + (if (ascending) ">?" else "<?"), listOf(it.toString()))
        }
        return select(q, event.column, restriction, "ORDER BY ${event.column} ${if (ascending) "ASC" else "DESC"} LIMIT 1",
            from = eventSource(event), includesStar = event == Event.STAR).use { c ->
            if (c.moveToFirst()) c.getLong(0) else null
        }
    }

    /** The rail follows source-writing dates. A separately dated milestone belongs in the date picker. */
    fun writingBounds(q: BrowseQuery): Pair<LocalDate, LocalDate>? {
        val first = closest(q, Event.ENTRY, true, null) ?: return null
        val last = closest(q, Event.ENTRY, false, null) ?: return null
        return localDate(first, q.zone) to localDate(last, q.zone)
    }

    fun bounds(q: BrowseQuery): Pair<LocalDate,LocalDate>? {
        val filters = q.copy(day = null)
        val first = Event.entries.mapNotNull { closest(filters, it, true, null) }.minOrNull() ?: return null
        val last = Event.entries.mapNotNull { closest(filters, it, false, null) }.maxOrNull() ?: return null
        return localDate(first, q.zone) to localDate(last, q.zone)
    }

    fun neighbor(q: BrowseQuery, day: LocalDate, forward: Boolean): LocalDate? {
        val window = range(day, day.plusDays(1), q.zone)
        val choices = Event.entries.mapNotNull {
            closest(q.copy(day = null), it, forward, if (forward) window.last else window.first)
        }
        return (if (forward) choices.minOrNull() else choices.maxOrNull())?.let { localDate(it, q.zone) }
    }

    /** Two indexed interval joins for only the requested year/month. No device-default SQL timezone. */
    private fun calendar(q: BrowseQuery, boundaries: List<LocalDate>): List<DateCounts> {
        val ranges = boundaries.zipWithNext { a, b -> range(a, b, q.zone) }
        val values = ranges.indices.joinToString(",") { "($it,CAST(? AS INTEGER),CAST(? AS INTEGER))" }
        val prefix = "WITH ranges(slot,lo,hi) AS (VALUES $values)"
        val args = ranges.flatMap { listOf(it.first.toString(), it.last.toString()) }
        fun counts(event: Event): IntArray {
            val source = if (event == Event.ENTRY) "journal j INDEXED BY journal_created"
                else "stars s INDEXED BY stars_day JOIN journal j ON j.entry=s.entry"
            return select(q.copy(day = null), "r.slot,count(*)",
                Restriction("${event.column} BETWEEN r.lo AND r.hi"), "GROUP BY r.slot",
                prefix = prefix, prefixArgs = args, from = "ranges r CROSS JOIN $source",
                includesStar = event == Event.STAR).use { c ->
                IntArray(ranges.size).also { result -> while (c.moveToNext()) result[c.getInt(0)] = c.getInt(1) }
            }
        }
        val entries = counts(Event.ENTRY)
        val stars = counts(Event.STAR)
        return ranges.indices.map { DateCounts(entries[it], stars[it]) }
    }

    fun months(q: BrowseQuery, year: Int): Map<YearMonth,DateCounts> {
        val first = LocalDate.of(year, 1, 1)
        val boundaries = (0L..12L).map(first::plusMonths)
        val counts = calendar(q, boundaries)
        return buildMap { counts.forEachIndexed { i, n ->
            if (n.entries != 0 || n.milestones != 0) put(YearMonth.from(boundaries[i]), n)
        } }
    }

    fun days(q: BrowseQuery, month: YearMonth): Map<LocalDate,DateCounts> {
        val first = month.atDay(1)
        val boundaries = (0..month.lengthOfMonth()).map { first.plusDays(it.toLong()) }
        val counts = calendar(q, boundaries)
        return buildMap { counts.forEachIndexed { i, n ->
            if (n.entries != 0 || n.milestones != 0) put(boundaries[i], n)
        } }
    }
}
