package com.nullxoid.android.edge.vault

import android.database.Cursor
import android.os.CancellationSignal
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.time.LocalDate

/** Run writes only in VaultStore's single, revocable transaction. */
internal class Connections(private val db: SQLiteDatabase, version:Long=0,
                           private val checkpoints:ClimbCheckpoints?=null) {
    val climb=ClimbData(db,CancellationSignal(),version,checkpoints)
    private fun exec(sql: String, vararg values: Any?) = db.execSQL(sql,arrayOf<Any?>(*values))
    private fun rows(sql: String, vararg args: String) = db.rawQuery(sql,arrayOf(*args))
    private fun count(sql: String, vararg args: String) = rows(sql,*args).use { c ->
        check(c.moveToFirst()); c.getLong(0)
    }
    private fun checkChanged() { check(count("SELECT changes()")==1L) }
    private fun flag(b: Boolean) = if (b) 1 else 0
    private fun taskIsValid(id: String?) {
        if (id != null) check(count("SELECT count(*) FROM plans WHERE id=? AND task=1",id)==1L)
    }
    private fun Cursor.parent(i: Int) = if (isNull(i)) null else taskRefAt(i)
    private fun definitions(signal: CancellationSignal): Pair<List<Routine>,List<Habit>> {
        val effects=climb.rules()
        val actions=mutableMapOf<String,MutableList<HabitAction>>()
        db.rawQuery("SELECT habit,label,visible,id FROM habit_actions ORDER BY position LIMIT 192",
            emptyArray<String>(),signal).use { c ->
            while (c.moveToNext()) actions.getOrPut(c.getString(0)){mutableListOf()}.add(
                HabitAction(c.getString(1),c.getInt(2)==1,c.getString(3),effects[c.getString(3)]))
        }
        val habits=mutableListOf<Habit>()
        db.rawQuery("SELECT title,goal,id,revision FROM habits ORDER BY rowid DESC LIMIT 64",emptyArray<String>(),signal).use { c ->
            while(c.moveToNext()) habits.add(Habit(c.getString(0),HabitGoal.valueOf(c.getString(1)),
                actions[c.getString(2)].orEmpty(),c.getString(2),c.getLong(3)))
        }
        val rules=mutableListOf<Routine>()
        db.rawQuery("""SELECT r.title,r.first_day,r.target,r.mask,r.starts,r.ends,r.suggestion,r.steps,
            r.paused,r.id,r.revision,p.id,p.title,p.day,p.done,u.event,u.minutes FROM routines r
            LEFT JOIN routine_sun u ON u.routine=r.id
            LEFT JOIN plans p ON r.task=p.id ORDER BY r.rowid DESC LIMIT 64""",emptyArray<String>(),signal).use { c ->
            while(c.moveToNext()) rules.add(Routine(c.getString(0),LocalDate.ofEpochDay(c.getLong(1)),
                c.getInt(2),c.getInt(3),c.getInt(4),c.getInt(5),c.parent(11),c.getString(6),c.getString(7),
                c.getInt(8)==1,c.getString(9),c.getLong(10),
                if(c.isNull(15)) null else SunRule(SunEvent.valueOf(c.getString(15)),c.getInt(16))))
        }
        return rules to habits
    }
    internal fun timer() = rows("""SELECT t.id,t.title,t.day,t.routine,t.source,t.accumulated,t.since_tick,t.wall,
        p.id,p.title,p.day,p.done,x.started,x.boot,x.uncertain FROM session_timer t LEFT JOIN plans p ON t.task=p.id
        LEFT JOIN timer_context x ON t.slot=x.slot""").use { c ->
        if (!c.moveToFirst()) null else SessionTimer(c.getString(0),c.getString(1),LocalDate.ofEpochDay(c.getLong(2)),
            c.getString(3),c.parent(8),c.getString(4),c.getLong(5),c.getLong(6),c.getLong(7),
            if(c.isNull(12)) 0 else c.getLong(12), if(c.isNull(13)) -1 else c.getInt(13),
            if(c.isNull(14)) c.getLong(6)>=0 else c.getInt(14)==1)
    }
    fun week(day: LocalDate, signal: CancellationSignal): CalendarWeek {
        val first=day.weekStart()
        val args=arrayOf(first.toEpochDay().toString(),first.plusDays(6).toEpochDay().toString())
        val (rules,habits)=definitions(signal)
        val taps=mutableListOf<HabitTap>()
        db.rawQuery("""SELECT id,habit,action,label,goal,day,stamp,activity,from_session FROM habit_taps
            WHERE day BETWEEN ? AND ? ORDER BY day DESC,rowid DESC LIMIT 2048""",
            arrayOf(args[0],first.plusDays(7).toEpochDay().toString()),signal).use { c ->
            while(c.moveToNext()) taps.add(HabitTap(c.getString(0),c.getString(1),c.getString(2),c.getString(3),
                c.getString(4),LocalDate.ofEpochDay(c.getLong(5)),c.getLong(6),c.getString(7),c.getInt(8)==1))
        }
        val skips=mutableSetOf<Pair<String,LocalDate>>()
        db.rawQuery("SELECT routine,day FROM routine_skips WHERE day BETWEEN ? AND ?",args,signal).use { c ->
            while(c.moveToNext()) skips.add(c.getString(0) to LocalDate.ofEpochDay(c.getLong(1)))
        }
        val cues=mutableMapOf<String,String>()
        db.rawQuery("""SELECT r.id,(SELECT s.cue FROM session_details s JOIN plans p ON p.id=s.activity
            WHERE s.routine=r.id AND p.done=1 AND p.day<=? ORDER BY p.day DESC,p.rowid DESC LIMIT 1)
            FROM routines r""",arrayOf(day.toEpochDay().toString()),signal).use { c ->
            while (c.moveToNext()) if(!c.isNull(1)) cues[c.getString(0)]=c.getString(1)
        }
        val schedules=mutableMapOf<String,Pair<Int,Int>>()
        db.rawQuery("""SELECT s.routine,s.target,s.mask FROM routine_schedules s
            WHERE s.since_day=(SELECT max(since_day) FROM routine_schedules
                WHERE routine=s.routine AND since_day<=?)""",arrayOf(args[0]),signal).use { c ->
            while(c.moveToNext()) schedules[c.getString(0)]=c.getInt(1) to c.getInt(2)
        }
        // Neighboring rows are used only to follow overnight links. Credit stays on the start date.
        val items=Planner(db).weekItems(first,signal)
        val next=first.plusDays(7)
        return CalendarWeek(first,items.filter { it.day>=first },rules,habits,taps.filter { it.day<next },
            skips,cues,timer(),items.filter { it.day<first && it.done && !it.task && it.time.overnight() },
            taps.filter { it.day==next },schedules,place(),priorities(day))
    }
    private fun priorities(day: LocalDate) = buildSet {
        rows("""SELECT f.plan FROM plan_first f JOIN plans p ON f.plan=p.id WHERE p.day=? LIMIT 100""",
            day.toEpochDay().toString()).use { c -> while(c.moveToNext()) add(c.getString(0)) }
    }
    fun prioritize(item: PlanItem, first: Boolean) {
        check(count("SELECT count(*) FROM plans WHERE id=? AND revision=? AND done=0",item.id,item.revision.toString())==1L)
        if(first) exec("INSERT OR IGNORE INTO plan_first VALUES(?)",item.id)
        else db.delete("plan_first","plan=?",arrayOf(item.id))
    }
    fun place(): SolarPlace? = rows("SELECT latitude,longitude,zone,twilight FROM solar_place").use { c ->
        if(!c.moveToFirst()) null else SolarPlace(c.getDouble(0),c.getDouble(1),c.getString(2),c.getInt(3))
    }
    fun savePlace(place: SolarPlace?) {
        db.delete("solar_place",null,null)
        if(place!=null) exec("INSERT INTO solar_place VALUES(1,?,?,?,?)",place.lat,place.lon,place.zone,place.twilight)
    }
    fun saveRoutine(r: Routine) {
        require(r.valid())
        taskIsValid(r.task?.id)
        r.action?.let { check(count("SELECT count(*) FROM habit_actions WHERE id=? AND visible=1",it)==1L) }
        val changedSchedule = r.revision==0L ||
            count("SELECT count(*) FROM routines WHERE id=? AND target=? AND mask=?",
                r.id,r.target.toString(),r.mask.toString())==0L
        if (r.revision==0L) {
            check(count("SELECT count(*) FROM routines")<64)
            exec("INSERT INTO routines VALUES(?,1,?,?,?,?,?,?,?,?,?,?)",r.id,r.title,r.first.toEpochDay(),
                r.target,r.mask,r.start,r.end,r.task?.id,r.action,r.steps,flag(r.paused))
        } else {
            exec("""UPDATE routines SET revision=revision+1,title=?,first_day=?,target=?,mask=?,starts=?,ends=?,
                task=?,suggestion=?,steps=?,paused=? WHERE id=? AND revision=?""",r.title,r.first.toEpochDay(),
                r.target,r.mask,r.start,r.end,r.task?.id,r.action,r.steps,flag(r.paused),r.id,r.revision)
            checkChanged()
        }
        db.delete("routine_sun","routine=?",arrayOf(r.id))
        r.sun?.let { exec("INSERT INTO routine_sun VALUES(?,?,?)",r.id,it.event.name,it.minutes) }
        if(changedSchedule) {
            val effective=if(r.revision==0L) r.first else maxOf(r.first,LocalDate.now())
            val since=effective.weekStart().toEpochDay()
            db.delete("routine_schedules","routine=? AND since_day=?",arrayOf(r.id,since.toString()))
            check(count("SELECT count(*) FROM routine_schedules")<20000)
            exec("INSERT INTO routine_schedules VALUES(?,?,?,?)",r.id,since,r.target,r.mask)
            // since is Sunday. Only remove skips that no longer apply in this and future weeks.
            if (r.revision != 0L) exec("""DELETE FROM routine_skips WHERE routine=? AND day>=?
                AND (? & (1 << ((day - ?) % 7)))=0""",r.id,since,r.mask,since)
        }
    }
    fun skip(r: Routine, day: LocalDate, skip: Boolean) {
        require(day.year in 1900..2100)
        if(skip) {
            require(r.due(day))
            check(count("SELECT count(*) FROM routine_skips")<20000)
            check(count("""SELECT count(*) FROM session_details s JOIN plans p ON p.id=s.activity
                WHERE s.routine=? AND p.day=?""",r.id,day.toEpochDay().toString())==0L)
            exec("INSERT INTO routine_skips VALUES(?,?)",r.id,day.toEpochDay())
        } else exec("DELETE FROM routine_skips WHERE routine=? AND day=?",r.id,day.toEpochDay())
    }
    fun saveHabit(h: Habit) {
        require(h.valid())
        if(h.revision==0L){
            check(count("SELECT count(*) FROM habits")<64)
            exec("INSERT INTO habits VALUES(?,1,?,?)",h.id,h.title,h.goal.name)
        }else{
            exec("UPDATE habits SET title=?,goal=?,revision=revision+1 WHERE id=? AND revision=?",
                h.title,h.goal.name,h.id,h.revision)
            checkChanged()
        }
        // Reordering must not detach suggestions. Restore only retained, visible IDs.
        val saved=mutableListOf<Pair<String,String>>()
        rows("""SELECT r.id,r.suggestion FROM routines r JOIN habit_actions a ON r.suggestion=a.id
            WHERE a.habit=?""",h.id).use { c -> while(c.moveToNext()) saved.add(c.getString(0) to c.getString(1)) }
        db.delete("habit_actions","habit=?",arrayOf(h.id))
        h.actions.forEachIndexed { i,a -> exec("INSERT INTO habit_actions VALUES(?,?,?,?,?)",
            a.id,h.id,a.label,flag(a.visible),i) }
        climb.configure(h)
        for((r,action) in saved) if(h.actions.any{it.id==action && it.visible})
            exec("UPDATE routines SET suggestion=? WHERE id=?",action,r)
    }
    fun tap(action: String, day: LocalDate, activity: String? = null, id: String = calendarId()) {
        require(day.year in 1900..2100 && day<=LocalDate.now())
        check(count("SELECT count(*) FROM habit_taps")<100000 &&
            count("SELECT count(*) FROM habit_taps WHERE day=?",day.toEpochDay().toString())<256)
        if (activity!=null) check(count("SELECT count(*) FROM plans WHERE id=? AND task=0 AND done=1 AND day=?",
            activity,day.toEpochDay().toString())==1L)
        exec("""INSERT INTO habit_taps(id,habit,action,label,goal,day,stamp,activity,from_session)
            SELECT ?,h.id,a.id,a.label,h.goal,?,?,?,? FROM habit_actions a JOIN habits h ON a.habit=h.id
            WHERE a.id=? AND a.visible=1""",id,day.toEpochDay(),if(day==LocalDate.now()) System.currentTimeMillis() else 0L,
            activity,flag(activity!=null),action)
        checkChanged()
        climb.record(id)
    }
    fun removeTap(event: HabitTap) {
        climb.remove(event.id,event.habit,event.day)
    }
    fun link(event: HabitTap, activity: String?) {
        if(activity!=null) check(count("""SELECT count(*) FROM plans WHERE id=? AND task=0 AND done=1
            AND (day=? OR (starts>=0 AND ends>=0 AND starts>ends AND day=?))""",activity,
            event.day.toEpochDay().toString(),event.day.minusDays(1).toEpochDay().toString())==1L)
        exec("UPDATE habit_taps SET activity=?,from_session=0 WHERE id=? AND activity IS ?",activity,event.id,event.activity)
        checkChanged()
    }
    fun updateSession(p: PlanItem) {
        if(p.routineId!=null){
            check(count("SELECT count(*) FROM routines WHERE id=? AND first_day<=?",p.routineId,p.day.toEpochDay().toString())==1L)
            exec("DELETE FROM routine_skips WHERE routine=? AND day=?",p.routineId,p.day.toEpochDay())
        }
        db.delete("session_details","activity=?",arrayOf(p.id))
        if(p.routineId!=null || p.steps.isNotEmpty())
            exec("INSERT INTO session_details VALUES(?,?,?,?,?)",p.id,p.routineId,p.cue,p.steps,p.checked)
        if(!p.done) exec("UPDATE habit_taps SET activity=NULL,from_session=0 WHERE activity=?",p.id)
        else {
            val day=p.day.toEpochDay()
            val moved=climb.moving(p.id,day)
            exec("UPDATE habit_taps SET day=?,stamp=0 WHERE activity=? AND from_session=1 AND day<>?",day,p.id,day)
            climb.moved(moved,day)
            exec("UPDATE habit_taps SET activity=NULL WHERE activity=? AND from_session=0 AND day NOT IN (?,?)",
                p.id,day,p.lastTapDay.toEpochDay())
            check(count("SELECT count(*) FROM habit_taps WHERE day=?",day.toString())<=256)
        }
    }
    /** Never run the generic save path for a move. Preserve skips, work, steps and links. */
    fun move(session: Moving, review: MoveReview, signal: CancellationSignal) {
        val fresh=PlanningData(db,signal).move(session.original,review.choice,session.zone)
        if(!review.conflicts.unchanged(fresh.conflicts) || fresh.item!=review.item)
            throw MoveBlocked("The schedule changed. Review the move again.")
        val item=fresh.item
        exec("""UPDATE plans SET day=?,starts=?,ends=?,revision=revision+1
                WHERE id=? AND revision=? AND task=? AND done=0""",
            item.day.toEpochDay(),item.start,item.end,item.id,item.revision,flag(item.task))
        checkChanged()
    }

    fun unlink(plan: String) {
        check(db.delete("plan_origins","plan=?",arrayOf(plan)) == 1)
    }

    fun save(p: PlanItem,choice: SessionChoice=SessionChoice(),delete: Boolean=false) {
        // Finishing a timed plan through a second route would leave a stranded timer.
        if(!delete && !p.task && p.revision>0) timer()?.takeIf{it.source==p.id}?.let { active ->
            require((!p.done && p.day==active.day) || choice.timer==active.id)
        }
        val finishing=!delete && p.task && p.done &&
            (p.revision==0L || count("SELECT count(*) FROM plans WHERE id=? AND done=0",p.id)==1L)
        Planner(db,checkpoints).write(p,delete)
        if(delete) return
        if(finishing) {
            if(choice.keepIndependent) exec("UPDATE routines SET task=NULL,revision=revision+1 WHERE task=?",p.id)
            else exec("UPDATE routines SET paused=1,revision=revision+1 WHERE task=? AND paused=0",p.id)
        }
        require(choice.newAction==null || choice.existingTap==null)
        choice.newAction?.let { tap(it,p.day,p.id) }
        choice.existingTap?.let { id ->
            require(!p.task && p.done)
            exec("UPDATE habit_taps SET activity=?,from_session=0 WHERE id=? AND activity IS NULL AND day IN (?,?)",
                p.id,id,p.day.toEpochDay(),p.lastTapDay.toEpochDay())
            checkChanged()
        }
        choice.timer?.let { id ->
            val active=checkNotNull(timer())
            require(!p.task && p.done && !active.running && active.id==id &&
                (active.source==null || active.source==p.id))
            stopTimer(id)
        }
    }
    fun setTimer(t: SessionTimer, create: Boolean) {
        require(t.day.year in 1900..2100 && t.title.isNotBlank() && t.title.safeCalendarText(512))
        if(create && t.source!=null) check(count(
            "SELECT count(*) FROM plans WHERE id=? AND day=? AND task=0 AND done=0",
            t.source,t.day.toEpochDay().toString())==1L)
        if (create) exec("INSERT INTO session_timer VALUES(1,?,?,?,?,?,?,?,?,?)",t.id,t.title,t.day.toEpochDay(),
            t.routine,t.task?.id,t.source,t.accumulated,t.since,t.wall)
        else {
            exec("UPDATE session_timer SET accumulated=?,since_tick=?,wall=? WHERE slot=1 AND id=?",
                t.accumulated,t.since,t.wall,t.id)
            checkChanged()
        }
        exec("INSERT OR REPLACE INTO timer_context VALUES(1,?,?,?)",t.started,t.boot,flag(t.uncertain))
    }
    fun stopTimer(id: String) {
        check(db.delete("session_timer","id=?",arrayOf(id))==1)
    }
    fun validate(signal: CancellationSignal) {
        val early = LocalDate.of(1900,1,1).toEpochDay()
        val late = LocalDate.of(2100,12,31).toEpochDay()
        val bad="""SELECT 1 WHERE (SELECT count(*) FROM routines)>64 OR (SELECT count(*) FROM habits)>64
            OR (SELECT count(*) FROM habit_actions)>192 OR (SELECT count(*) FROM habit_taps)>100000
            OR (SELECT count(*) FROM routine_skips)>20000 OR (SELECT count(*) FROM routine_schedules)>20000
            UNION ALL SELECT 1 FROM routine_schedules WHERE since_day NOT BETWEEN ($early-6) AND $late
              OR (since_day+4)%7<>0
            UNION ALL SELECT 1 FROM routines r WHERE NOT EXISTS
              (SELECT 1 FROM routine_schedules WHERE routine=r.id AND since_day<=r.first_day)
            UNION ALL SELECT 1 FROM habits WHERE length(CAST(title AS BLOB)) NOT BETWEEN 1 AND 256 OR revision<1
            UNION ALL SELECT 1 FROM habit_actions WHERE length(CAST(label AS BLOB)) NOT BETWEEN 1 AND 192
            UNION ALL SELECT 1 FROM routines r LEFT JOIN plans p ON p.id=r.task
              WHERE (r.task IS NOT NULL AND coalesce(p.task,0)<>1) OR first_day NOT BETWEEN $early AND $late
              OR length(CAST(r.title AS BLOB)) NOT BETWEEN 1 AND 512 OR length(CAST(steps AS BLOB))>1024
              OR r.revision<1 OR r.starts NOT BETWEEN -1 AND 1439 OR r.ends NOT BETWEEN -1 AND 1439
            UNION ALL SELECT 1 FROM habit_taps GROUP BY day HAVING count(*)>256
            UNION ALL SELECT 1 FROM habit_taps h LEFT JOIN plans p ON p.id=h.activity
              WHERE h.day NOT BETWEEN $early AND $late OR length(CAST(label AS BLOB)) NOT BETWEEN 1 AND 192
              OR h.goal NOT IN ('BUILD','REDUCE','MONITOR','STOP') OR h.stamp<0
              OR (h.activity IS NOT NULL AND (p.id IS NULL OR p.task<>0 OR p.done<>1
                OR (h.day<>p.day AND NOT (p.ends>=0 AND p.starts>p.ends AND h.day=p.day+1))))
            UNION ALL SELECT 1 FROM session_details s LEFT JOIN plans p ON p.id=s.activity
              LEFT JOIN routines r ON s.routine=r.id WHERE p.id IS NULL OR p.task<>0 OR p.day<r.first_day
              OR length(CAST(s.cue AS BLOB))>512 OR length(CAST(s.steps AS BLOB))>1024
              OR (p.done=0 AND (s.cue<>'' OR s.checked<>0))
              OR (s.checked>0 AND s.steps='') OR (s.routine IS NULL AND s.cue<>'')
            UNION ALL SELECT 1 FROM routine_skips WHERE day NOT BETWEEN $early AND $late
            UNION ALL SELECT 1 FROM session_timer t LEFT JOIN plans a ON a.id=t.source
              LEFT JOIN plans p ON p.id=t.task WHERE (t.task IS NOT NULL AND coalesce(p.task,0)<>1)
              OR (t.source IS NOT NULL AND (a.id IS NULL OR a.done<>0 OR a.task<>0 OR a.day<>t.day))
            UNION ALL SELECT 1 FROM session_timer WHERE day NOT BETWEEN $early AND $late OR since_tick < -1
              OR length(CAST(title AS BLOB)) NOT BETWEEN 1 AND 512 LIMIT 1"""
        db.rawQuery(bad,emptyArray<String>(),signal).use { check(!it.moveToFirst()) }
        check(count("""SELECT count(*) FROM timer_context WHERE typeof(boot)<>'integer'
            OR boot NOT BETWEEN -1 AND 2147483647 OR typeof(started)<>'integer'
            OR started NOT BETWEEN 0 AND 4133980800000 OR uncertain NOT IN (0,1)""")==0L)
        check(count("""SELECT count(*) FROM solar_place WHERE typeof(latitude)<>'real' OR typeof(longitude)<>'real'
            OR typeof(zone)<>'text' OR length(CAST(zone AS BLOB)) NOT BETWEEN 1 AND 128""")==0L)
        check(count("SELECT count(*) FROM routine_sun WHERE typeof(minutes)<>'integer' OR length(event)>5")==0L)
        place()
        val (rules,habits)=definitions(signal)
        check(rules.all { it.valid() } && habits.all { it.valid() })
    }
}
