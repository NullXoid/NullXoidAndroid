package com.nullxoid.android.edge

import android.os.SystemClock
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*
import kotlinx.coroutines.delay
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

internal fun durationSummary(minutes: Int, untimed: Int): String = when {
    minutes == 0 && untimed == 0 -> "No time logged"
    minutes == 0 -> "Duration unknown · $untimed untimed"
    untimed > 0 -> PlanTime.duration(minutes) + " recorded · $untimed untimed"
    else -> PlanTime.duration(minutes)
}

internal fun List<PlanItem>.loggedDuration() = durationSummary(sumOf { it.minutes }, count { it.minutes == 0 })

internal fun LocalDate.calendarLabel(): String = format(DateTimeFormatter.ofPattern("EEE, MMM d",Locale.getDefault()))
@Composable internal fun HabitTap.whenLabel(): String = if(stamp==0L) day.calendarLabel() else
    Instant.ofEpochMilli(stamp).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(if(LocalFullClock.current)"EEE HH:mm" else "EEE h:mm a",Locale.US))
internal fun calendarWeekDays(first: LocalDate)=(0..6).map { first.plusDays(it.toLong()) }
internal fun Routine.frequency(): String = if(!fixed) "$target sessions a week" else
    (0..6).map { DayOfWeek.of((it+6)%7+1) }.filter { (mask and it.flag())!=0 }
        .joinToString(" · ") { it.getDisplayName(TextStyle.SHORT,Locale.getDefault()) }

@Composable
internal fun PlannerCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(shape=RoundedCornerShape(20.dp),color=MaterialTheme.colorScheme.surfaceContainer){
        Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(6.dp),content=content)
    }
}

@Composable
internal fun CalendarCheck(label: String,value: Boolean,enabled: Boolean=true,update: (Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(value=value,enabled=enabled,role=Role.Checkbox,onValueChange=update),
        verticalAlignment=Alignment.CenterVertically) {
        Checkbox(value,null,enabled=enabled)
        Text(label,Modifier.padding(start=10.dp))
    }
}

@Composable
internal fun CalendarChoice(label: String, value: String, enabled: Boolean=true,
    options: @Composable (close: () -> Unit) -> Unit) {
    var open by remember { mutableStateOf(false) }
    OutlinedButton({open=true},enabled=enabled,modifier=Modifier.fillMaxWidth()) {
        Column(Modifier.weight(1f)) {
            Text(label,style=MaterialTheme.typography.labelSmall)
            Text(value,style=MaterialTheme.typography.bodyMedium)
        }
        Text("  ›")
    }
    if(open) CalendarDialog(label,{open=false}) {
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            options { open=false }
        }
    }
}

@Composable
internal fun PickAction(week: CalendarWeek, selected: String?, enabled: Boolean, update: (String?)->Unit) {
    CalendarChoice("Suggested habit action",week.actionName(selected) ?: "None",enabled) { close ->
        TextButton(onClick={update(null);close()}){Text("No suggestion")}
        if(week.habits.isEmpty()) Text("Create a habit in Habits to suggest its buttons here.")
        for(h in week.habits) for(a in h.actions.filter { it.visible }) {
            TextButton({update(a.id);close()}) { Text(h.title+" · "+a.label) }
        }
    }
}

@Composable
internal fun SessionConnections(week: CalendarWeek,item: PlanItem,available: List<HabitTap>,choice: SessionChoice,enabled: Boolean,
    update: (PlanItem)->Unit,pick: (SessionChoice)->Unit) {
    val r=week.routine(item.routineId)
    CalendarChoice("Routine", r?.title ?: "No routine",enabled) { close ->
        TextButton({update(item.copy(routineId=null,cue="",steps="",checked=0));close()}){Text("No routine")}
        for(rule in week.routines.filter { !it.paused && item.day>=it.first }) {
            TextButton({
                if(rule.id!=item.routineId) update(item.copy(routineId=rule.id,cue="",steps=rule.steps,checked=0,
                    linkedTask=rule.task?.takeUnless{it.done} ?: item.linkedTask))
                close()
            }){Text(rule.title)}
        }
        if(week.routines.isEmpty()) Text("Use Routines to create a repeating schedule.")
    }
    if(r!=null && item.day<r.first) Text("This routine starts "+r.first.calendarLabel()+". Choose a later date.",color=MaterialTheme.colorScheme.error)
    if(!item.done)return
    if(r!=null && item.cue.isBlank()) week.cues[r.id]?.takeIf { it.isNotBlank() }?.let {
        Text("Where you left off",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
        Text(it)
    }
    if(item.steps.isNotBlank()) item.steps.lines().forEachIndexed { index,title ->
        val bit=1 shl index
        CalendarCheck(title,(item.checked and bit)!=0,enabled){update(item.copy(checked=item.checked xor bit))}
    }
    val linked=week.linkedTaps(item.id)
    linked.forEach { Text("Linked · "+week.titleOf(it),style=MaterialTheme.typography.bodySmall) }
    val existing=available.find{it.id==choice.existingTap}
    val label=if(existing!=null) "Reuse "+existing.whenLabel()+" · "+week.titleOf(existing)
        else week.actionName(choice.newAction)?.let{"Log · $it"} ?: "No new entry"
    CalendarChoice("Habit entry (optional)",label,enabled) { close ->
        TextButton({pick(SessionChoice());close()}) { Text("No new entry") }
        for(tap in available) {
            TextButton({pick(SessionChoice(existingTap=tap.id));close()}){Text("Use "+tap.whenLabel()+" · "+week.titleOf(tap))}
        }
        for(h in week.habits) for(a in h.actions.filter {it.visible}) {
            TextButton({pick(SessionChoice(newAction=a.id));close()}){Text("Log · "+h.title+" · "+a.label)}
        }
    }
    if(existing!=null) Text("This reuses an earlier tap. The count stays the same.")
    choice.newAction?.let { id ->
        val effect=week.habits.flatMap{it.actions}.find{it.id==id}?.outcome
        Text("Saving also records one habit entry."+(effect?.let{" "+it.label+"."} ?: ""))
    }
    if(r!=null) PrivateField("Next time (optional)",item.cue,false,enabled,512,1){update(item.copy(cue=it))}
}

@Composable
internal fun WeekHeader(ui: CalendarState) {
    val day=ui.day
    Row(verticalAlignment=Alignment.CenterVertically) {
        TextButton({ui.day=day.minusDays(7)},enabled=day.minusDays(7).year>=1900){Text("‹ Week")}
        TextButton({ui.day=LocalDate.now()},Modifier.weight(1f)){Text("Today")}
        TextButton({ui.day=day.plusDays(7)},enabled=day.plusDays(7).year<=2100){Text("Week ›")}
    }
    Text(day.calendarLabel()+", "+day.year,style=MaterialTheme.typography.titleLarge)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(5.dp)) {
        calendarWeekDays(day.weekStart()).forEach { date ->
            val active=date==day
            Surface(shape=RoundedCornerShape(16.dp),color=if(active)MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainer,
                modifier=Modifier.clickable(enabled=date.year in 1900..2100){ui.day=date}.semantics{selected=active}) {
                Column(Modifier.widthIn(min=48.dp).padding(horizontal=5.dp,vertical=9.dp),horizontalAlignment=Alignment.CenterHorizontally){
                    Text(date.dayOfWeek.getDisplayName(TextStyle.SHORT,Locale.getDefault()),style=MaterialTheme.typography.labelSmall)
                    Text(date.dayOfMonth.toString())
                }
            }
        }
    }
}

internal fun LazyListScope.routineList(ui: CalendarState,week: CalendarWeek,enabled: Boolean) {
    val day=ui.day
    val today=LocalDate.now()
    item {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Routines",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
            Button({ui.editingRule=Routine(first=day)},enabled=enabled){Text("New routine")}
        }
        if(week.routines.isEmpty()) Text("Pick a weekly goal or set days. Link the work to a task or habit whenever it helps.")
    }
    items(week.routines,key={it.id}) { r ->
        val score=week.score(r)
        val schedule=week.scheduled(r)
        val sessions=week.items.filter { it.routineId==r.id && it.day==day }
        val skipped=week.skipped(r,day)
        PlannerCard {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text((if(r.paused)"Paused · " else "")+schedule.frequency(),Modifier.weight(1f),
                    style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                TextButton({ui.editingRule=r},enabled=enabled){Text("Edit")}
            }
            Text(r.title,style=MaterialTheme.typography.titleLarge)
            if(r.sun!=null) SunPreview(day,r.sun,week.place)
            else if(r.start>=0 || r.end>=0) Text(PlanTime(r.start,r.end).clockLabel(day))
            r.task?.let { parent -> TextButton({ui.openTask(parent)}) { Text("Task · "+parent.title+"  ›") } }
            Text(score.credit.toString()+" of "+score.goal+(if(schedule.fixed)" days" else " sessions")+" · "+
                durationSummary(score.minutes,score.untimed))
            if(score.goal>0) LinearProgressIndicator(progress={ (score.credit.toFloat()/score.goal).coerceAtMost(1f) },
                modifier=Modifier.fillMaxWidth())
            if(score.skips>0) Text(score.skips.toString()+" skipped this week",style=MaterialTheme.typography.bodySmall)
            week.cues[r.id]?.takeIf { it.isNotBlank() }?.let { Text("Next time · "+it) }
            r.task?.let { t -> TextButton({ui.openTask(t)},enabled=enabled){Text("Task · "+t.title+"  ›")} }
            week.actionName(r.action)?.let { TextButton({ui.tab=2},enabled=enabled){Text("Habit · $it  ›")} }
            if(day<r.first) Text("Starts "+r.first.calendarLabel())
            else if(!r.paused) {
                if(!skipped) {
                    if(schedule.fixed && !schedule.due(day)) Text("Off day · Extra sessions still record time.",style=MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        if(day==today && week.timer==null && sessions.count{!it.done}<=1) Button({
                            val plan=sessions.singleOrNull{!it.done}
                            ui.start(plan ?: r.session(today),plan!=null)
                        },Modifier.weight(1f),enabled=enabled){Text("Start now")}
                        OutlinedButton({
                            if(day<=today)ui.log(r,week) else ui.editing=PlanEdit(week.newSession(r,day,false))
                        },Modifier.weight(1f),enabled=enabled){Text(if(day<=today)"Log session" else "Plan session")}
                    }
                }
                if(schedule.due(day) && sessions.isEmpty()) TextButton({
                    ui.controller.calendarWrite(if(skipped)"Session restored." else "Skipped this date."){it.skip(schedule,day,!skipped)}
                },enabled=enabled) { Text(if(skipped)"Undo skip" else "Skip this date") }
            }
            TextButton({
                val updated=r.copy(paused=!r.paused,task=r.task?.takeUnless{it.done && r.paused})
                ui.controller.calendarWrite(if(r.paused)"Routine resumed." else "Routine paused."){it.saveRoutine(updated)}
            },enabled=enabled){Text(if(!r.paused)"Pause" else if(r.task?.done==true)"Resume without completed task" else "Resume")}
        }
    }
    item {
        Text("Week in review",style=MaterialTheme.typography.titleLarge)
        val logged=week.items.filter{!it.task && it.done}
        Text(logged.size.toString()+" logged activities · "+logged.loggedDuration())
        OutlinedButton({ui.reflecting=true},Modifier.fillMaxWidth(),enabled=enabled){Text("Start a journal reflection")}
    }
    items(week.items.filter { it.routineId!=null }) { item ->
        TextButton({
            ui.day=item.day
            if(item.done)ui.detail=item.id else ui.editing=PlanEdit(item)
        },enabled=enabled){Text(item.day.calendarLabel()+" · "+item.title+" · "+item.displayStatus()+"  ›")}
    }
}

internal fun LazyListScope.habitList(ui: CalendarState,week: CalendarWeek,enabled: Boolean) {
    val day=ui.day
    val future=day>LocalDate.now()
    item {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Habits",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
            Button({ui.editingHabit=Habit()},enabled=enabled){Text("New habit")}
        }
        Text(when {
            future -> "Choose today or an earlier day to record a habit."
            day==LocalDate.now() -> "Tap an action to log it. Customize each habit separately."
            else -> "Recording for "+day.calendarLabel()+"."
        },style=MaterialTheme.typography.bodyMedium)
    }
    items(week.habits,key={it.id}) { h ->
        val events=week.events.filter{it.habit==h.id && it.day==day}
        PlannerCard {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(h.goal.label,Modifier.weight(1f),color=MaterialTheme.colorScheme.primary)
                TextButton({ui.editingHabit=h},enabled=enabled){Text("Customize")}
            }
            Text(h.title,style=MaterialTheme.typography.titleLarge)
            h.actions.filter{it.visible}.forEach { action ->
                FilledTonalButton({
                    val id=calendarId()
                    ui.controller.calendarWrite("Habit entry recorded."){it.climb.checkAction(h,action);it.tap(action.id,day,id=id)}
                },Modifier.fillMaxWidth().heightIn(min=52.dp),enabled=enabled && !future) {
                    Column(Modifier.weight(1f)){
                        Text("＋ "+action.label)
                        action.outcome?.let{Text(it.label,style=MaterialTheme.typography.labelSmall)}
                    }
                    Text(events.count{it.action==action.id}.toString())
                }
            }
            week.routines.filter { r -> h.actions.any{it.id==r.action} }.forEach{ r ->
                TextButton({ui.tab=1}){Text("Routine · "+r.title+"  ›")}
            }
            FilledTonalButton({ui.visit.climb=ClimbTarget(h.id,h.goal)},Modifier.fillMaxWidth(),enabled=enabled) {
                LineIcon(Glyph.STAR)
                Spacer(Modifier.width(8.dp))
                Text("The Climb")
            }
            val count=week.events.count {it.habit==h.id}
            TextButton({ui.historyHabit=h.id},enabled=enabled) { Text("History · $count this week  ›") }
            events.firstOrNull()?.let { last ->
                Text(last.label+" · "+last.whenLabel())
                Row(Modifier.fillMaxWidth()) {
                    TextButton({ui.observing=last},Modifier.weight(1f),enabled=enabled) {
                        Text(if(last.activity==null)"Link to activity" else "View link")
                    }
                    var undo by remember(last.id){mutableStateOf(false)}
                    TextButton({undo=true},enabled=enabled){Text("Undo last")}
                    if(undo)ConfirmCalendar("Remove this tap and its reflection? Progress and milestone links may change. Journal stars stay saved.","Undo",{undo=false}){
                        undo=false
                        ui.controller.calendarWrite("Last tap undone."){it.removeTap(last)}
                    }
                }
            }
        }
    }
    item {
        Text("History this week",style=MaterialTheme.typography.titleMedium)
        if(week.events.isEmpty()) Text("Use the week arrows to browse earlier entries.")
    }
    items(week.events,key={it.id}) { event ->
        TextButton({ui.observing=event},enabled=enabled){Text(event.whenLabel()+" · "+week.titleOf(event)+
            if(event.activity!=null)" · Linked  ›" else "  ›")}
    }
}

@Composable
internal fun TimerPanel(ui: CalendarState,week: CalendarWeek,saved: SessionTimer,enabled: Boolean) {
    val timer=remember(saved) { saved.checkedBoot(ui.controller.bootNumber()) }
    var tick by remember(timer){mutableLongStateOf(SystemClock.elapsedRealtime())}
    LaunchedEffect(timer) {
        while(timer.running){ tick=SystemClock.elapsedRealtime(); delay(1000L) }
    }
    val wall=System.currentTimeMillis()
    val bad=timer.interrupted(tick,wall)
    val seconds=timer.elapsed(tick,wall)/1000L
    PlannerCard {
        Text("Session timer · "+timer.title,style=MaterialTheme.typography.titleMedium)
        Text(String.format(Locale.ROOT,"%02d:%02d:%02d",seconds/3600,seconds/60%60,seconds%60),
            style=MaterialTheme.typography.headlineMedium)
        Text(if(timer.running && !bad)"Running" else if(bad)"Interrupted" else "Paused")
        if(bad || timer.uncertain) Text("Check the recorded time. Only verified segments count.")
        if(seconds in 1..59) Text("Under a minute. You can adjust whole minutes at review.")
        if(seconds>=86400) Text("24-hour tracking limit reached. Review and save this session.")
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            OutlinedButton({
                val now=SystemClock.elapsedRealtime()
                val time=System.currentTimeMillis()
                val next=if(timer.running) timer.pause(now,time) else timer.resume(now,time).copy(boot=ui.controller.bootNumber())
                ui.controller.calendarWrite(if(next.running)"Timer resumed." else "Timer paused."){it.setTimer(next,false)}
            },Modifier.weight(1f),enabled=enabled && !bad && seconds<86400 && !timer.uncertain){
                Text(if(timer.running)"Pause" else "Resume")
            }
            Button({
                val stopped=if(timer.running) timer.pause(SystemClock.elapsedRealtime(),System.currentTimeMillis()) else timer
                val review={
                    ui.day=stopped.day
                    ui.pendingFinish=stopped
                }
                if(timer.running) ui.controller.calendarWrite("Timer stopped. Review before saving.",review) {
                    it.setTimer(stopped,false)
                } else review()
            },Modifier.weight(1f),enabled=enabled){Text("Finish")}
        }
        TextButton({ui.timerConfirm=timer},enabled=enabled){Text("Discard")}
        if(timer.source!=null && week.items.none{it.id==timer.source && !it.done}) {
            TextButton({ui.day=timer.day}){Text("Return to the original plan · "+timer.day.calendarLabel())}
        }
    }
}
