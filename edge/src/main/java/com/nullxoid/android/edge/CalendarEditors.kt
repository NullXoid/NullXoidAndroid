package com.nullxoid.android.edge

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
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
import java.util.Locale

@Composable
internal fun ConfirmCalendar(title: String,action: String,close: ()->Unit,confirm: ()->Unit) {
    AlertDialog(onDismissRequest=close,properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),
        title={ Text(title) },confirmButton={TextButton(confirm){Text(action)}},
        dismissButton={TextButton(close){Text("Cancel")}})
}

@Composable
internal fun CalendarSheet(title: String,close: ()->Unit,content: @Composable ColumnScope.()->Unit) {
    CalendarDialog(title,close){
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical=10.dp),
            verticalArrangement=Arrangement.spacedBy(10.dp),content=content)
    }
}

@Composable
internal fun RuleEditor(ui: CalendarState,week: CalendarWeek,vault: VaultView,original: Routine) {
    var r by remember { mutableStateOf(original) }
    var from by remember { mutableStateOf(PlanTime.clock(original.start)) }
    var to by remember { mutableStateOf(PlanTime.clock(original.end)) }
    var selecting by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var fixed by remember { mutableStateOf(original.fixed) }
    var tried by remember { mutableStateOf(false) }
    val enabled=!vault.busy
    val times=PlanTime(PlanTime.minute(from) ?: -2,PlanTime.minute(to) ?: -2)
    val steps=r.steps.lines().map{it.trim()}.filter{it.isNotEmpty()}.joinToString("\n")
    val candidate=r.copy(title=r.title.trim(),start=if(r.sun==null) times.start() else -1,end=if(r.sun==null) times.end() else -1,steps=steps,mask=if(fixed)r.mask else 0)
    LaunchedEffect(r,from,to){ui.controller.interacted()}
    fun exit(){
        if(enabled) {
            if(r!=original || from!=PlanTime.clock(original.start) || to!=PlanTime.clock(original.end) || fixed!=original.fixed)confirm=true
            else ui.editingRule=null
        }
    }
    CalendarSheet(if(original.revision==0L)"New routine" else "Edit routine",::exit){
        PrivateField("Routine name",r.title,false,enabled,512,1){r=r.copy(title=it)}
        Text("Starts "+r.first.calendarLabel()+" · "+r.first.year)
        if(original.revision>0) Text("Changes to the schedule apply from this week. Past weeks keep their goals.",
            style=MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            FilterChip(!fixed,{fixed=false},label={Text("Weekly goal")},enabled=enabled)
            FilterChip(fixed,{
                fixed=true
                if(r.mask==0)r=r.copy(mask=r.first.dayOfWeek.flag())
            },label={Text("Set days")},enabled=enabled)
        }
        if(fixed){
            Text("Repeat on these days")
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                for(i in 0..6){
                    val day=DayOfWeek.of((i+6)%7+1)
                    FilterChip((r.mask and day.flag())!=0,{r=r.copy(mask=r.mask xor day.flag())},
                        label={Text(day.getDisplayName(TextStyle.SHORT,Locale.getDefault()))},enabled=enabled)
                }
            }
            if(r.mask==0) Text("Select a day.",color=MaterialTheme.colorScheme.error)
        }else{
            Row(verticalAlignment=Alignment.CenterVertically){
                OutlinedButton({r=r.copy(target=r.target-1)},enabled=enabled&&r.target>1){Text("−")}
                Text(r.target.toString()+" per week",Modifier.weight(1f).padding(horizontal=14.dp))
                OutlinedButton({r=r.copy(target=r.target+1)},enabled=enabled&&r.target<14){Text("+")}
            }
        }
        OutlinedButton({selecting=true},Modifier.fillMaxWidth(),enabled=enabled){Text(r.task?.let{"Task · "+it.title} ?: "Link a task")}
        if(r.task!=null)TextButton({r=r.copy(task=null)},enabled=enabled){Text("Unlink task")}
        PickAction(week,r.action,enabled){r=r.copy(action=it)}
        Text("Review the habit action when you log a session. Planning adds no time or taps.",style=MaterialTheme.typography.bodySmall)
        CalendarChoice("Time basis",r.sun?.label ?: "Clock time",enabled) { close ->
            TextButton({r=r.copy(sun=null);close()}) { Text("Clock time") }
            for(event in SunEvent.entries) TextButton({
                r=r.copy(sun=SunRule(event,r.sun?.minutes ?: 0));close()
            },enabled=week.place!=null){Text(event.label)}
            if(week.place==null) Text("Set a location in Calendar → Daylight first.")
        }
        val sun=r.sun
        if(sun!=null) {
            SunPreview(maxOf(ui.day,r.first),sun,week.place)
            Row(horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                OutlinedButton({r=r.copy(sun=sun.copy(minutes=sun.minutes-5))},enabled=enabled&&sun.minutes>=-715){Text("−5 min")}
                OutlinedButton({r=r.copy(sun=sun.copy(minutes=0))},enabled=enabled){Text("Reset")}
                OutlinedButton({r=r.copy(sun=sun.copy(minutes=sun.minutes+5))},enabled=enabled&&sun.minutes<=715){Text("+5 min")}
            }
            Text("New sessions resolve on the chosen date. Saved times stay fixed. A missing event leaves time unset.")
        } else {
        TimeEntry("Start",from,enabled){from=it}
        TimeEntry("End",to,enabled){to=it}
        Text(when {
            !times.validActivity() -> "Use different times or leave either blank."
            times.overnight() -> "Ends the next day. Credit goes to the start date."
            else -> "Both times are optional."
        },style=MaterialTheme.typography.bodySmall)
        }
        PrivateField("Checklist · One step per line",r.steps,false,enabled,1024,3){r=r.copy(steps=it)}
        if(!cleanSteps(steps))Text("Use up to eight steps.",color=MaterialTheme.colorScheme.error)
        if(tried && vault.message.isNotBlank())Text(vault.message)
        Button({
            tried=true
            ui.controller.calendarWrite("Routine saved.",{ui.editingRule=null;ui.tab=1;ui.day=maxOf(ui.day,r.first)}) {
                it.saveRoutine(candidate)
            }
        },Modifier.fillMaxWidth(),enabled=enabled&&candidate.valid()&&(!fixed||r.mask!=0)){Text("Save routine")}
    }
    if(selecting) TaskPicker(ui.controller,vault.journalVersion,"Choose a task",{selecting=false}){
        r=r.copy(task=it,paused=it.done||r.paused)
        selecting=false
    }
    if(confirm) ConfirmCalendar("Discard routine changes?","Discard",{confirm=false}){ui.editingRule=null}
}

@Composable
internal fun HabitEditor(ui: CalendarState,vault: VaultView,original: Habit) {
    var h by remember { mutableStateOf(original) }
    var retain by remember { mutableStateOf(emptySet<String>()) }
    var confirm by remember { mutableStateOf(false) }
    var tried by remember { mutableStateOf(false) }
    val enabled=!vault.busy
    fun changeAction(i: Int,a: HabitAction){h=h.copy(actions=h.actions.toMutableList().apply{set(i,a)})}
    fun changed(a: HabitAction): Boolean {
        val old=original.actions.find{it.id==a.id} ?: return false
        return original.revision>0 && !old.label.trim().equals(a.label.trim(),ignoreCase=true)
    }
    LaunchedEffect(h){ui.controller.interacted()}
    CalendarSheet(if(original.revision==0L)"New habit" else "Quick actions",{
        if(enabled){ if(h!=original)confirm=true else ui.editingHabit=null }
    }){
        PrivateField("Habit name",h.title,false,enabled,256,1){h=h.copy(title=it)}
        CalendarChoice("Goal",h.goal.label,enabled){close->
            for(goal in HabitGoal.entries) TextButton({
                val fresh=h.revision==0L && h.actions.map{it.label}==h.goal.defaults
                h=h.copy(goal=goal,actions=if(fresh)goal.defaults.map{HabitAction(it)} else if(goal!=h.goal)h.actions.map { it.copy(outcome=null) } else h.actions)
                close()
            }){Text(goal.label)}
        }
        Row(verticalAlignment=Alignment.CenterVertically){
            Text("Button labels",Modifier.weight(1f),style=MaterialTheme.typography.titleMedium)
            TextButton({
                h=h.copy(actions=h.actions.mapIndexed { i,a->a.copy(label=h.goal.defaults[i],visible=true,outcome=null) })
                retain=emptySet()
            },enabled=enabled){Text("Use defaults")}
        }
        Text("Each button keeps its own count. Earlier entries keep their wording.",style=MaterialTheme.typography.bodySmall)
        Text("The Climb · Assign a result to count new taps. Log only leaves progress unchanged. Past taps keep their original meaning.",style=MaterialTheme.typography.bodyMedium)
        if(original.revision>0 && h.goal!=original.goal) Text("Each goal keeps a separate history. Returning to a goal resumes that climb.")
        if(h.actions.map {it.label}==h.goal.defaults) TextButton({
            val kinds=when(h.goal){
                HabitGoal.MONITOR->List(3){Outcome.OBSERVE}
                HabitGoal.BUILD->listOf(Outcome.WIN,Outcome.HOLD,Outcome.HOLD)
                else->listOf(Outcome.WIN,Outcome.HOLD,Outcome.RESET)
            }
            h=h.copy(actions=h.actions.mapIndexed{i,a->a.copy(outcome=kinds[i].takeIf{a.visible})})
        },enabled=enabled){Text("Suggest results for these buttons")}
        h.actions.forEachIndexed { i,a ->
            key(a.id){
                PlannerCard {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("Action "+(i+1),Modifier.weight(1f))
                        if(i>0)TextButton({
                            val order=h.actions.toMutableList()
                            order.add(i-1,order.removeAt(i))
                            h=h.copy(actions=order)
                        },enabled=enabled){Text("Move up")}
                        TextButton({
                            val label=a.label.ifBlank { h.goal.defaults[i] }
                            changeAction(i,a.copy(visible=!a.visible,label=label,outcome=null))
                        },
                            enabled=enabled&&(!a.visible||h.actions.count{it.visible}>1)){Text(if(a.visible)"Hide" else "Show")}
                    }
                    PrivateField("Label "+(i+1),a.label,false,enabled&&a.visible,192,1) {
                        retain=retain-a.id
                        changeAction(i,a.copy(label=it,outcome=null))
                    }
                    if(a.visible)CalendarChoice("Climb result",a.outcome?.label ?: "Log only",enabled){close->
                        TextButton({changeAction(i,a.copy(outcome=null));close()}){Text("Log only")}
                        for(effect in Outcome.entries.filter {it.fits(h.goal)})
                            TextButton({changeAction(i,a.copy(outcome=effect));close()}){Text(effect.label)}
                    }
                    if(changed(a))CalendarCheck("Same action · Keep count and links",a.id in retain,enabled){
                        retain=if(it)retain+a.id else retain-a.id
                    }
                }
            }
        }
        Text("Changing the meaning or hiding a button clears its routine suggestion.")
        if(h.title.isNotBlank()&&!h.valid())Text("Use distinct, nonempty button labels.",color=MaterialTheme.colorScheme.error)
        if(tried&&vault.message.isNotBlank())Text(vault.message)
        Button({
            val saved=h.copy(title=h.title.trim(),actions=h.actions.map { a ->
                a.copy(label=a.label.trim(),id=if(changed(a)&&a.id !in retain)calendarId() else a.id)
            })
            tried=true
            ui.controller.calendarWrite("Habit saved.",{ui.editingHabit=null}){it.saveHabit(saved)}
        },Modifier.fillMaxWidth(),enabled=enabled&&h.valid()){Text("Save habit")}
    }
    if(confirm)ConfirmCalendar("Discard changes to this habit?","Discard",{confirm=false}){ui.editingHabit=null}
}
