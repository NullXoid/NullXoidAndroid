package com.nullxoid.android.edge.vault

import java.time.DayOfWeek
import java.time.LocalDate
import java.util.UUID

internal fun calendarId() = UUID.randomUUID().toString()
internal fun String.safeCalendarText(bytes: Int) = '\u0000' !in this && toByteArray().size <= bytes
internal fun cleanSteps(text: String) = text.safeCalendarText(1024) &&
    (text.isEmpty() || (text.lines().size <= 8 && text.lines().none { it.isBlank() }))
internal fun LocalDate.weekStart(): LocalDate = minusDays((dayOfWeek.value % 7).toLong())
internal fun DayOfWeek.flag(): Int = 1 shl (value % 7)

internal enum class HabitGoal(val label: String, val defaults: List<String>) {
    BUILD("Build", listOf("I did it", "I made a start", "I tried a new way")),
    MONITOR("Monitor", listOf("I noticed the urge", "I put it off", "I did it")),
    REDUCE("Reduce", listOf("I chose an alternative", "I delayed it", "I did it")),
    STOP("Stop", listOf("I resisted the urge", "I caught myself doing it", "I did it"))
}
internal data class HabitAction(val label: String, val visible: Boolean = true, val id: String = calendarId(), val outcome:Outcome? = null)
internal data class Habit(val title: String = "", val goal: HabitGoal = HabitGoal.BUILD,
    val actions: List<HabitAction> = goal.defaults.map { HabitAction(it) }, val id: String = calendarId(),
    val revision: Long = 0) {
    fun valid(): Boolean {
        val shown = actions.filter { it.visible }
        return title.isNotBlank() && title.safeCalendarText(256) && actions.size == 3 && shown.isNotEmpty() &&
            actions.distinctBy { it.id }.size == 3 && actions.all { (it.outcome==null || (it.visible && it.outcome.fits(goal))) && it.label.isNotBlank() && it.label.safeCalendarText(192) } &&
            shown.distinctBy { it.label.trim().lowercase() }.size == shown.size
    }
}
internal data class HabitTap(val id: String, val habit: String, val action: String, val label: String,
    val goal: String, val day: LocalDate, val stamp: Long, val activity: String?, val fromSession: Boolean)

internal val PlanItem.lastTapDay: LocalDate get() = if (time.overnight()) day.plusDays(1) else day
internal fun PlanItem.coversTap(date: LocalDate) = !task && done && (date == day || date == lastTapDay)

internal fun suggestedTap(available: List<HabitTap>, action: String?, selectedId: String?,
                          editingLog: Boolean): SessionChoice {
    if (selectedId != null && available.any { it.id == selectedId }) return SessionChoice(existingTap = selectedId)
    if (editingLog || action == null) return SessionChoice()
    val matches = available.filter { it.action == action }
    return when (matches.size) {
        0 -> SessionChoice(newAction = action)
        1 -> SessionChoice(existingTap = matches.single().id)
        else -> SessionChoice() // Multiple matches require an explicit selection.
    }
}
internal data class Routine(val title: String = "", val first: LocalDate = LocalDate.now(), val target: Int = 3,
    val mask: Int = 0, val start: Int = -1, val end: Int = -1, val task: TaskRef? = null,
    val action: String? = null, val steps: String = "", val paused: Boolean = false,
    val id: String = calendarId(), val revision: Long = 0, val sun: SunRule? = null) {
    val fixed get() = mask != 0
    fun valid() = title.isNotBlank() && title.safeCalendarText(512) && first.year in 1900..2100 &&
        target in 1..14 && mask in 0..127 && cleanSteps(steps) && PlanTime(start,end).validActivity()
    fun due(day: LocalDate) = day >= first && (mask and day.dayOfWeek.flag()) != 0
    fun session(day: LocalDate, logged: Boolean = true) = PlanItem(day,title,start=start,end=end,
        done=logged,linkedTask=task?.takeUnless { it.done },routineId=id,steps=steps)
}
internal data class RoutineScore(val credit: Int, val goal: Int, val minutes: Int, val sessions: Int,
    val untimed: Int, val skips: Int)
internal data class SessionTimer(val id: String, val title: String, val day: LocalDate, val routine: String?,
    val task: TaskRef?, val source: String?, val accumulated: Long, val since: Long, val wall: Long,
    val started: Long = wall, val boot: Int = -1, val uncertain: Boolean = false) {
    val running get() = since >= 0
    fun checkedBoot(current: Int) = if(running && (current<0 || boot!=current)) copy(uncertain=true) else this
    fun interrupted(tick: Long, now: Long) = running && (uncertain || tick < since ||
        kotlin.math.abs((now - wall) - (tick - since)) > 120000L)
    fun elapsed(tick: Long, now: Long): Long = (accumulated +
        if (!running || interrupted(tick, now)) 0L else tick - since).coerceIn(0L,86400000L)
    fun pause(tick: Long, now: Long) = copy(accumulated=elapsed(tick,now),since=-1L,wall=now,
        uncertain=uncertain || interrupted(tick,now))
    fun resume(tick: Long, now: Long) = copy(since=tick,wall=now)
}
internal data class CalendarWeek(val first: LocalDate, val items: List<PlanItem>, val routines: List<Routine>,
    val habits: List<Habit>, val events: List<HabitTap>, val skipped: Set<Pair<String,LocalDate>>,
    val cues: Map<String,String>, val timer: SessionTimer?,
    val previousOvernight: List<PlanItem> = emptyList(), val nextDayEvents: List<HabitTap> = emptyList(),
    val schedules: Map<String,Pair<Int,Int>> = emptyMap(),
    val place: SolarPlace? = null, val priorities: Set<String> = emptySet()) {
    fun newSession(r: Routine,day: LocalDate,logged: Boolean=true): PlanItem {
        val base=r.session(day,logged)
        val relative=r.sun ?: return base
        val instant=relative.resolve(day,place) ?: return base.copy(start=-1,end=-1)
        // Store only the explicitly reviewed floating date and time, never rewrite old plans.
        return base.copy(day=instant.toLocalDate(),start=instant.hour*60+instant.minute,end=-1)
    }
    val last: LocalDate get() = first.plusDays(6)
    fun routine(id: String?) = routines.find { it.id == id }
    fun actionName(action: String?): String? {
        if (action == null) return null
        for (h in habits) h.actions.find { it.visible && it.id == action }?.let { return h.title + " · " + it.label }
        return null
    }
    fun titleOf(event: HabitTap) = (habits.find { it.id == event.habit }?.title ?: "Habit") + " · " + event.label
    fun skipped(r: Routine, day: LocalDate) = (r.id to day) in skipped && scheduled(r).due(day)
    fun linkedTaps(id: String) = (events + nextDayEvents).filter { it.activity==id }
    fun availableTaps(item: PlanItem): List<HabitTap> {
        val candidates = if (item.lastTapDay > last) events + nextDayEvents else events
        return candidates.filter { it.activity == null && item.coversTap(it.day) }
    }
    fun scheduled(rule: Routine): Routine {
        val period=schedules[rule.id] ?: return rule
        return rule.copy(target=period.first,mask=period.second)
    }
    fun score(rule: Routine): RoutineScore {
        val r=scheduled(rule)
        val logs = items.filter { it.routineId == r.id && it.done && !it.task }
        val days = (0L..6L).map { first.plusDays(it) }.filter(r::due)
        val active = days.filterNot { skipped(r,it) }
        return RoutineScore(if (r.fixed) active.count { d -> logs.any { it.day == d } } else logs.size,
            if (r.fixed) active.size else r.target,logs.sumOf { it.minutes },logs.size,
            logs.count { it.minutes == 0 },days.size - active.size)
    }
    fun suggestions(day: LocalDate) = routines.filter { r ->
        !r.paused && scheduled(r).due(day) && !skipped(r,day) && items.none { it.day == day && it.routineId == r.id }
    }
}
internal data class SessionChoice(val newAction: String? = null, val existingTap: String? = null,
    val timer: String? = null, val keepIndependent: Boolean = false)
