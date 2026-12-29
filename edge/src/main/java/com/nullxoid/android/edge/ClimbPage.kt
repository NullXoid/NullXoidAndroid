package com.nullxoid.android.edge

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal val LocalClimbRoute=staticCompositionLocalOf<(Destination.Calendar)->Unit>{{}}
internal val LocalClimbEntry=staticCompositionLocalOf<(ClimbStar?)->Unit>{{}}
private fun LocalDate.label()=format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))

@Composable
internal fun ClimbPage(ui:CalendarState,vault:VaultView,week:CalendarWeek,target:ClimbTarget,
                       today:LocalDate,enabled:Boolean,canResume:Boolean) {
    val h=week.habits.find{it.id==target.habit}
    val controller=ui.controller
    val visit=ui.visit
    val day=ui.day
    val cover=remember { controller.app.getSharedPreferences("appearance",0).getBoolean("coverCalendar",false) }
    val simple=target.copy(tap=null,revision=null,star=null)
    var history by remember(simple){mutableStateOf(false)}
    val pages=remember(simple){mutableStateListOf<ClimbRow?>(null)}
    val list=remember(simple){LazyListState()}
    val position=remember(simple){ScrollState(0)}
    val cursor=pages.last()
    var event by remember(simple){mutableStateOf<String?>(null)}
    var data by remember(target,vault.journalVersion,day,today,cursor){mutableStateOf<ClimbView?>(null)}
    var failed by remember(target,vault.journalVersion,day,today,cursor){mutableStateOf(false)}
    LaunchedEffect(target,vault.journalVersion,day,today,cursor) {
        try {
            data=controller.readForScreen { store,signal->store.climb(signal){read(target,cursor,day)} }
        }catch(cancel:CancellationException){throw cancel}
        catch(_:Exception){failed=true}
    }
    fun close(){ if(!vault.busy) {
        if(target.tap!=null && target.star==null && target.revision==null)visit.climb=simple
        else if(history){history=false;pages.clear();pages.add(null)}
        else visit.climb=null
    }}
    val view=data
    fun select(id:String){event=null;visit.climb=simple.copy(tap=id)}
    fun plan(){event=null;ui.editing=PlanEdit(PlanItem(maxOf(day,today)),chooseDate=true)}
    if(view==null || h==null){
        CalendarSheet("The Climb",::close) {
            if(failed || h==null) Text("This check-in changed. Open Habits to review it.")
            else LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        return
    }
    val p=view.progress
    fun after(){pages.clear();pages.add(null);event=null}
    if(view.selected!=null) {
        ClimbDetail(ui,view,vault,cover,::close,::plan){ after();visit.climb=simple }
        return
    }
    if(history){
        CalendarDialog("Climb history",::close) {
            LazyColumn(Modifier.weight(1f),state=list){
                item{Text(h.title+" · "+target.goal.label,style=MaterialTheme.typography.titleLarge)}
                if(view.history.isEmpty())item{Text("No check-ins yet.")}
                items(view.history,key={it.id}){ row ->
                    TextButton({select(row.id)},Modifier.fillMaxWidth()){
                        Column(Modifier.weight(1f)){
                            Text(row.label)
                            Text(row.day.label()+" · "+(row.kind?.label ?: "Log only")+
                                (if(row.note)" · Reflection" else "")+(if(row.linked)" · Linked" else ""),
                                style=MaterialTheme.typography.bodySmall)
                        }
                        LineIcon(Glyph.RIGHT)
                    }
                }
            }
            val scope=rememberCoroutineScope()
            Row {
                TextButton({pages.removeAt(pages.lastIndex);scope.launch{list.scrollToItem(0)}},enabled=pages.size>1){Text("Newer")}
                TextButton({pages.add(view.history.last());scope.launch{list.scrollToItem(0)}},enabled=view.more){Text("Older")}
            }
        }
        return
    }
    var folded by remember{mutableStateOf(false)}
    var confirm by remember(view){mutableStateOf<ClimbRow?>(null)}
    Returnable(ReturnArea.HABITS,canResume && !cover && confirm==null && event==null)
    val archive=target.goal!=h.goal
    val canLog=enabled && day<=today && !archive
    val monitor=target.goal==HabitGoal.MONITOR
    val active=h.actions.filter{it.visible}
    val tracked=active.any{it.outcome!=null}
    CalendarDialog("The Climb",::close) {
        Column(Modifier.verticalScroll(position).padding(bottom=18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)){
            Row(verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(h.title,style=MaterialTheme.typography.headlineSmall)
                    Text(target.goal.label+" · "+day.label(),color=MaterialTheme.colorScheme.primary)
                }
                ToolButton(Glyph.EDIT,"Customize habit",enabled){ui.editingHabit=h;event=null}
                ToolButton(if(folded) Glyph.DOWN else Glyph.UP,if(folded)"Show scene" else "Hide scene"){event=null;folded=!folded}
            }
            if(!folded)ClimbScene(target.goal,p,vault.preferences.celebration!="Quiet",event){event=null}
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)){
                fun count(value:Int?,label:String)=value?.let{it to label}
                val stats=if(monitor)listOf(p.total to "Dates observed",p.events to "Observations")
                    else listOfNotNull(count(p.current,"Current run"),count(p.best,"Best run"),p.total to "Days on track")
                for((value,label) in stats) Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
                    Text(value.toString(),style=MaterialTheme.typography.headlineMedium,color=MaterialTheme.colorScheme.primary)
                    Text(label,style=MaterialTheme.typography.labelMedium)
                }
            }
            if(p.points.isNotEmpty()) {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    for(point in p.points)TextButton({select(point.tap)}) {
                        LineIcon(Glyph.STAR);Spacer(Modifier.width(5.dp));Text("Day "+point.step)
                    }
                }
            }
            if(p.pending!=null) {
                PlannerCard {
                    Text("Review "+p.pending.label(),style=MaterialTheme.typography.titleMedium)
                    Text("Totals stop before this date. Choose one result. Both check-ins will stay in History.")
                    for(row in view.choices)OutlinedButton({confirm=row},Modifier.fillMaxWidth(),enabled=enabled){
                        Text(row.label+" · "+row.kind?.label)
                    }
                }
            }
            val reminder=view.reminder
            if(reminder!=null) {
                val point=p.points.first{it.tap==reminder.tap}
                PlannerCard {
                    Text("From your past self · Day "+point.step,style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                    Text(reminder.body,style=MaterialTheme.typography.bodyLarge)
                    TextButton({select(reminder.tap)}){Text("Open note")}
                    TextButton({
                        controller.calendarWrite("Reflection kept private.",::after){db->
                            db.climb.fresh(view)
                            val source=db.climb.read(simple.copy(tap=reminder.tap))
                            check(source.note==reminder)
                            db.climb.saveNote(source,reminder.body,false)
                        }
                    },enabled=enabled){Text("Stop showing this")}
                }
            }
            if(vault.message.isNotBlank())Text(vault.message,Modifier.semantics{liveRegion=LiveRegionMode.Polite},style=MaterialTheme.typography.bodySmall)
            Row(verticalAlignment=Alignment.CenterVertically){
                Text("Check in",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                TextButton({history=true;event=null}){Text("History")}
            }
            if(archive)Text("Earlier goal. Switch to the current goal to log a check-in.")
            else {
                if(!tracked){
                    Text("Check-ins are saved as logs. Choose a Climb result for each button to start tracking progress.")
                    Button({ui.editingHabit=h},Modifier.fillMaxWidth(),enabled=enabled){Text("Set up The Climb")}
                }
                if(day>today)Text("Choose today or an earlier date in Habits to record a check-in.")
                for(a in active) {
                    val text=when(a.outcome){
                        Outcome.RESET->"Recorded. Your earlier days still count."
                        Outcome.HOLD->"Partial effort recorded. Your run stays the same."
                        Outcome.OBSERVE->"Observation recorded."
                        else->"Check-in recorded."
                    }
                    FilledTonalButton({
                        val id=calendarId()
                        controller.calendarWrite(text,{
                            after()
                            if(day==today && !folded && p.pending==null && a.outcome!=null &&
                                a.outcome!=Outcome.HOLD && (p.date!=day || p.last==Outcome.HOLD)) event=id
                        }) {db->db.climb.fresh(view);db.climb.checkAction(h,a);db.tap(a.id,day,id=id)}
                    },Modifier.fillMaxWidth(),enabled=canLog){
                        Text(a.label,Modifier.weight(1f))
                        Text(a.outcome?.label ?: "Log only",style=MaterialTheme.typography.labelMedium)
                    }
                }
            }
            view.picked?.let { row->
                TextButton({select(row.id)}){Text("Reflect on this check-in · "+row.label)}
            }
            Text(if(monitor)"Multiple observations count separately on a single date."
                else "Each date counts once. Only a logged setback restarts your run. Blank and partial days leave it unchanged.",
                style=MaterialTheme.typography.bodySmall)
            OutlinedButton(::plan,Modifier.fillMaxWidth(),enabled=enabled){Text("Plan a small step")}
            if(archive || week.habits.size>1 || view.goals.any{it!=h.goal})CalendarChoice("Switch climb",h.title+" · "+target.goal.label,enabled){done->
                for(habit in week.habits)TextButton({visit.climb=ClimbTarget(habit.id,habit.goal);done()}){Text(habit.title+" · "+habit.goal.label)}
                for(goal in view.goals.filter{it!=h.goal})TextButton({visit.climb=ClimbTarget(h.id,goal);done()}){Text(h.title+" · Earlier "+goal.label)}
            }
        }
    }
    confirm?.let { row->
        ConfirmCalendar("Count this day as "+row.kind?.label+"? Progress may change and invalid milestone links will be removed. Journal stars stay saved.","Count this result",{confirm=null}){
            confirm=null
            controller.calendarWrite("Day reviewed. All check-ins kept.",::after){it.climb.resolve(view,row)}
        }
    }
}

@Composable
private fun ClimbDetail(ui:CalendarState,view:ClimbView,vault:VaultView,cover:Boolean,close:()->Unit,
                        plan:()->Unit,after:()->Unit) {
    val controller=ui.controller
    val row=checkNotNull(view.selected)
    val note=view.note
    val marker=view.progress.points.singleOrNull{it.tap==row.id}
    val enabled=!vault.busy
    val entry=LocalClimbEntry.current
    var editing by remember(view){ mutableStateOf(false) }
    var asking by remember(view){ mutableStateOf(false) }
    var picker by remember(view){mutableStateOf(false)}
    var action by remember(view){mutableStateOf("")}
    var correction by remember(view){mutableStateOf<Outcome?>(null)}
    if(asking && note!=null){
        ClimbAsk(controller,view,note,cover){asking=false}
        return
    }
    if(picker) {
        StarPicker(controller,view,enabled,{picker=false},after)
        return
    }
    if(editing){
        var body by remember { mutableStateOf(note?.body.orEmpty()) }
        var again by remember { mutableStateOf(note?.again==true && marker!=null) }
        var leave by remember{mutableStateOf(false)}
        LaunchedEffect(body,again){controller.interacted()}
        CalendarSheet("Reflection",{
            if(enabled) {
                if(body!=note?.body.orEmpty() || again!=(note?.again==true))leave=true else editing=false
            }
        }){
            Text(row.label+" · "+row.day.label())
            PrivateField("Note to my future self",body,false,enabled,2048,4){body=it;again=false}
            if(marker!=null && view.target.goal!=HabitGoal.MONITOR)
                CalendarCheck("Show me this at a future setback",again,enabled){again=it}
            Text("Saved in Habits and available in vault Search. Save before locking. No automatic sharing with Discuss.")
            if(vault.message.isNotBlank())Text(vault.message)
            Button({controller.calendarWrite("Reflection saved.",after){it.climb.saveNote(view,body,again)}},
                Modifier.fillMaxWidth(),enabled=enabled&&body.isNotBlank()&&body.safeCalendarText(2048)){
                Text("Save reflection")
            }
        }
        if(leave)ConfirmCalendar("Discard unsaved changes?","Discard",{leave=false}){editing=false}
        return
    }
    CalendarSheet(if(marker!=null)"Day "+marker.step else "Check-in",close){
        Text(row.label,style=MaterialTheme.typography.headlineSmall)
        Text(row.day.label()+" · "+(row.kind?.label ?: "Log only"))
        if(note!=null) {
            PlannerCard {
                Text(note.body)
                Text(if(note.again && marker!=null)"May appear at a setback" else "Private reflection",style=MaterialTheme.typography.labelSmall)
            }
        }
        Button({editing=true},Modifier.fillMaxWidth(),enabled=enabled){Text(if(note==null)"Add reflection" else "Edit reflection")}
        if(note!=null){
            OutlinedButton({asking=true},Modifier.fillMaxWidth(),enabled=enabled){Text("Ask once")}
            TextButton({action="Delete reflection"},enabled=enabled){Text("Delete reflection")}
        }
        if(marker!=null && view.progress.pending==null){
            HorizontalDivider()
            Text("Personal Universe",style=MaterialTheme.typography.titleMedium)
            val star=view.star
            if(star!=null){
                Text(star.title)
                OutlinedButton({entry(star)},Modifier.fillMaxWidth(),enabled=enabled){Text("Open journal entry")}
                TextButton({action="Unlink star"},enabled=enabled){Text("Unlink star")}
            } else {
                OutlinedButton({picker=true},Modifier.fillMaxWidth(),enabled=enabled){Text("Link a Journal star")}
                Text("Or write a new entry, mark a milestone and come back to link it.")
                TextButton({entry(null)},enabled=enabled){Text("Write in Journal")}
            }
        }
        OutlinedButton(plan,Modifier.fillMaxWidth(),enabled=enabled){Text("Plan a small step")}
        CalendarChoice("Correct result",row.kind?.label ?: "Log only",enabled && row.day<=view.today){done->
            for(kind in listOf<Outcome?>(null)+Outcome.entries.filter { it.fits(view.target.goal) })
                TextButton({correction=kind;action="Change result";done()},enabled=kind!=row.kind){Text(kind?.label ?: "Log only")}
        }
        TextButton({action="Remove check-in"},enabled=enabled){Text("Remove check-in")}
        if(vault.message.isNotBlank())Text(vault.message)
    }
    if(action.isNotEmpty()){
        val warning=when(action){
            "Unlink star"->"Keep both the Journal star and check-in, and remove their connection?"
            "Delete reflection"->"Permanently remove the reflection? The check-in stays."
            else->(if(action=="Remove check-in")"Remove this check-in and its note?" else "Change to "+(correction?.label ?: "Log only")+"?")+
                " Recalculating progress can change earned markers and remove links. Journal stars stay saved."
        }
        ConfirmCalendar(warning,action,{action=""}){
            val current=action
            action=""
            controller.calendarWrite("Climb updated.",after){db->
                db.climb.fresh(view)
                when(current){
                    "Unlink star"->db.climb.link(view,null)
                    "Delete reflection"->db.climb.saveNote(view,null,false)
                    "Remove check-in"->db.climb.remove(row.id,view.target.habit,row.day)
                    else->db.climb.classify(view,correction)
                }
            }
        }
    }
}

@Composable
private fun StarPicker(controller:VaultController,view:ClimbView,enabled:Boolean,close:()->Unit,after:()->Unit){
    val pages=remember{mutableStateListOf<ClimbStar?>(null)}
    val page=pages.last()
    var selected by remember(page){mutableStateOf<ClimbStar?>(null)}
    var stars by remember(page){mutableStateOf<List<ClimbStar>?>(null)}
    var failed by remember(page){mutableStateOf(false)}
    LaunchedEffect(page){
        try{ stars=controller.readForScreen{store,signal->store.climb(signal){stars(page)}} }
        catch(cancel:CancellationException){throw cancel}
        catch(_:Exception){failed=true}
    }
    CalendarDialog("Journal stars",close){
        Text("Choose an unlinked milestone. The Journal entry and its sharing settings stay unchanged.")
        val data=stars
        if(failed)Text("Reopen the milestone to try again.")
        else if(data==null)LinearProgressIndicator()
        else{
            if(data.isEmpty())Text("No unlinked stars yet.")
            key(page){
                LazyColumn(Modifier.weight(1f)){
                    items(data.take(32),key={it.id}){s->
                        TextButton({selected=s},Modifier.fillMaxWidth()){
                            Text(s.title+" · "+java.time.Instant.ofEpochMilli(s.day).atZone(view.zone).toLocalDate().label())
                        }
                    }
                }
            }
            Row{
                TextButton({pages.removeAt(pages.lastIndex)},enabled=pages.size>1){Text("Newer")}
                TextButton({pages.add(data[31])},enabled=data.size>32){Text("Older")}
            }
        }
    }
    selected?.let { star->
        ConfirmCalendar("Link this check-in to “"+star.title+"” in Personal Universe? No note text will be copied.","Link star",{selected=null}){
            selected=null
            if(enabled)controller.calendarWrite("Milestone linked.",after){it.climb.link(view,star)}
        }
    }
}
