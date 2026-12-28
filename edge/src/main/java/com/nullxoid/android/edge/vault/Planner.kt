package com.nullxoid.android.edge.vault

import android.database.Cursor
import android.os.CancellationSignal
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.util.UUID

// Dates and times are floating local values. No time zone conversion on travel or DST changes.
internal data class PlanItem(
    val day: LocalDate, val title: String = "", val notes: String = "", val task: Boolean = false,
    val start: Int = -1, val end: Int = -1, val done: Boolean = false,
    val id: String = UUID.randomUUID().toString(), val revision: Long = 0,
    val linkedTask: TaskRef? = null, val minutes: Int = 0,
    val routineId: String? = null, val cue: String = "", val steps: String = "", val checked: Int = 0
) {
    val time = PlanTime(start, end)

    fun valid(): Boolean = day.year in 1900..2100 && title.isNotBlank() &&
        title.toByteArray().size <= 512 && notes.toByteArray().size <= 4096 &&
        '\u0000' !in title && '\u0000' !in notes && (if (task) time.valid() else time.validActivity()) &&
        (routineId == null || !task && routineId.length in 1..64) &&
        (cue.isEmpty() || !task && done && routineId != null && cue.safeCalendarText(512)) &&
        (steps.isEmpty() || !task && cleanSteps(steps)) && checked in 0..255 &&
        (checked == 0 || done && steps.isNotBlank() && checked < (1 shl steps.lines().size)) &&
        (linkedTask == null || !task && linkedTask.id != id && linkedTask.id.length in 1..64) &&
        (minutes == 0 || !task && done && minutes in 1..1440) &&
        id.length in 1..64 && revision in 0..Int.MAX_VALUE.toLong()

    fun timeLabel() = if (task) time.taskLabel() else time.activityLabel(day)
    fun overdue(now: LocalDateTime) = task && !done && time.pastDue(day, now)

    fun repeatActivity(): PlanItem {
        require(!task)
        return PlanItem(day, title, start = start, end = end, linkedTask = linkedTask?.takeUnless { it.done }, routineId = routineId, steps = steps)
    }
}

internal data class TaskRef(val id: String, val title: String, val day: LocalDate, val done: Boolean)

internal fun PlanItem.taskRef(): TaskRef {
    require(task)
    return TaskRef(id, title, day, done)
}

internal data class ActivityTotals(
    val logged: Int = 0, val minutes: Int = 0, val withoutTime: Int = 0, val planned: Int = 0
) {
    val summary: String get() {
        val count = if (logged == 1) "1 logged activity" else "$logged logged activities"
        return if (minutes > 0) "${PlanTime.duration(minutes)} · $count" else count
    }
}

internal const val PLAN_PAGE = 20
internal data class PlanPage<T>(val rows: List<T>, val hasNext: Boolean)

internal data class Agenda(val counts: Map<LocalDate, Int>, val items: List<PlanItem>,
                           val totals: Map<String, ActivityTotals> = emptyMap(),
                           val linked: Set<String> = emptySet(), val overnight: List<PlanItem> = emptyList()) {
    val tasks = items.filter { it.task }
    val activities = items.filterNot { it.task }
    val taskProgress = "${tasks.count { it.done }} of ${tasks.size} complete"
}

internal val planningSchema = linkedMapOf(
    "source_parts" to """CREATE TABLE source_parts(message INTEGER NOT NULL,entry TEXT NOT NULL,
        part INTEGER NOT NULL CHECK(part BETWEEN 0 AND 65535),PRIMARY KEY(message,entry),
        FOREIGN KEY(message,entry) REFERENCES sources(message,entry) ON DELETE CASCADE)""",
    "plans" to """CREATE TABLE plans(id TEXT PRIMARY KEY NOT NULL,revision INTEGER NOT NULL,
        day INTEGER NOT NULL,title TEXT NOT NULL,notes TEXT NOT NULL,task INTEGER NOT NULL CHECK(task IN (0,1)),
        starts INTEGER NOT NULL,ends INTEGER NOT NULL,done INTEGER NOT NULL CHECK(done IN (0,1)))""",
    "plans_day" to "CREATE INDEX plans_day ON plans(day,starts,id)"
)

// Store each activity once. Removing a task detaches its activities without losing their time.
internal val activitySchema = linkedMapOf(
    "activity_work" to """CREATE TABLE activity_work(activity TEXT PRIMARY KEY NOT NULL REFERENCES plans(id) ON DELETE CASCADE,
        task_id TEXT REFERENCES plans(id) ON DELETE SET NULL,minutes INTEGER NOT NULL CHECK(minutes BETWEEN 0 AND 1440))""",
    "work_by_task" to "CREATE INDEX work_by_task ON activity_work(task_id,activity)"
)

private const val PLAN_COLUMNS = """SELECT p.title,p.notes,p.task,p.starts,p.ends,p.done,p.id,p.revision,p.day,
    w.minutes,t.id,t.title,t.day,t.done,x.routine,x.cue,x.steps,x.checked FROM plans p
    LEFT JOIN session_details x ON x.activity=p.id
    LEFT JOIN activity_work w ON w.activity=p.id LEFT JOIN plans t ON t.id=w.task_id"""

internal fun Cursor.taskRefAt(i: Int) = TaskRef(getString(i), getString(i+1),
    LocalDate.ofEpochDay(getLong(i+2)), getInt(i+3) == 1)

private fun Cursor.planItem() = PlanItem(LocalDate.ofEpochDay(getLong(8)), getString(0), getString(1),
    getInt(2) == 1, getInt(3), getInt(4), getInt(5) == 1, getString(6), getLong(7),
    if (isNull(10)) null else taskRefAt(10), if (isNull(9)) 0 else getInt(9),
    if (isNull(14)) null else getString(14),getString(15).orEmpty(),getString(16).orEmpty(),
    if (isNull(17)) 0 else getInt(17))

internal class Planner(private val db: SQLiteDatabase, private val checkpoints:ClimbCheckpoints?=null) {
    fun forMove(id: String, signal: CancellationSignal): PlanItem? =
        db.rawQuery("$PLAN_COLUMNS WHERE p.id=?",arrayOf(id),signal).use { c ->
            if(c.moveToFirst()) c.planItem() else null
        }

    fun spaceOn(day: LocalDate, id: String) =
        db.rawQuery("SELECT count(*) FROM plans WHERE day=? AND id<>?",arrayOf(day.toEpochDay().toString(),id))
            .use { it.moveToFirst() && it.getInt(0)<100 }

    fun weekItems(start: LocalDate, signal: CancellationSignal): List<PlanItem> = buildList {
        val args = arrayOf(start.minusDays(1).toEpochDay().toString(), start.plusDays(6).toEpochDay().toString())
        db.rawQuery("$PLAN_COLUMNS WHERE p.day BETWEEN ? AND ? ORDER BY p.day DESC,p.rowid DESC LIMIT 800", args, signal).use { c ->
            while (c.moveToNext()) add(c.planItem())
        }
    }

    fun read(day: LocalDate, signal: CancellationSignal): Agenda {
        val month = YearMonth.from(day)
        val counts = mutableMapOf<LocalDate, Int>()
        // A locale's week can extend six days into either adjacent month.
        val bounds = arrayOf(month.atDay(1).minusDays(6).toEpochDay().toString(),
            month.atEndOfMonth().plusDays(6).toEpochDay().toString())
        db.rawQuery("SELECT day,count(*) FROM plans WHERE day BETWEEN ? AND ? GROUP BY day", bounds, signal).use { c ->
            while (c.moveToNext()) counts[LocalDate.ofEpochDay(c.getLong(0))] = c.getInt(1)
        }
        val items = mutableListOf<PlanItem>()
        val date = arrayOf(day.toEpochDay().toString())
        db.rawQuery("""$PLAN_COLUMNS WHERE p.day=? ORDER BY p.task DESC,
                CASE WHEN p.task=1 THEN p.done ELSE 0 END,
                CASE WHEN p.task=0 AND p.starts>=0 THEN p.starts WHEN p.ends>=0 THEN p.ends ELSE 1440 END,
                p.id LIMIT 100""", date, signal).use { c ->
            while (c.moveToNext()) items += c.planItem()
        }
        // Restrict the parent tasks to this agenda, but include their work from every date.
        val totals = mutableMapOf<String, ActivityTotals>()
        if (items.any { it.task }) db.rawQuery("""SELECT w.task_id,sum(a.done),sum(CASE WHEN a.done=1 THEN w.minutes ELSE 0 END),
                sum(CASE WHEN a.done=1 AND w.minutes=0 THEN 1 ELSE 0 END),count(*)-sum(a.done)
            FROM plans t JOIN activity_work w ON w.task_id=t.id JOIN plans a ON a.id=w.activity
            WHERE t.day=? AND t.task=1 AND a.task=0 GROUP BY w.task_id""", date, signal).use { c ->
            while (c.moveToNext()) totals[c.getString(0)] =
                ActivityTotals(c.getInt(1), c.getInt(2), c.getInt(3), c.getInt(4))
        }
        val linked = mutableSetOf<String>()
        db.rawQuery("SELECT p.id FROM plans p JOIN plan_origins o ON p.id=o.plan WHERE p.day=?",date,signal).use {
            while(it.moveToNext()) linked+=it.getString(0)
        }
        val overnight = mutableListOf<PlanItem>()
        db.rawQuery("""$PLAN_COLUMNS WHERE p.day=? AND p.task=0 AND p.starts>p.ends AND p.ends>0
            ORDER BY p.starts,p.id LIMIT 100""",arrayOf(day.minusDays(1).toEpochDay().toString()),signal).use {
            while(it.moveToNext()) overnight+=it.planItem()
        }
        return Agenda(counts,items,totals,linked,overnight)
    }

    private fun <T> page(sql: String, value: String, offset: Int, signal: CancellationSignal,
                         row: (Cursor) -> T): PlanPage<T> {
        require(offset in 0..20000 && offset % PLAN_PAGE == 0)
        val rows = mutableListOf<T>()
        val args = arrayOf(value, (PLAN_PAGE + 1).toString(), offset.toString())
        db.rawQuery("$sql LIMIT ? OFFSET ?", args, signal).use { c ->
            while (c.moveToNext()) rows += row(c)
        }
        return PlanPage(rows.take(PLAN_PAGE), rows.size > PLAN_PAGE)
    }

    fun tasks(search: String, offset: Int, signal: CancellationSignal): PlanPage<TaskRef> {
        require(search.toByteArray().size <= 512)
        return page("""SELECT id,title,day,done FROM plans WHERE task=1 AND instr(lower(title),lower(?))>0
            ORDER BY done,day,id""", search.trim(), offset, signal) { it.taskRefAt(0) }
    }

    fun activities(taskId: String, offset: Int, signal: CancellationSignal): PlanPage<PlanItem> =
        page("""$PLAN_COLUMNS WHERE w.task_id=? AND p.task=0
            ORDER BY p.day DESC,p.starts DESC,p.id""", taskId, offset, signal) { it.planItem() }

    /** Called only from an explicit planner action, inside a fenced vault transaction. */
    fun write(item: PlanItem, delete: Boolean) {
        require(item.valid())
        if (delete) {
            check(item.revision > 0 && db.delete("plans", "id=? AND revision=?",
                arrayOf(item.id, item.revision.toString())) == 1)
            return
        }
        require(item.task || !item.done || !item.day.isAfter(LocalDate.now()))
        item.linkedTask?.let { parent ->
            db.rawQuery("SELECT 1 FROM plans WHERE id=? AND task=1", arrayOf(parent.id)).use {
                check(it.moveToFirst()) { "Task no longer available" }
            }
        }
        val day = item.day.toEpochDay()
        check(spaceOn(item.day,item.id))
        if (item.revision == 0L) {
            db.rawQuery("SELECT count(*) FROM plans", emptyArray<String>()).use {
                check(it.moveToFirst() && it.getInt(0) < 20000)
            }
        }
        val sql = if (item.revision == 0L)
            "INSERT INTO plans(day,title,notes,task,starts,ends,done,id,revision) VALUES(?,?,?,?,?,?,?,?,1)"
        else "UPDATE plans SET day=?,title=?,notes=?,task=?,starts=?,ends=?,done=?,revision=revision+1 WHERE id=? AND revision=? AND task=?"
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
                statement.bindLong(10, if (item.task) 1L else 0L)
                check(statement.executeUpdateDelete() == 1)
            }
        }
        if (!item.task) {
            Connections(db,checkpoints=checkpoints).updateSession(item)
            db.delete("activity_work", "activity=?", arrayOf(item.id))
            if (item.linkedTask != null || item.minutes != 0) {
                db.compileStatement("INSERT INTO activity_work(activity,task_id,minutes) VALUES(?,?,?)").use { link ->
                    link.bindString(1, item.id)
                    if (item.linkedTask == null) link.bindNull(2) else link.bindString(2, item.linkedTask.id)
                    link.bindLong(3, item.minutes.toLong())
                    check(link.executeInsert() != -1L)
                }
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
            OR typeof(ends)<>'integer' OR ends NOT BETWEEN -1 AND 1439
            OR (starts>=0 AND ends>=0 AND (starts=ends OR (task=1 AND ends<starts)))
            OR typeof(task)<>'integer' OR task NOT IN (0,1) OR typeof(done)<>'integer' OR done NOT IN (0,1)
            UNION ALL SELECT 1 FROM activity_work w LEFT JOIN plans a ON w.activity=a.id
                LEFT JOIN plans t ON w.task_id=t.id
                WHERE a.id IS NULL OR a.task<>0 OR typeof(w.activity)<>'text'
                OR (w.task_id IS NOT NULL AND (typeof(w.task_id)<>'text' OR t.id IS NULL OR t.task<>1))
                OR typeof(w.minutes)<>'integer' OR w.minutes NOT BETWEEN 0 AND 1440 OR (w.minutes>0 AND a.done<>1)
            UNION ALL SELECT 1 FROM source_parts WHERE typeof(part)<>'integer' OR part NOT BETWEEN 0 AND 65535 LIMIT 1"""
        db.rawQuery(invalid, emptyArray<String>(), signal).use { check(!it.moveToFirst()) }
    }
}
