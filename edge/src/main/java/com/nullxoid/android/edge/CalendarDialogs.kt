package com.nullxoid.android.edge

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.nullxoid.android.edge.vault.*
import kotlinx.coroutines.CancellationException
import java.time.*
import java.time.format.TextStyle

internal fun reflectionChanged(title: String, originalTitle: String, summary: String, intro: String,
                               thoughts: String) = title != originalTitle || summary != intro || thoughts.isNotEmpty()

@Composable
private fun ReflectionSheet(ui: CalendarState,week: CalendarWeek,vault: VaultView) {
    val intro=remember(week.first) {
        week.routines.mapNotNull { r ->
            val s=week.score(r)
            if(s.sessions==0)null else r.title+" · "+s.sessions+" sessions · "+durationSummary(s.minutes,s.untimed)
        }.joinToString("\n")
    }
    val originalTitle = remember(week.first) { "Week of "+week.first.calendarLabel()+", "+week.first.year }
    var title by remember(originalTitle) { mutableStateOf(originalTitle) }
    var summary by remember { mutableStateOf(intro) }
    var thoughts by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf(false) }
    var tried by remember { mutableStateOf(false) }
    val enabled=!vault.busy
    val body=listOf(summary.trim(),thoughts.trim()).filter{it.isNotEmpty()}.joinToString("\n\n")
    LaunchedEffect(title,summary,thoughts){ui.controller.interacted()}
    CalendarSheet("Weekly reflection",{
        if(enabled){
            if(reflectionChanged(title,originalTitle,summary,intro,thoughts)) confirm=true else ui.reflecting=false
        }
    }){
        Text("Only the text below will be saved. New journal entries start private.")
        PrivateField("Journal title",title,false,enabled,512,1){title=it}
        PrivateField("Editable summary",summary,false,enabled,32768,4){summary=it}
        CalendarChoice("Optional details","Add a task or habit result",enabled) { close ->
            val lines=mutableListOf<String>()
            week.items.filter{it.done&&!it.task&&it.linkedTask!=null}.groupBy{it.linkedTask}.forEach{ (t,entries) ->
                lines.add(t!!.title+" · "+entries.size+" activities this week · "+entries.loggedDuration())
            }
            week.events.groupBy{week.titleOf(it)}.forEach{ (name,taps) -> lines.add(name+" · "+taps.size+" this week") }
            if(lines.isEmpty())Text("No task or habit results this week.")
            lines.forEach{line->
                val next=listOf(summary.trimEnd(),line).filter { it.isNotBlank() }.joinToString("\n")
                TextButton({summary=next;close()},enabled=line !in summary.lines()&&next.safeCalendarText(32768)){Text(line)}
            }
        }
        PrivateField("What stood out this week?",thoughts,false,enabled,30000,5){thoughts=it}
        Text("Save before locking. Your existing Journal draft stays intact.",style=MaterialTheme.typography.bodySmall)
        if(tried&&vault.message.isNotBlank())Text(vault.message)
        Button({
            tried=true
            ui.controller.saveReflection(title.trim(),body){ui.reflecting=false}
        },Modifier.fillMaxWidth(),enabled=enabled&&body.isNotBlank()&&body.safeCalendarText(65536)){
            Text("Save privately to Journal")
        }
    }
    if(confirm)ConfirmCalendar("Discard this reflection?","Discard",{confirm=false}){ui.reflecting=false}
}

@Composable
private fun ActivitySheet(ui: CalendarState,week: CalendarWeek,vault: VaultView,id: String) {
    val p=week.items.find{it.id==id}
    val parent=p?.linkedTask
    var totals by remember(id,vault.journalVersion){mutableStateOf<ActivityTotals?>(null)}
    LaunchedEffect(parent,vault.journalVersion) {
        if(parent!=null) try {
            totals=ui.controller.readForScreen { store,sig -> store.agenda(parent.day,sig).totals[parent.id] }
        }catch(cancel: CancellationException){throw cancel}catch(_:Exception){totals=null}
    }
    CalendarSheet("Session details",{ui.detail=null}){
        if(p==null){Text("Choose the original week to see this activity.");return@CalendarSheet}
        Text(p.title,style=MaterialTheme.typography.headlineSmall)
        Text(p.day.calendarLabel()+" · "+p.displayStatus())
        OutlinedButton({ui.detail=null;ui.tab=0;ui.day=p.day},Modifier.fillMaxWidth()){Text("Calendar · View day")}
        parent?.let{task->
            OutlinedButton({ui.openTask(task)},Modifier.fillMaxWidth()){
                Text("Task · "+task.title+"\n"+(totals?.summary ?: "All dates"))
            }
        }
        week.routine(p.routineId)?.let{r->
            val stats=week.score(r)
            OutlinedButton({ui.detail=null;ui.tab=1;ui.day=p.day},Modifier.fillMaxWidth()){
                Text("Routine · "+r.title+"\n"+stats.credit+" of "+stats.goal+" this week · "+durationSummary(stats.minutes,stats.untimed))
            }
        }
        for(t in week.linkedTaps(id)){
            OutlinedButton({ui.detail=null;ui.observing=t},Modifier.fillMaxWidth()){
                Text("Habit · "+week.titleOf(t)+"\n"+(if(t.day>week.last)t.day.calendarLabel() else week.events.count{it.action==t.action&&it.day==t.day}.toString()+" that day"))
            }
        }
        if(p.cue.isNotBlank())Text("Next time · "+p.cue)
        if(p.steps.isNotBlank())p.steps.lines().forEachIndexed{i,s->Text((if((p.checked and (1 shl i))!=0)"✓ " else "○ ")+s)}
        Button({ui.detail=null;ui.editing=PlanEdit(p)},enabled=!vault.busy){Text("Edit activity")}
        TextButton({ui.detail=null;ui.reflecting=true}){Text("Open weekly reflection")}
    }
}

@Composable
private fun TapSheet(ui: CalendarState,week: CalendarWeek,vault: VaultView,tap: HabitTap){
    val enabled=!vault.busy
    var remove by remember {mutableStateOf(false)}
    fun link(p: PlanItem?){
        ui.controller.calendarWrite(if(p==null)"Entries unlinked." else "Linked without adding a second tap.",
            {ui.observing=null;ui.detail=p?.id;ui.day=p?.day ?: tap.day}){it.link(tap,p?.id)}
    }
    CalendarSheet("Habit entry",{if(enabled)ui.observing=null}){
        Text(week.titleOf(tap),style=MaterialTheme.typography.titleLarge)
        Text(tap.whenLabel()+" · "+tap.goal.lowercase())
        if(tap.activity!=null){
            val activity=(week.items+week.previousOvernight).find{it.id==tap.activity}
            TextButton({
                ui.observing=null
                ui.day=activity?.day ?: tap.day.minusDays(1)
                ui.detail=tap.activity
            }){Text("View linked session ›")}
            OutlinedButton({link(null)},enabled=enabled){Text("Unlink and keep both entries")}
        }
        Text("Link to a logged activity",style=MaterialTheme.typography.titleMedium)
        val possible=(week.items+week.previousOvernight).filter{ it.id!=tap.activity && it.coversTap(tap.day) }
        if(possible.isEmpty())Text("No other logged activities on this day.")
        possible.forEach{p-> TextButton({link(p)},enabled=enabled){Text(p.title+" · "+p.displayStatus())} }
        if(tap.activity==null && tap.day<=LocalDate.now()){
            Text("Or log a session with this tap",style=MaterialTheme.typography.titleMedium)
            week.routines.filter{ !it.paused && tap.day>=it.first && !week.skipped(it,tap.day) }
                .sortedByDescending{it.action==tap.action}.forEach{rule->
                TextButton({ui.observing=null;ui.day=tap.day;ui.log(rule,week,tap)},enabled=enabled){Text(rule.title)}
            }
        }
        TextButton({ui.observing=null;ui.day=tap.day;ui.tab=2}){Text("Open Habits")}
        TextButton({ui.observing=null;ui.visit.climb=ClimbTarget(tap.habit,HabitGoal.valueOf(tap.goal),tap.id)},enabled=enabled){Text("Reflection and progress")}
        TextButton({remove=true},enabled=enabled){Text("Remove habit entry")}
    }
    if(remove)ConfirmCalendar("Remove this tap and its reflection? Progress and milestone links may change. Journal stars stay saved.","Remove",{remove=false}){
        remove=false
        ui.controller.calendarWrite("Habit entry removed.",{ui.observing=null}){it.removeTap(tap)}
    }
}

@Composable
internal fun CalendarDialogs(ui: CalendarState,week: CalendarWeek,vault: VaultView){
    val enabled=!vault.busy
    ui.historyHabit?.let { id ->
        val habit=week.habits.firstOrNull { it.id==id }
        val events=week.events.filter { it.habit==id }
        CalendarDialog(habit?.title ?: "Habit history",{ui.historyHabit=null}){
            Text(week.first.calendarLabel()+" – "+week.last.calendarLabel(),style=MaterialTheme.typography.titleMedium)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton({ui.day=ui.day.minusDays(7)},enabled=ui.day.minusDays(7).year>=1900){Text("‹ Earlier")}
                TextButton({ui.day=LocalDate.now()}){Text("Today")}
                TextButton({ui.day=ui.day.plusDays(7)},enabled=ui.day.plusDays(7).year<=2100){Text("Later ›")}
            }
            LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                if(events.isEmpty()) item { Text("No entries for this week.") }
                items(events,key={it.id}) { event ->
                    val current=habit?.actions?.find { it.id==event.action }
                    val suffix=when {
                        current==null -> " · Previous action"
                        !current.visible -> " · Hidden action"
                        current.label!=event.label -> " · Now called "+current.label
                        else -> ""
                    }
                    TextButton({ui.historyHabit=null;ui.observing=event},Modifier.fillMaxWidth()){
                        Column(Modifier.weight(1f)) {
                            Text(event.label)
                            Text(event.whenLabel()+" · "+event.goal.lowercase()+suffix,style=MaterialTheme.typography.bodySmall)
                        }
                        Text(if(event.activity==null)"›" else "Linked ›")
                    }
                }
            }
        }
    }
    ui.editingRule?.let{RuleEditor(ui,week,vault,it)}
    ui.editingHabit?.let{HabitEditor(ui,vault,it)}
    ui.detail?.let{ActivitySheet(ui,week,vault,it)}
    ui.observing?.let{TapSheet(ui,week,vault,it)}
    if(ui.reflecting)ReflectionSheet(ui,week,vault)
    if(ui.showDay) CalendarSheet("Habit entries · "+ui.day.calendarLabel(),{ui.showDay=false}){
        week.events.filter{it.day==ui.day}.forEach { tap ->
            TextButton({ui.showDay=false;ui.observing=tap}){Text(tap.whenLabel()+" · "+week.titleOf(tap))}
        }
        OutlinedButton({ui.showDay=false;ui.tab=2}){Text("Open Habits")}
    }
    ui.picker?.let{(rule,plans,tap)->
        CalendarSheet("Choose a planned session",{ui.picker=null}){
            plans.forEach{p->TextButton({ ui.picker=null;ui.editing=PlanEdit(p.copy(done=true),linkedTap=tap,fromPlan=true) }){ Text(p.title+" · "+p.clockLabel()) }}
            TextButton({ui.picker=null;ui.editing=PlanEdit(week.newSession(rule,ui.day),linkedTap=tap)}){Text("Log a separate session")}
        }
    }
    ui.repeat?.let{ p ->
        CalendarSheet("Plan again",{ui.repeat=null}){
            Text(p.title,style=MaterialTheme.typography.titleLarge)
            Text("New sessions start with fresh notes, time and checklist progress.")
            val again=p.repeatActivity().let{if(week.routine(it.routineId)?.paused==true)it.copy(routineId=null) else it}
            Button({ui.repeat=null;ui.editing=PlanEdit(again,chooseDate=true)},Modifier.fillMaxWidth()){Text("Plan once")}
            OutlinedButton({ui.start(again)},Modifier.fillMaxWidth(),enabled=enabled&&week.timer==null&&week.routine(again.routineId)?.first?.isAfter(LocalDate.now())!=true){Text("Start now")}
            OutlinedButton({
                ui.repeat=null
                ui.editingRule=Routine(title=p.title,first=maxOf(p.day,LocalDate.now()),task=again.linkedTask,
                    start=p.start,end=p.end,steps=p.steps)
            },Modifier.fillMaxWidth()){Text("Make a routine")}
        }
    }
    ui.timerConfirm?.let { t ->
        ConfirmCalendar("Discard this timer and its unsaved time?","Discard",{ui.timerConfirm=null}){
            ui.controller.calendarWrite("Timer discarded.",{ui.timerConfirm=null}){it.stopTimer(t.id)}
        }
    }
}
