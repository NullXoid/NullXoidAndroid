package com.nullxoid.android.edge.vault

import android.os.CancellationSignal
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

// Dates and times are floating local values. No time zone conversion on travel or DST changes.
internal data class PlanItem(
    val day: LocalDate, val title: String = "", val notes: String = "", val task: Boolean = false,
    val start: Int = -1, val end: Int = -1, val done: Boolean = false,
    val id: String = UUID.randomUUID().toString(), val revision: Long = 0
) {
    fun valid(): Boolean = day.year in 1900..2100 && title.isNotBlank() &&
        title.toByteArray().size <= 512 && notes.toByteArray().size <= 4096 &&
        '\u0000' !in title && '\u0000' !in notes && start in -1..1439 &&
        (end == -1 || start >= 0 && end in (start + 1)..1439) &&
        id.length in 1..64 && revision in 0..Int.MAX_VALUE.toLong()

    fun timeLabel() = when {
        start < 0 -> if (task) "Any time" else "All day"
        end < 0 -> clock(start)
        else -> clock(start) + " – " + clock(end)
    }

    companion object {
        fun clock(minute: Int) = if (minute == -1) "" else
            LocalTime.of(minute / 60, minute % 60).format(DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT))
        fun minute(text: String): Int? {
            val time = text.trim()
            if (time.isEmpty()) return -1
            if (!Regex("[0-9]{1,2}:[0-9]{2}").matches(time)) return null
            val h = time.substringBefore(':').toInt()
            val m = time.substringAfter(':').toInt()
            return if (h in 0..23 && m in 0..59) h * 60 + m else null
        }
    }
}

internal data class Agenda(val counts: Map<LocalDate, Int>, val items: List<PlanItem>)

internal val planningSchema = linkedMapOf(
    "source_parts" to """CREATE TABLE source_parts(message INTEGER NOT NULL,entry TEXT NOT NULL,
        part INTEGER NOT NULL CHECK(part BETWEEN 0 AND 65535),PRIMARY KEY(message,entry),
        FOREIGN KEY(message,entry) REFERENCES sources(message,entry) ON DELETE CASCADE)""",
    "plans" to """CREATE TABLE plans(id TEXT PRIMARY KEY NOT NULL,revision INTEGER NOT NULL,
        day INTEGER NOT NULL,title TEXT NOT NULL,notes TEXT NOT NULL,task INTEGER NOT NULL CHECK(task IN (0,1)),
        starts INTEGER NOT NULL,ends INTEGER NOT NULL,done INTEGER NOT NULL CHECK(done IN (0,1)))""",
    "plans_day" to "CREATE INDEX plans_day ON plans(day,starts,id)"
)

internal class Planner(private val db: SQLiteDatabase) {
    fun read(day: LocalDate, signal: CancellationSignal): Agenda {
        val month = YearMonth.from(day)
        val counts = mutableMapOf<LocalDate, Int>()
        val bounds = arrayOf(month.atDay(1).toEpochDay().toString(), month.atEndOfMonth().toEpochDay().toString())
        db.rawQuery("SELECT day,count(*) FROM plans WHERE day BETWEEN ? AND ? GROUP BY day", bounds, signal).use { c ->
            while (c.moveToNext()) counts[LocalDate.ofEpochDay(c.getLong(0))] = c.getInt(1)
        }
        val items = mutableListOf<PlanItem>()
        db.rawQuery("""SELECT title,notes,task,starts,ends,done,id,revision FROM plans
            WHERE day=? ORDER BY starts,id LIMIT 100""", arrayOf(day.toEpochDay().toString()), signal).use { c ->
            while (c.moveToNext()) items += PlanItem(day, c.getString(0), c.getString(1), c.getInt(2) == 1,
                c.getInt(3), c.getInt(4), c.getInt(5) == 1, c.getString(6), c.getLong(7))
        }
        return Agenda(counts, items)
    }

    /** Called only from an explicit planner action, inside a fenced vault transaction. */
    fun write(item: PlanItem, delete: Boolean) {
        require(item.valid())
        if (delete) {
            check(item.revision > 0 && db.delete("plans", "id=? AND revision=?",
                arrayOf(item.id, item.revision.toString())) == 1)
            return
        }
        val day = item.day.toEpochDay()
        db.rawQuery("SELECT count(*) FROM plans WHERE day=? AND id<>?", arrayOf(day.toString(), item.id)).use {
            check(it.moveToFirst() && it.getInt(0) < 100)
        }
        if (item.revision == 0L) {
            db.rawQuery("SELECT count(*) FROM plans", emptyArray<String>()).use {
                check(it.moveToFirst() && it.getInt(0) < 20000)
            }
        }
        val sql = if (item.revision == 0L)
            "INSERT INTO plans(day,title,notes,task,starts,ends,done,id,revision) VALUES(?,?,?,?,?,?,?,?,1)"
        else "UPDATE plans SET day=?,title=?,notes=?,task=?,starts=?,ends=?,done=?,revision=revision+1 WHERE id=? AND revision=?"
        db.compileStatement(sql).use { statement ->
            statement.bindLong(1, day)
            statement.bindString(2, item.title)
            statement.bindString(3, item.notes)
            statement.bindLong(4, if (item.task) 1L else 0L)
            statement.bindLong(5, item.start.toLong())
            statement.bindLong(6, item.end.toLong())
            statement.bindLong(7, if (item.done) 1L else 0L)
            statement.bindString(8, item.id)
            if (item.revision == 0L) check(statement.executeInsert() != -1L)
            else {
                statement.bindLong(9, item.revision)
                check(statement.executeUpdateDelete() == 1)
            }
        }
    }

    fun validate(signal: CancellationSignal) {
        val invalid = """SELECT 1 WHERE (SELECT count(*) FROM plans)>20000
            UNION ALL SELECT 1 FROM plans GROUP BY day HAVING count(*)>100
            UNION ALL SELECT 1 FROM plans WHERE typeof(id)<>'text' OR length(CAST(id AS BLOB)) NOT BETWEEN 1 AND 64
            OR typeof(revision)<>'integer' OR revision NOT BETWEEN 1 AND 2147483647
            OR typeof(day)<>'integer' OR day NOT BETWEEN ${LocalDate.of(1900,1,1).toEpochDay()} AND ${LocalDate.of(2100,12,31).toEpochDay()}
            OR typeof(title)<>'text' OR length(CAST(title AS BLOB)) NOT BETWEEN 1 AND 512 OR length(trim(title))=0
            OR typeof(notes)<>'text' OR length(CAST(notes AS BLOB))>4096 OR instr(notes,char(0))>0 OR instr(title,char(0))>0
            OR typeof(starts)<>'integer' OR starts NOT BETWEEN -1 AND 1439
            OR typeof(ends)<>'integer' OR (ends<>-1 AND (starts<0 OR ends<=starts OR ends>1439))
            OR typeof(task)<>'integer' OR task NOT IN (0,1) OR typeof(done)<>'integer' OR done NOT IN (0,1)
            UNION ALL SELECT 1 FROM source_parts WHERE typeof(part)<>'integer' OR part NOT BETWEEN 0 AND 65535 LIMIT 1"""
        db.rawQuery(invalid, emptyArray<String>(), signal).use { check(!it.moveToFirst()) }
    }
}
