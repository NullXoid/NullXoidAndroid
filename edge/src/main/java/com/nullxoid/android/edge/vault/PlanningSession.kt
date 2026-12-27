package com.nullxoid.android.edge.vault

import android.os.CancellationSignal
import android.os.SystemClock
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.time.LocalDate
import java.time.ZoneId

/** Owned by one visible vault epoch. Never persisted or reconstructed from navigation. */
internal sealed class PlanningSession(val epoch: Long) {
    val deadline = SystemClock.elapsedRealtime()+300_000L
    val zone = ZoneId.systemDefault()
    private val today = LocalDate.now(zone)
    @Volatile private var closed = false
    private var used = false
    private var approval: Any? = null

    fun active() = !closed && SystemClock.elapsedRealtime() < deadline &&
        zone == ZoneId.systemDefault() && today == LocalDate.now(zone)

    @Synchronized fun close() { closed = true; approval = null }
    @Synchronized fun edit() { approval = null }
    @Synchronized protected fun <T: Any> issue(handle: T): T {
        check(active() && !used)
        approval = handle
        return handle
    }
    @Synchronized protected fun consume(handle: Any) {
        check(active() && !used && approval === handle)
        used = true
        approval = null
    }
}

internal class PlanPreview(val item: PlanItem, val block: WorkBlock?, val conflicts: Conflicts, val link: Boolean = false) {
    fun fresh() = block?.validAt(System.currentTimeMillis()) != false
}

internal class Planning(epoch: Long, val source: PlanSource): PlanningSession(epoch) {
    private val id = calendarId()

    fun preview(data: PlanningData, fields: PlanFields): PlanPreview {
        val item = fields.item(id,zone)
        data.verify(source,fields.block)
        return issue(PlanPreview(item,fields.block,data.conflicts(item,zone),fields.link))
    }

    fun submit(review: PlanPreview, acceptOverlap: Boolean) {
        check(!review.conflicts.uncertain && (review.conflicts.minutes == 0 || acceptOverlap))
        check(review.fresh())
        consume(review)
    }
}

internal class Disclosure(val fields: SelectedFields, val question: PlanQuestion)
internal class Asking(epoch: Long, val item: OnceItem): PlanningSession(epoch) {
    fun preview(date: Boolean, clock: Boolean, title: Boolean, question: PlanQuestion): Disclosure {
        val fields = item.select(date,clock,title)
        require(fields.available(question))
        return issue(Disclosure(fields,question))
    }
    fun submit(review: Disclosure) = consume(review)
}

/** Used under the store lock. All writes stay in Connections. */
internal class PlanningData(private val db: SQLiteDatabase, private val signal: CancellationSignal) {
    fun open(source: PlanSource): Boolean {
        source.verify(OrganizationData(db,signal))
        return source.writer != null && MemoryData(db).enabled
    }

    fun preference(source: PlanSource): WorkBlock? {
        if (!open(source)) return null
        return MemoryData(db).workBlock(checkNotNull(source.writer).chat,signal)
    }

    fun verify(source: PlanSource, block: WorkBlock?) {
        if (block == null) open(source) else check(block.same(preference(source)))
    }

    fun conflicts(item: PlanItem, zone: ZoneId): Conflicts {
        val day = item.day.toEpochDay()
        val rows = mutableListOf<BusyTime>()
        if (!item.task && item.start >= 0 && item.end >= 0) {
            db.rawQuery("""SELECT id,revision,day,starts,ends FROM plans WHERE day BETWEEN ? AND ?
                AND done=0 AND task=0 AND starts>=0 AND ends>=0""",
                arrayOf((day-1).toString(),(day+1).toString()),signal).use { c ->
                while (c.moveToNext()) {
                    if (c.getString(0)==item.id) continue // editing an activity
                    val delta = (c.getLong(2)-day).toInt()*1440
                    val from = c.getInt(3)
                    val to = c.getInt(4)
                    rows += BusyTime(c.getString(0),c.getLong(1),delta+from,delta+to+if (to < from) 1440 else 0)
                }
            }
        }
        return Conflicts.check(item.day,item.time,rows,zone)
    }

    fun verify(item: OnceItem, expected: SelectedFields) {
        val date = if (expected.day == null) "NULL" else "day"
        val times = if (expected.time == null) "NULL,NULL,NULL" else "starts,ends,task"
        val title = if (expected.title == null) "NULL" else "title"
        db.rawQuery("SELECT $date,$times,$title FROM plans WHERE id=? AND revision=?",
            arrayOf(item.id,item.revision.toString()),signal).use { c ->
            check(c.moveToFirst())
            val actual = SelectedFields(if (c.isNull(0)) null else LocalDate.ofEpochDay(c.getLong(0)),
                if (c.isNull(1)) null else PlanTime(c.getInt(1),c.getInt(2)),
                !c.isNull(3) && c.getInt(3)==1,if (c.isNull(4)) null else c.getString(4))
            check(expected.matches(actual))
        }
    }
}
