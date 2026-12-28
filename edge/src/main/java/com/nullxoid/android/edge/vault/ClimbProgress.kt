package com.nullxoid.android.edge.vault

import java.time.LocalDate

internal enum class Outcome(val label:String) {
    WIN("Day on track"), HOLD("Partial effort"), RESET("Setback"), OBSERVE("Observation");
    fun fits(goal:HabitGoal) = (this==OBSERVE)==(goal==HabitGoal.MONITOR)
}

internal data class ClimbTarget(val habit:String,val goal:HabitGoal,val tap:String?=null,
    val revision:Long?=null,val star:String?=null)
internal data class ClimbPoint(val step:Int,val day:LocalDate,val tap:String)
internal data class Progress(val current:Int?,val best:Int?,val total:Int,val events:Int,
    val points:List<ClimbPoint>,val pending:LocalDate?,val last:Outcome?,val date:LocalDate?)

/** One series, ordered by recorded local date and binary ID. Keep at most five points. */
internal class ClimbProgress(private val goal:HabitGoal, prefix:Progress?=null) {
    // Observation series never reset. Their hidden run length equals the observed day count.
    private var current=prefix?.current ?: prefix?.total ?: 0
    private var best=prefix?.best ?: current
    private var total=prefix?.total ?: 0
    private var events=prefix?.events ?: 0
    private val points=prefix?.points.orEmpty().toMutableList()
    private var pending=prefix?.pending
    private var last=prefix?.last
    private var date=prefix?.date
    private var day:LocalDate?=null
    private var count=0
    private var win:String?=null
    private var reset=false
    private var chosen:Pair<String,Outcome>?=null

    fun add(d:LocalDate,id:String,kind:Outcome,picked:Boolean=false):Boolean {
        require(kind.fits(goal))
        if(day!=d) {
            require(day==null || d>day)
            finishDay()
            if(pending!=null)return false
            day=d
        }
        count++
        when(kind) {
            Outcome.WIN,Outcome.OBSERVE -> if(win==null) win=id
            Outcome.RESET -> reset=true
            Outcome.HOLD -> Unit
        }
        if(picked) {
            check(chosen==null && (kind==Outcome.WIN || kind==Outcome.RESET))
            chosen=id to kind
        }
        return true
    }
    /** Same reducer for a SQL daily summary and the event-by-event reference path. */
    fun addDay(d:LocalDate,events:Int,firstWin:String?,hasReset:Boolean,pick:Pair<String,Outcome>?):Boolean {
        check(day==null && pending==null && (date==null || d>date) && events>0)
        day=d
        count=events
        win=firstWin
        reset=hasReset
        chosen=pick
        finishDay()
        return pending==null
    }
    private fun finishDay(){
        val d=day ?: return
        day=null
        val mixed=win!=null && reset
        if(mixed && chosen==null){pending=d;return}
        val kind=when {
            mixed -> checkNotNull(chosen).second
            goal==HabitGoal.MONITOR -> Outcome.OBSERVE
            win!=null -> Outcome.WIN
            reset -> Outcome.RESET
            else -> Outcome.HOLD
        }
        if(kind==Outcome.RESET) current=0
        if(kind==Outcome.WIN || kind==Outcome.OBSERVE){
            current++
            total++
            if(current>best){
                best=current
                if(best in milestones) points+=ClimbPoint(best,d,checkNotNull(chosen?.first ?: win))
            }
        }
        last=kind
        date=d
        events+=count
        count=0
        win=null
        reset=false
        chosen=null
    }
    fun result():Progress {
        finishDay()
        val measure=goal!=HabitGoal.MONITOR
        return Progress(current.takeIf{measure},best.takeIf{measure},total,events,points.toList(),pending,last,date)
    }
    companion object { val milestones=listOf(1,7,30,100,365) }
}
