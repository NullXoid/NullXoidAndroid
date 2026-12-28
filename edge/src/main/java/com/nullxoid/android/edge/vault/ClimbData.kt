package com.nullxoid.android.edge.vault

import android.database.Cursor
import android.os.CancellationSignal
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.time.LocalDate
import java.time.ZoneId

internal data class ClimbNote(val tap:String,val revision:Long,val body:String,val again:Boolean)
internal data class ClimbStar(val id:String,val entry:String,val title:String,val day:Long,val revision:Long)
internal data class ClimbRow(val id:String,val day:LocalDate,val label:String,val kind:Outcome?,val note:Boolean,val linked:Boolean)
internal data class ClimbView(val target:ClimbTarget,val version:Long,val progress:Progress,
    val history:List<ClimbRow>,val more:Boolean,val choices:List<ClimbRow>,val picked:ClimbRow?,
    val selected:ClimbRow?,val note:ClimbNote?,val reminder:ClimbNote?,val star:ClimbStar?,
    val goals:List<HabitGoal>,val today:LocalDate,val zone:ZoneId)
internal data class ClimbMove(val habit:String,val goal:String,val day:Long)

/** The caller supplies one authenticated screen read or one fenced calendar transaction. */
internal class ClimbData(private val db:SQLiteDatabase,private val signal:CancellationSignal,
                         private val version:Long=0,private val checkpoints:ClimbCheckpoints?=null) {
    private fun rows(sql:String,vararg args:String)=db.rawQuery(sql,arrayOf(*args),signal)
    private fun exec(sql:String,vararg args:Any?)=db.execSQL(sql,arrayOf<Any?>(*args))
    private fun exists(sql:String,vararg args:String)=rows(sql,*args).use { it.moveToFirst() }
    private fun changed()=check(exists("SELECT 1 WHERE changes()=1"))

    fun rules()=buildMap {
        rows("SELECT action,kind FROM climb_rules LIMIT 192").use { c ->
            while(c.moveToNext()) put(c.getString(0),Outcome.valueOf(c.getString(1)))
        }
    }
    fun configure(h:Habit) {
        for(a in h.actions) a.outcome?.let { exec("INSERT INTO climb_rules VALUES(?,?)",a.id,it.name) }
    }
    fun checkAction(h:Habit,a:HabitAction) {
        check(exists("""SELECT 1 FROM habit_actions a JOIN habits h ON a.habit=h.id
            LEFT JOIN climb_rules r ON a.id=r.action WHERE h.id=? AND h.revision=? AND h.goal=?
            AND a.id=? AND a.visible=1 AND coalesce(r.kind,'')=?""",
            h.id,h.revision.toString(),h.goal.name,a.id,a.outcome?.name.orEmpty()))
    }
    fun progress(habit:String,goal:HabitGoal,through:LocalDate=LocalDate.now()):Progress {
        signal.throwIfCanceled()
        val end=through.toEpochDay()
        val start=checkpoints?.nearest(habit,goal,end)
        if(start!=null && (start.key==end || start.value.pending!=null)) return start.value
        val fold=ClimbProgress(goal,start?.value)
        val cache=checkpoints?.takeUnless { db.inTransaction() }
        // Fold one row per classified date. MIN uses the same binary ID order as the history index.
        rows("""SELECT t.day,count(*),
                min(CASE WHEN o.kind IN ('WIN','OBSERVE') THEN t.id END),
                max(o.kind='RESET'),max(p.tap),max(CASE WHEN p.tap IS NOT NULL THEN o.kind END)
            FROM habit_taps t INDEXED BY climb_history JOIN climb_outcomes o ON o.tap=t.id
            LEFT JOIN climb_picks p ON p.tap=t.id
            WHERE t.habit=? AND t.goal=? AND t.day>? AND t.day<=?
            GROUP BY t.day ORDER BY t.day""",
            habit,goal.name,(start?.key ?: Long.MIN_VALUE).toString(),end.toString()).use { c ->
            while(c.moveToNext()) {
                signal.throwIfCanceled()
                val day=c.getLong(0)
                val pick=if(c.isNull(4))null else c.getString(4) to Outcome.valueOf(c.getString(5))
                if(!fold.addDay(LocalDate.ofEpochDay(day),c.getInt(1),c.getString(2),c.getInt(3)==1,pick))break
                if(c.position%16==15)cache?.save(habit,goal,day,fold.result())
            }
        }
        signal.throwIfCanceled()
        return fold.result().also { cache?.save(habit,goal,end,it) }
    }
    private fun clearDay(m:ClimbMove) {
        checkpoints?.invalidate(m)
        exec("DELETE FROM climb_picks WHERE habit=? AND goal=? AND day=?",m.habit,m.goal,m.day)
    }
    private fun refreshLinks(habit:String,goal:String,changed:Long) {
        if(!exists("SELECT 1 FROM climb_stars LIMIT 1"))return
        val links=buildList {
            rows("""SELECT s.tap,s.step,t.day FROM climb_stars s JOIN habit_taps t ON t.id=s.tap
                WHERE t.habit=? AND t.goal=?""",habit,goal).use { c ->
                while(c.moveToNext()) add(ClimbPoint(c.getInt(1),LocalDate.ofEpochDay(c.getLong(2)),c.getString(0)))
            }
        }
        if(links.isEmpty())return
        val last=links.maxOf { it.day }
        if(changed>last.toEpochDay())return
        val result=progress(habit,HabitGoal.valueOf(goal),last)
        for(link in links) if(link !in result.points && (result.pending==null || link.day<result.pending))
            exec("DELETE FROM climb_stars WHERE tap=?",link.tap)
    }
    private fun whereTap(id:String)=rows("SELECT habit,goal,day FROM habit_taps WHERE id=?",id).use {
        check(it.moveToFirst())
        ClimbMove(it.getString(0),it.getString(1),it.getLong(2))
    }
    fun record(id:String) {
        exec("""INSERT INTO climb_outcomes SELECT t.id,r.kind FROM habit_taps t
            JOIN climb_rules r ON t.action=r.action WHERE t.id=?""",id)
        if(exists("SELECT 1 WHERE changes()=1")){
            val m=whereTap(id)
            clearDay(m)
            refreshLinks(m.habit,m.goal,m.day)
        }
    }
    fun remove(id:String,habit:String,day:LocalDate) {
        val m=whereTap(id)
        check(m.habit==habit && m.day==day.toEpochDay())
        if(exists("SELECT 1 FROM climb_outcomes WHERE tap=?",id))clearDay(m)
        exec("DELETE FROM habit_taps WHERE id=?",id)
        changed()
        refreshLinks(m.habit,m.goal,m.day)
    }
    fun moving(activity:String,day:Long)=buildList {
        rows("""SELECT DISTINCT t.habit,t.goal,t.day FROM habit_taps t JOIN climb_outcomes o ON o.tap=t.id
            WHERE t.activity=? AND t.from_session=1 AND t.day<>?""",activity,day.toString()).use { c ->
            while(c.moveToNext())add(ClimbMove(c.getString(0),c.getString(1),c.getLong(2)))
        }
    }
    fun moved(old:List<ClimbMove>,day:Long) {
        for(m in old) { clearDay(m);clearDay(m.copy(day=day)) }
        for((series,changes) in old.groupBy { it.habit to it.goal })
            refreshLinks(series.first,series.second,minOf(day,changes.minOf { it.day }))
    }

    private fun note(tap:String,onlyReusable:Boolean=false):ClimbNote? {
        val filter=if(onlyReusable)" AND again=1" else ""
        return rows("SELECT revision,body,again FROM climb_notes WHERE tap=?"+filter,tap).use {
            if(!it.moveToFirst())null else ClimbNote(tap,it.getLong(0),it.getString(1),it.getInt(2)==1)
        }
    }
    private val starColumns="SELECT s.id,s.entry,s.title,s.day,j.revision FROM stars s JOIN journal j ON s.entry=j.entry "
    private fun Cursor.star()=ClimbStar(getString(0),getString(1),getString(2),getLong(3),getLong(4))
    fun stars(before:ClimbStar?=null):List<ClimbStar> = buildList {
        val args=if(before==null)emptyArray() else arrayOf(before.day.toString(),before.entry)
        rows(starColumns+"WHERE NOT EXISTS(SELECT 1 FROM climb_stars l WHERE l.star=s.id) "+
            (if(before==null)"" else "AND (s.day,s.entry)<(?,?) ")+
            "ORDER BY s.day DESC,s.entry DESC LIMIT 33",*args).use { c ->while(c.moveToNext())add(c.star()) }
    }
    private fun linkedStar(tap:String):ClimbStar? =
        rows(starColumns+"JOIN climb_stars l ON l.star=s.id WHERE l.tap=?",tap).use { if(it.moveToFirst())it.star() else null }

    fun destination(point:SkyPoint):Destination.Calendar? {
        rows("""SELECT t.habit,t.goal,t.id,t.day,l.step FROM climb_stars l JOIN habit_taps t ON t.id=l.tap
            JOIN stars s ON s.id=l.star WHERE l.star=? AND s.entry=? AND s.title=? AND s.day=?""",
            point.id,point.cursor.entry,point.title,point.cursor.stamp.toString()).use { c ->
            if(!c.moveToFirst())return null
            val target=ClimbTarget(c.getString(0),HabitGoal.valueOf(c.getString(1)),c.getString(2),star=point.id)
            val day=LocalDate.ofEpochDay(c.getLong(3))
            val match=ClimbPoint(c.getInt(4),day,c.getString(2))
            if(match !in progress(target.habit,target.goal).points)return null
            return Destination.Calendar(day,2,climb=target)
        }
    }

    private fun history(t:ClimbTarget,filter:String,args:Array<String>,limit:Int,latest:Boolean=false)=buildList {
        val order=if(latest)"t.rowid DESC" else "t.day DESC,t.id DESC"
        rows("""SELECT t.id,t.day,t.label,o.kind,n.tap,t.activity FROM habit_taps t
            LEFT JOIN climb_outcomes o ON t.id=o.tap LEFT JOIN climb_notes n ON n.tap=t.id
            WHERE t.habit=? AND t.goal=? $filter ORDER BY $order LIMIT $limit""",t.habit,t.goal.name,*args).use { c ->
            while(c.moveToNext())add(ClimbRow(c.getString(0),LocalDate.ofEpochDay(c.getLong(1)),c.getString(2),
                if(c.isNull(3))null else Outcome.valueOf(c.getString(3)),!c.isNull(4),!c.isNull(5)))
        }
    }
    fun read(t:ClimbTarget,before:ClimbRow?=null,show:LocalDate=LocalDate.now()):ClimbView {
        val zone=ZoneId.systemDefault()
        val today=LocalDate.now(zone)
        val p=progress(t.habit,t.goal,today)
        val list=if(before==null)history(t,"",emptyArray(),33)
            else history(t,"AND (t.day,t.id)<(?,?)",arrayOf(before.day.toEpochDay().toString(),before.id),33)
        val choices=p.pending?.let {
            history(t,"AND t.day=? AND o.kind IN ('WIN','RESET')",arrayOf(it.toEpochDay().toString()),256)
        }.orEmpty()
        val selected=t.tap?.let { history(t,"AND t.id=?",arrayOf(it),1).single() }
        val entry=t.tap?.let { note(it) }
        if(t.revision!=null) check(entry?.revision==t.revision)
        val linked=t.tap?.takeIf { id->p.points.any{it.tap==id} }?.let { linkedStar(it) }
        if(t.star!=null)check(linked?.id==t.star)
        val reminder=if(t.tap==null && p.pending==null && p.last==Outcome.RESET && p.date==today && show==today)
            p.points.asReversed().sortedByDescending{ it.step==7 }.filter { it.day<today }.firstNotNullOfOrNull{note(it.tap,true)}
            else null
        val goals=HabitGoal.entries.filter {
            exists("SELECT 1 FROM habit_taps INDEXED BY climb_history WHERE habit=? AND goal=? LIMIT 1",t.habit,it.name)
        }.sortedBy { it.name }
        val recent=history(t,"AND t.day=?",arrayOf(show.toEpochDay().toString()),1,latest=true).firstOrNull()
        return ClimbView(t,version,p,list.take(32),list.size>32,choices,recent,selected,entry,reminder,linked,goals,today,zone)
    }

    fun fresh(view:ClimbView) {
        check(view.version==version && view.zone==ZoneId.systemDefault() && view.today==LocalDate.now())
    }
    fun resolve(view:ClimbView,row:ClimbRow) {
        fresh(view)
        check(row in view.choices && row.day==view.progress.pending)
        val t=view.target
        check(progress(t.habit,t.goal).pending==row.day)
        check(row in history(t,"AND t.day=? AND o.kind IN ('WIN','RESET')",arrayOf(row.day.toEpochDay().toString()),256))
        exec("INSERT INTO climb_picks VALUES(?,?,?,?)",t.habit,t.goal.name,row.day.toEpochDay(),row.id)
        val day=row.day.toEpochDay()
        checkpoints?.invalidate(ClimbMove(t.habit,t.goal.name,day))
        refreshLinks(t.habit,t.goal.name,day)
    }
    fun classify(view:ClimbView,kind:Outcome?) {
        fresh(view)
        val row=checkNotNull(view.selected)
        val m=whereTap(row.id)
        check(row.day<=view.today && m.goal==view.target.goal.name && m.habit==view.target.habit)
        require(kind==null || kind.fits(view.target.goal))
        clearDay(m)
        if(kind!=row.kind)exec("UPDATE climb_notes SET again=0,revision=revision+1 WHERE tap=? AND again=1",row.id)
        if(kind!=Outcome.WIN && kind!=Outcome.OBSERVE)exec("DELETE FROM climb_stars WHERE tap=?",row.id)
        if(kind==null)exec("DELETE FROM climb_outcomes WHERE tap=?",row.id)
        else exec("INSERT INTO climb_outcomes VALUES(?,?) ON CONFLICT(tap) DO UPDATE SET kind=excluded.kind",row.id,kind.name)
        refreshLinks(m.habit,m.goal,m.day)
    }
    fun saveNote(view:ClimbView,body:String?,again:Boolean) {
        fresh(view)
        val tap=checkNotNull(view.selected).id
        val old=view.note
        check(note(tap)==old)
        require(!again || view.target.goal!=HabitGoal.MONITOR && view.progress.points.any { it.tap==tap })
        if(body==null) {
            exec("DELETE FROM climb_notes WHERE tap=? AND revision=?",tap,checkNotNull(old).revision)
        } else {
            require(body.isNotBlank() && body.safeCalendarText(2048))
            if(old==null){
                check(!exists("SELECT 1 FROM climb_notes LIMIT 1 OFFSET 9999"))
                exec("INSERT INTO climb_notes VALUES(?,1,?,?)",tap,body,if(again)1 else 0)
            } else exec("UPDATE climb_notes SET revision=revision+1,body=?,again=? WHERE tap=? AND revision=?",
                body,if(again)1 else 0,tap,old.revision)
        }
        changed()
    }
    fun link(view:ClimbView,star:ClimbStar?) {
        fresh(view)
        val tap=checkNotNull(view.selected).id
        val point=progress(view.target.habit,view.target.goal).points.single { it.tap==tap }
        check(linkedStar(tap)==view.star)
        if(star==null)exec("DELETE FROM climb_stars WHERE tap=? AND star=?",tap,checkNotNull(view.star).id)
        else {
            check(view.star==null && view.progress.pending==null)
            check(rows(starColumns+"WHERE s.id=?",star.id).use{ it.moveToFirst() && it.star()==star })
            exec("INSERT INTO climb_stars VALUES(?,?,?)",tap,star.id,point.step)
        }
        changed()
    }
    fun validate() {
        check(!exists("""SELECT 1 FROM climb_rules r JOIN habit_actions a ON r.action=a.id JOIN habits h ON a.habit=h.id
            WHERE a.visible<>1 OR (h.goal='MONITOR')<>(r.kind='OBSERVE')
            UNION ALL SELECT 1 FROM climb_outcomes o JOIN habit_taps t ON t.id=o.tap
            WHERE (t.goal='MONITOR')<>(o.kind='OBSERVE')
            UNION ALL SELECT 1 FROM climb_picks p JOIN habit_taps t ON t.id=p.tap JOIN climb_outcomes o ON o.tap=t.id
            WHERE p.habit<>t.habit OR p.goal<>t.goal OR p.day<>t.day OR o.kind NOT IN ('WIN','RESET')
            OR NOT EXISTS(SELECT 1 FROM habit_taps b JOIN climb_outcomes k ON k.tap=b.id
                WHERE b.habit=p.habit AND b.goal=p.goal AND b.day=p.day AND k.kind IN ('WIN','RESET') AND k.kind<>o.kind)
            UNION ALL SELECT 1 FROM climb_notes WHERE length(trim(body))=0
            UNION ALL SELECT 1 WHERE (SELECT count(*) FROM climb_notes)>10000 OR (SELECT count(*) FROM climb_stars)>1280
            UNION ALL SELECT 1 FROM climb_stars s JOIN climb_outcomes o ON o.tap=s.tap LEFT JOIN stars j ON j.id=s.star
            LEFT JOIN journal e ON e.entry=j.entry WHERE o.kind NOT IN ('WIN','OBSERVE') OR e.entry IS NULL
            UNION ALL SELECT 1 FROM climb_stars s JOIN habit_taps t ON t.id=s.tap GROUP BY t.habit,t.goal,s.step HAVING count(*)>1
            LIMIT 1"""))
        rows("""SELECT t.habit,t.goal,t.day,l.tap,l.step FROM climb_stars l JOIN habit_taps t ON t.id=l.tap
            ORDER BY t.habit,t.goal""").use { c ->
            val projections=mutableMapOf<Pair<String,HabitGoal>,Progress>()
            while(c.moveToNext()){
                val key=c.getString(0) to HabitGoal.valueOf(c.getString(1))
                val p=projections.getOrPut(key){progress(key.first,key.second,LocalDate.of(2100,12,31))}
                val point=ClimbPoint(c.getInt(4),LocalDate.ofEpochDay(c.getLong(2)),c.getString(3))
                check(point in p.points || p.pending!=null && point.day>=p.pending)
            }
        }
    }
}
