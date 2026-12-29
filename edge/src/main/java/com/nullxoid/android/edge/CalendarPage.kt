package com.nullxoid.android.edge

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.nullxoid.android.edge.vault.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

private val fullDate get() = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.getDefault())

internal data class PlanEdit(val initial: PlanItem, val chooseDate: Boolean = false,
    val linkedTap: HabitTap? = null, val timerId: String? = null, val fromPlan: Boolean = false, val review: SessionTimer? = null)

internal class CalendarState(val controller: VaultController,val visit:CalendarVisit=CalendarVisit()) {
    var tab by mutableIntStateOf(0)
    var day by mutableStateOf(LocalDate.now())
    var editing by mutableStateOf<PlanEdit?>(null)
    var viewing by mutableStateOf<String?>(null)
    var editingRule by mutableStateOf<Routine?>(null)
    var editingHabit by mutableStateOf<Habit?>(null)
    var detail by mutableStateOf<String?>(null)
    var observing by mutableStateOf<HabitTap?>(null)
    var reflecting by mutableStateOf(false)
    var historyHabit by mutableStateOf<String?>(null)
    var showDay by mutableStateOf(false)
    var repeat by mutableStateOf<PlanItem?>(null)
    var picker by mutableStateOf<Triple<Routine,List<PlanItem>,HabitTap?>?>(null)
    var finishing by mutableStateOf<PlanItem?>(null)
    var pendingFinish by mutableStateOf<SessionTimer?>(null)
    var showSun by mutableStateOf(false)
    val reviewList = LazyListState()
    var showNext by mutableStateOf(false)
    var timerConfirm by mutableStateOf<SessionTimer?>(null)

    fun openTask(task: TaskRef) {
        day = task.day
        viewing = task.id
        detail = null
    }
    fun log(r: Routine, week: CalendarWeek, tap: HabitTap? = null) {
        val d = tap?.day ?: day
        val existing = week.items.filter { it.routineId==r.id && it.day==d && !it.done }
        if (existing.size>1) picker=Triple(r,existing,tap)
        else editing = PlanEdit(existing.singleOrNull()?.copy(done=true) ?: week.newSession(r,d),linkedTap=tap,fromPlan=existing.isNotEmpty())
    }
    fun start(p: PlanItem, resumePlan: Boolean = false) {
        val timer = SessionTimer(calendarId(),p.title,LocalDate.now(),p.routineId,p.linkedTask?.takeUnless { it.done },
            if (resumePlan) p.id else null,0L,android.os.SystemClock.elapsedRealtime(),System.currentTimeMillis(),boot=controller.bootNumber())
        controller.calendarWrite("Timer started.",{day=timer.day;tab=1;repeat=null}) { it.setTimer(timer,true) }
    }
}

@Composable
internal fun CalendarPage(controller: VaultController, vault: VaultView,
                          visit: CalendarVisit, showTimer: Boolean=false, opened: () -> Unit={}) {
    var covered by remember(vault.epoch) {
        mutableStateOf(controller.app.getSharedPreferences("appearance",android.content.Context.MODE_PRIVATE)
            .getBoolean("coverCalendar",false))
    }
    if(covered) {
        Text("Calendar",style=MaterialTheme.typography.headlineLarge)
        Text("Your plans and timer are hidden.")
        Button({covered=false}) { Text("Show calendar") }
        return
    }
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            val current=LocalDateTime.now()
            value=current
            delay(60_000L-current.second*1000L-current.nano/1_000_000L)
        }
    }
    val today=now.toLocalDate()
    val ui=remember(controller){ CalendarState(controller,visit).also {
        it.day=if(showTimer) LocalDate.now() else visit.day
        it.tab=if(showTimer) 1 else visit.tab
    } }
    LaunchedEffect(showTimer) { if(showTimer) opened() }
    var lastToday by remember { mutableStateOf(today) }
    LaunchedEffect(today) {
        if(ui.day==lastToday && ui.editing==null && ui.detail==null && ui.viewing==null &&
            ui.editingRule==null && ui.editingHabit==null && !ui.reflecting && ui.observing==null &&
            ui.picker==null && ui.historyHabit==null && !ui.showDay && !ui.showNext && controller.activePlanning.value==null && ui.repeat==null && ui.finishing==null) ui.day=today
        lastToday=today
    }
    val timeline=visit.timeline
    val collapsed=visit.collapsed
    val day=ui.day
    var finding by remember { mutableStateOf(false) }
    var removing by remember { mutableStateOf<PlanItem?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var failed by remember(day,retry,vault.journalVersion) { mutableStateOf(false) }
    var ready by remember(day,retry,vault.journalVersion) { mutableStateOf(false) }
    var pair by remember(day,retry) { mutableStateOf<Pair<Agenda,CalendarWeek>?>(null) }
    val list=remember(ui.tab) { LazyListState() }
    val focus=remember { FocusRequester() }
    var unavailable by remember(day) { mutableStateOf(false) }
    SideEffect {
        if(visit.day!=day || visit.tab!=ui.tab) {
            visit.expanded=null
            visit.target=null
            visit.position=null
        }
        visit.day=day
        visit.tab=ui.tab
    }
    DisposableEffect(list) {
        onDispose {
            if(list.layoutInfo.totalItemsCount>0) {
                val index=list.firstVisibleItemIndex
                visit.position=ListPosition(index,list.firstVisibleItemScrollOffset,
                    list.layoutInfo.visibleItemsInfo.firstOrNull { it.index==index }?.key as? String)
            }
        }
    }
    LaunchedEffect(day,retry,vault.journalVersion) {
        try {
            val loaded=controller.readForScreen { store, signal -> store.agenda(day,signal) to store.calendarWeek(day,signal) }
            // Expand before the first list measurement. An animated collapsed row otherwise
            // clamps scrollToItem to the bottom of a short day, hiding its detail below the fold.
            visit.target?.let { target ->
                visit.expanded=loaded.first.items.firstOrNull {
                    it.id==target.id && it.revision==target.revision
                }?.id
            }
            pair=loaded
            ready=true
        } catch(stop: CancellationException){throw stop}
        catch(_: Exception){pair=null;failed=true}
    }
    val agenda=pair?.first
    val week=pair?.second
    val enabled=!vault.busy && week!=null && ready
    val hasSchedule=agenda!=null && (agenda.overnight.isNotEmpty() || agenda.items.any { it.start>=0 || it.end>=0 })
    val order=remember(agenda,day,now,timeline) {
        if(agenda!=null && timeline && hasSchedule) TimelineOrder(agenda,day,now) else null
    }
    LaunchedEffect(ready,day,ui.tab,list) {
        if(!ready || agenda==null || week==null) return@LaunchedEffect
        val target=visit.target
        val restore=visit.position
        // Month, date/actions, optional status and timer precede the first schedule section.
        val header=2+(if(vault.message.isNotBlank()) 1 else 0)+(if(week.timer!=null) 1 else 0)
        fun index(id: String): Int? {
            if(ui.tab!=0) return null
            if(order!=null) return order.index(id)?.plus(header)
            val task=agenda.tasks.indexOfFirst { it.id==id }
            if(task>=0) return header+1+task
            val activity=agenda.activities.indexOfFirst { it.id==id }
            if(activity<0) return null
            return header+1+activity+(if(agenda.tasks.isEmpty()) 0 else agenda.tasks.size+1)
        }
        if(target!=null) {
            val item=agenda.items.singleOrNull { it.id==target.id && it.revision==target.revision }
            if(item==null) unavailable=true
            else {
                withFrameNanos { }
                index(item.id)?.let { list.scrollToItem(it) }
                if(order!=null) {
                    withFrameNanos { }
                    if(visit.expanded==item.id) runCatching { focus.requestFocus() }
                }
            }
        } else if(restore!=null) {
            withFrameNanos { }
            val anchor=restore.key?.removePrefix("when-")?.let { index(it) }
            list.scrollToItem(anchor ?: if(restore.key==null) restore.index else 0,
                if(restore.key!=null && anchor==null) 0 else restore.offset)
        }
        visit.position=null
        visit.target=null
    }
    LaunchedEffect(ui.pendingFinish,week,enabled) {
        val stopped=ui.pendingFinish ?: return@LaunchedEffect
        if(!enabled || stopped.day.weekStart()!=week.first) return@LaunchedEffect
        val active=week.timer ?: return@LaunchedEffect
        if(active.id!=stopped.id || active.running) return@LaunchedEffect
        ui.pendingFinish=null
        val rule=week.routine(stopped.routine)
        val base=if(stopped.source!=null) week.items.find { it.id==stopped.source && !it.done }
            ?: return@LaunchedEffect else PlanItem(stopped.day,stopped.title,linkedTask=stopped.task?.takeUnless { it.done },
                routineId=rule?.id,steps=rule?.steps.orEmpty())
        ui.editing=PlanEdit(base.copy(done=true,minutes=(stopped.accumulated/60000).toInt()),
            timerId=stopped.id,fromPlan=true,review=stopped)
    }
    fun save(item: PlanItem, delete: Boolean=false, choice: SessionChoice=SessionChoice(), confirmed: Boolean=false) {
        if(!delete && item.task && item.done && !confirmed &&
            agenda?.tasks?.find{it.id==item.id}?.done!=true && week?.routines?.any{it.task?.id==item.id}==true){
            ui.finishing=item
            return
        }
        val showLinks=choice.existingTap!=null || choice.newAction!=null || choice.timer!=null ||
            (item.routineId!=null && item.revision==0L)
        val notice=if(delete) "Entry deleted." else if(item.task) "Task saved in the vault." else "Activity saved in the vault."
        controller.calendarWrite(notice, {
            if(ui.viewing==null || item.task) ui.day=item.day
            ui.editing=null
            ui.finishing=null
            removing=null
            if(!delete && !item.task && item.done && showLinks && ui.viewing==null) ui.detail=item.id
        }) { db ->
            choice.newAction?.let { id ->
                val h=checkNotNull(week).habits.single{h->h.actions.any{it.id==id}}
                db.climb.checkAction(h,h.actions.single{it.id==id})
            }
            db.save(item,choice,delete)
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(bottom=6.dp),horizontalArrangement=Arrangement.spacedBy(4.dp)) {
            listOf("Calendar","Routines","Habits").forEachIndexed { index,label ->
                val selected=ui.tab==index
                Surface(shape=RoundedCornerShape(18.dp),modifier=Modifier.weight(1f)
                    .selectable(selected=selected,role=Role.Tab,onClick={ui.tab=index}),
                    color=if(selected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                    Box(Modifier.heightIn(min=48.dp).padding(horizontal=3.dp),contentAlignment=Alignment.Center) {
                        Text(label,style=MaterialTheme.typography.labelLarge)
                    }
                }
            }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("calendar-agenda"),state=list,
            verticalArrangement=Arrangement.spacedBy(10.dp)) {
            if(failed) item { TextButton(onClick={retry++}) { Text("Unable to load calendar. Retry") } }
            else if(week==null) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            if(ui.tab==0) {
                item {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Text("Private to this vault",Modifier.weight(1f),style=MaterialTheme.typography.bodySmall)
                        TextButton(enabled=enabled,onClick={finding=true}) { Text("Find task") }
                        TextButton(onClick={ui.day=LocalDate.now()}) { Text("Today") }
                    }
                    MonthGrid(day,agenda?.counts.orEmpty(),today,collapsed,
                        toggle={ visit.collapsed=!collapsed },currentDay={ui.day}) { ui.day=it }
                }
            } else item { WeekHeader(ui) }
            if(vault.message.isNotBlank()) item {
                Text(vault.message,Modifier.semantics { liveRegion=LiveRegionMode.Polite },style=MaterialTheme.typography.bodyMedium)
            }
            if(week!=null && agenda!=null) {
                week.timer?.let { timer -> item { TimerPanel(ui,week,timer,enabled) } }
                when(ui.tab) {
                    0 -> {
                        item {
                            Row(verticalAlignment=Alignment.CenterVertically) {
                                Text(day.format(fullDate),Modifier.weight(1f).semantics { heading() },
                                    style=MaterialTheme.typography.titleLarge)
                                ToolButton(if(timeline) Glyph.LIST else Glyph.TIME,
                                    if(timeline) "Show list" else "Show timeline") { visit.timeline=!timeline }
                            }
                            if(unavailable) Text("This plan changed. Check the current day.",color=MaterialTheme.colorScheme.error)
                            Row(Modifier.fillMaxWidth().padding(top=8.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                Button({ui.editing=PlanEdit(PlanItem(day,task=true))},Modifier.weight(1f),enabled=enabled){Text("Add task")}
                                OutlinedButton({ui.editing=PlanEdit(PlanItem(day))},Modifier.weight(1f),enabled=enabled){Text("Add activity")}
                            }
                            DayTools(ui,week,agenda,now,enabled)
                            val count=week.events.count{it.day==day}
                            if(count>0) TextButton(onClick={ui.showDay=true}) { Text("Habits · $count "+if(count==1)"check-in  ›" else "check-ins  ›") }
                            if(agenda.items.isEmpty() && agenda.overnight.isEmpty() && count==0) Text("Add an outcome or plan some time.",
                                Modifier.padding(vertical=8.dp))
                        }
                        val detail: @Composable (PlanItem)->Unit = { plan ->
                            PlanCard(plan,now,enabled,agenda.totals[plan.id],ui::openTask,
                                move=if(plan.moveLimit(week.timer)==null) ({controller.move(plan)}) else null,
                                ask={controller.askOnce(plan)},edit={ui.editing=PlanEdit(plan)},remove={removing=plan},
                                action={if(plan.task) save(plan.copy(done=!plan.done)) else ui.repeat=plan},
                                openSession={ui.detail=plan.id},
                                log={ui.editing=PlanEdit(plan.copy(done=true),fromPlan=true)},
                                rule=week.routine(plan.routineId)?.title,linked=plan.id in agenda.linked)
                        }
                        if (order!=null) {
                            dayTimeline(order,agenda,day,week.priorities,visit,focus,{ui.day=it},detail)
                        }
                        if(!timeline || !hasSchedule) {
                            if(agenda.tasks.isNotEmpty()) item { SectionTitle("Tasks · "+agenda.taskProgress) }
                            items(agenda.tasks,key={it.id}) { detail(it) }
                            if(agenda.activities.isNotEmpty()) item { SectionTitle("Activities") }
                            items(agenda.activities,key={it.id}) { detail(it) }
                        }
                        if(day>=today) items(week.suggestions(day)) { r ->
                            OutlinedButton(enabled=enabled,onClick={
                                if(day==today) ui.log(r,week) else ui.editing=PlanEdit(week.newSession(r,day,false))
                            }) { Text("Routine · "+r.title+" · "+if(day==today) "Log session" else "Plan session") }
                        }
                    }
                    1 -> routineList(ui,week,enabled)
                    2 -> habitList(ui,week,enabled)
                }
            }
        }
    }
    val canResume=ready && week!=null && !finding && removing==null && ui.editing==null &&
        ui.viewing==null && ui.editingRule==null && ui.editingHabit==null && ui.detail==null &&
        ui.observing==null && !ui.reflecting && ui.historyHabit==null && !ui.showDay && ui.repeat==null &&
        ui.picker==null && ui.finishing==null && ui.pendingFinish==null && !ui.showSun &&
        !ui.showNext && ui.timerConfirm==null
    if(canResume && visit.climb==null && ui.tab in 1..2)
        Returnable(if(ui.tab==2) ReturnArea.HABITS else ReturnArea.ROUTINES)
    if(week!=null && ui.editing==null && ui.editingHabit==null)visit.climb?.let { target ->
        ClimbPage(ui,vault,week,target,today,enabled,canResume)
    }
    if(finding) TaskPicker(controller,vault.journalVersion,"Find task",{finding=false}) { finding=false;ui.openTask(it) }
    if(ui.editing==null && ui.finishing==null && (ready || failed)) ui.viewing?.let { id ->
        TaskProgressDialog(controller,vault,agenda?.tasks?.find { it.id==id },
            agenda?.totals?.get(id) ?: ActivityTotals(),agenda==null && !failed,close={ui.viewing=null},
            edit={ui.editing=PlanEdit(it)},save={save(it)},openRoutines={ task ->
                ui.viewing=null;ui.day=today;ui.tab=1
                if (week?.routines?.none{it.task?.id==task.id}==true) ui.editingRule=Routine(task=task)
            })
    }
    if(week!=null && ready){
        ui.editing?.let { edit ->
            PlanEditor(edit,vault,controller,week,{ui.editing=null}) { item,choice -> save(item,choice=choice) }
        }
        CalendarDialogs(ui,week,vault)
        if(ui.showSun) PlaceEditor(ui,week.place,vault)
        val planning by controller.activePlanning.collectAsState()
        if(ui.showNext && agenda!=null && planning !is Moving) PrioritySheet(ui,agenda,week,now,enabled)
    }
    ui.finishing?.let { item ->
        CalendarDialog("Finish task",{if(!vault.busy) ui.finishing=null}) {
            Text(item.title,style=MaterialTheme.typography.headlineSmall)
            Text("Saved activities and their time stay with this task. What should happen to the linked routines?")
            Button({save(item,confirmed=true)},enabled=enabled){Text("Finish and pause routines")}
            OutlinedButton({save(item,choice=SessionChoice(keepIndependent=true),confirmed=true)},enabled=enabled){
                Text("Finish and keep routines independent")
            }
        }
    }
    removing?.let { item ->
        AlertDialog(onDismissRequest={if(!vault.busy)removing=null},
            properties=DialogProperties(securePolicy=SecureFlagPolicy.SecureOn),
            title={Text(if(item.task)"Delete this task?" else "Delete this activity?")},
            text={Text(item.title+"\n"+item.day.format(fullDate)+
                (if(item.task) "\nLinked activities and routines will be kept separately."
                else "\nLinked habit entries will be kept separately.")+"\nThis cannot be undone.")},
            confirmButton={TextButton(enabled=enabled,onClick={save(item,true)}){Text(if(item.task)"Delete task" else "Delete activity")}},
            dismissButton={TextButton(enabled=enabled,onClick={removing=null}){Text("Keep")}})
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun PlanCard(item: PlanItem, now: LocalDateTime, enabled: Boolean,
                     totals: ActivityTotals?, openTask: (TaskRef) -> Unit,
                     move: (() -> Unit)?, ask: () -> Unit, edit: () -> Unit, remove: () -> Unit, action: () -> Unit,
                     openSession: () -> Unit = {}, log: () -> Unit = {}, rule: String? = null, linked: Boolean = false) {
    val late = item.overdue(now)
    val status = when {
        late -> "Overdue · "
        item.done && item.task -> "Done · "
        else -> ""
    }
    val primaryAction = when {
        !item.task -> "Plan again"
        item.done -> "Reopen"
        else -> "Done"
    }
    Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text(if (item.task) status + item.clockLabel() else item.displayStatus(), style = MaterialTheme.typography.labelLarge,
                color = if (late) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            if (item.task) {
                Column(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled,
                    onClickLabel = "View task progress") { openTask(item.taskRef()) }) {
                    Text(item.title, style = MaterialTheme.typography.titleMedium)
                    Text(totals?.summary ?: "View progress", color = MaterialTheme.colorScheme.primary)
                }
            } else {
                Text(item.title, style = MaterialTheme.typography.titleMedium)
                if (item.done && (item.start >= 0 || item.end >= 0))
                    Text("Schedule · " + item.clockLabel(), style = MaterialTheme.typography.bodySmall)
                item.linkedTask?.let { parent ->
                    TextButton(onClick = { openTask(parent) }, enabled = enabled) { Text("Task · " + parent.title) }
                }
            }
            if(linked) {
                val open=LocalCards.current
                TextButton({open(CardAnchor.Plan(item.id))},enabled=enabled) {
                    LineIcon(Glyph.LINK)
                    Spacer(Modifier.width(6.dp))
                    Text("Connections")
                }
            }
            if (rule!=null) Text("Routine · "+rule,style=MaterialTheme.typography.bodySmall)
            if(!item.task && item.done) TextButton(enabled=enabled,onClick=openSession){Text("View session ›")}
            if(!item.task && !item.done && item.day<=now.toLocalDate()) TextButton(enabled=enabled,onClick=log){Text("Log this activity")}
            if (item.notes.isNotBlank()) Text(item.notes)
            if(move!=null) TextButton(move,enabled=enabled) {
                LineIcon(Glyph.CALENDAR)
                Spacer(Modifier.width(6.dp))
                Text(if(item.task) "Move task" else "Move activity")
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                val inset = PaddingValues(horizontal=4.dp,vertical=8.dp)
                TextButton(modifier=Modifier.weight(1f),enabled=enabled,onClick=action,contentPadding=inset) {
                    Text(primaryAction)
                }
                TextButton(modifier=Modifier.weight(1.25f).semantics { contentDescription="Ask once in Discuss" },
                    enabled=enabled,onClick=ask,contentPadding=inset) {
                    DestinationSymbol(EdgePage.DISCUSS,LocalContentColor.current,Modifier.size(18.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Ask once")
                }
                ToolButton(Glyph.EDIT,"Edit",enabled,action=edit)
                ToolButton(Glyph.TRASH,"Delete",enabled,action=remove)
            }
        }
    }
}

@Composable
internal fun MonthGrid(day: LocalDate, counts: Map<LocalDate, Int>, today: LocalDate,
                       collapsed: Boolean = false, toggle: (() -> Unit)? = null,
                       currentDay: () -> LocalDate = { day }, select: (LocalDate) -> Unit) {
    val month = YearMonth.from(day)
    val locale = Locale.getDefault()
    val start = WeekFields.of(locale).firstDayOfWeek
    val offset = (month.atDay(1).dayOfWeek.value - start.value + 7) % 7
    val colors = MaterialTheme.colorScheme
    val first = day.with(java.time.temporal.TemporalAdjusters.previousOrSame(start))
    val min = LocalDate.of(1900,1,1)
    val max = LocalDate.of(2100,12,31)
    val title = day.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale))
    // Two presses can arrive before Compose publishes the next frame.
    fun advance(delta: Long) {
        val current = currentDay()
        val next = if (collapsed) current.plusWeeks(delta) else current.plusMonths(delta)
        select(next.coerceIn(min,max))
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        ToolButton(Glyph.LEFT,if (collapsed) "Previous week" else "Previous month",
            enabled=if (collapsed) first > min else month > YearMonth.from(min)) {
            advance(-1)
        }
        Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
            if (toggle==null) Text(title,style=MaterialTheme.typography.titleMedium)
            else TextButton(onClick=toggle,modifier=Modifier.semantics {
                contentDescription=if (collapsed) "Show full month" else "Show selected week"
            }) {
                Text(title,style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f,fill=false))
                LineIcon(if (collapsed) Glyph.DOWN else Glyph.UP)
            }
        }
        ToolButton(Glyph.RIGHT,if (collapsed) "Next week" else "Next month",
            enabled=if (collapsed) first.plusDays(6) < max else month < YearMonth.from(max)) {
            advance(1)
        }
    }
    val sizeMotion = if (toggle!=null && LocalMotionAllowed.current) Modifier.animateContentSize(tween(210)) else Modifier
    BoxWithConstraints(Modifier.fillMaxWidth().then(sizeMotion)) {
        // Text scales inside each day. Keep seven touch targets visible at 336 dp and above.
        val wide = maxWidth >= 336.dp
        val gridWidth = maxOf(maxWidth, 336.dp)
        val scroll = rememberScrollState()
        Column {
            if (!wide) Text("Swipe across the calendar for more days", style = MaterialTheme.typography.labelMedium)
            Column(Modifier.horizontalScroll(scroll).width(gridWidth)) {
                Row {
                    repeat(7) { col ->
                        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Text(start.plus(col.toLong()).getDisplayName(TextStyle.NARROW_STANDALONE, locale),
                                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                        }
                    }
                }
                repeat(if (collapsed) 1 else (offset + month.lengthOfMonth() + 6) / 7) { week ->
                    Row {
                        repeat(7) { col ->
                            val number = week * 7 + col + 1 - offset
                            val date = when {
                                collapsed -> first.plusDays(col.toLong())
                                number in 1..month.lengthOfMonth() -> month.atDay(number)
                                else -> null
                            }
                            if (date==null || date !in min..max) Spacer(Modifier.weight(1f))
                            else {
                                val count = counts[date] ?: 0
                                val active = date == day
                                val shape = RoundedCornerShape(16.dp)
                                val ink = if (active) colors.onPrimary else if (date == today) colors.primary else colors.onSurface
                                Column(Modifier.weight(1f).heightIn(min = 48.dp).clip(shape)
                                    .then(if (active) Modifier.background(colors.primary) else if (date == today)
                                        Modifier.border(1.dp, colors.primary, shape) else Modifier)
                                    .selectable(active, role = Role.Button) { select(date) }
                                    .semantics { contentDescription = date.format(fullDate) +
                                        (if (date == today) ", today" else "") + (if (count > 0) ", $count planned" else "") },
                                    verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                                    Text(date.dayOfMonth.toString(), color = ink, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                                    if (count > 0) Canvas(Modifier.size(5.dp)) { drawCircle(ink) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanEditor(edit: PlanEdit, vault: VaultView, controller: VaultController,
                       week: CalendarWeek, dismiss: () -> Unit, save: (PlanItem,SessionChoice) -> Unit) {
    val initial = edit.initial
    var item by remember { mutableStateOf(initial) }
    var from by remember { mutableStateOf(PlanTime.clock(item.start)) }
    var to by remember { mutableStateOf(PlanTime.clock(item.end)) }
    var showTime by remember { mutableStateOf(initial.start >= 0 || initial.end >= 0) }
    var picking by remember { mutableStateOf(edit.chooseDate) }
    var pendingDay by remember { mutableStateOf(initial.day) }
    var choosingTask by remember { mutableStateOf(false) }
    val initialMinutes = initial.minutes.takeIf { it > 0 }?.toString().orEmpty()
    var spent by remember { mutableStateOf(initialMinutes) }
    LaunchedEffect(item, from, to, pendingDay, picking, showTime, choosingTask, spent) { controller.interacted() }
    var limit by remember { mutableStateOf("") }
    var attempted by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    val start = PlanTime.minute(from)
    val end = PlanTime.minute(to)
    val logged = !item.task && item.done
    val futureLog = logged && item.day.isAfter(LocalDate.now())
    val minutes = if (logged) PlanTime.loggedMinutes(spent) else 0
    val candidate = item.copy(start = start ?: -2, end = end ?: -2, title = item.title.trim(), minutes = minutes,
        cue=if(logged) item.cue else "",checked=if(logged) item.checked else 0)
    val enabled = !vault.busy
    val selectedDay=item.day
    val needsWeek=logged && selectedDay.weekStart()!=week.first
    var outside by remember(selectedDay,needsWeek) { mutableStateOf<CalendarWeek?>(null) }
    var fetchFailed by remember(selectedDay,needsWeek) { mutableStateOf(false) }
    LaunchedEffect(selectedDay,needsWeek) {
        if(needsWeek) try {
            outside=controller.readForScreen { store,signal -> store.calendarWeek(selectedDay,signal) }
        }catch(stop: CancellationException){throw stop}catch(_: Exception){fetchFailed=true}
    }
    val context=outside ?: week
    val waiting=needsWeek && outside==null
    val rule=context.routine(item.routineId)
    val timed=edit.timerId==null && week.timer?.source==item.id
    // Use the times currently in the fields. A Saturday session may include a tap from Sunday.
    val available = remember(context, item.day, logged, candidate.time.overnight()) {
        context.availableTaps(candidate)
    }
    val initialChoice = suggestedTap(available, rule?.action, edit.linkedTap?.id,
        initial.done && initial.revision > 0 && !edit.fromPlan)
    var picked by remember(item.routineId,item.day,waiting) { mutableStateOf<SessionChoice?>(null) }
    val choice = picked?.let { selection ->
        if (selection.existingTap != null && available.none { it.id == selection.existingTap }) SessionChoice()
        else selection
    } ?: initialChoice
    val span=candidate.time.elapsed(item.day,java.time.ZoneId.systemDefault())
    fun close() {
        if (!enabled) return
        if (picking) picking = false
        else if (choice!=initialChoice || item != initial || spent != initialMinutes || from != PlanTime.clock(initial.start) || to != PlanTime.clock(initial.end)) confirmExit = true
        else dismiss()
    }
    Dialog(onDismissRequest = ::close, properties = DialogProperties(usePlatformDefaultWidth = false,
        securePolicy = SecureFlagPolicy.SecureOn, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface) {
            val margin = if (LocalConfiguration.current.screenWidthDp < 372) 12.dp else 18.dp
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = margin)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = ::close, enabled = enabled) { Text(if (picking) "Back" else "Cancel") }
                    Spacer(Modifier.weight(1f))
                    Button(enabled = enabled && (picking || !futureLog && !waiting && candidate.valid() &&
                        (!logged || candidate.start<0 || candidate.end<0 || span>0) &&
                        (rule==null || item.day>=rule.first) && (!timed || !logged && item.day==initial.day)), onClick = {
                        if (picking) {
                            item = item.copy(day = pendingDay)
                            picking = false
                        } else { attempted = true
                            save(candidate,
                                if(logged) choice.copy(timer=edit.timerId) else SessionChoice()) }
                    }) { Text(if (picking) "Use date" else if(edit.timerId!=null) "Save session" else if (item.task) "Save task" else "Save activity") }
                }
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(when {
                        edit.timerId!=null -> "Review session"
                        item.revision > 0 -> if (item.task) "Edit task" else "Edit activity"
                        item.task -> "New task"
                        logged -> "Log activity"
                        else -> "New activity"
                    },
                        Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                    if (picking) {
                        if (edit.chooseDate) Text("Choose another day. The title, times and task link carry over. Logged time and notes stay with the original.",
                            style = MaterialTheme.typography.bodyMedium)
                        MonthGrid(pendingDay, emptyMap(), LocalDate.now(),currentDay={pendingDay}) { pendingDay = it }
                        Text(pendingDay.format(fullDate))
                    } else {
                        edit.review?.let { t ->
                            Text("Tracked · "+timerText(t.accumulated),style=MaterialTheme.typography.titleLarge)
                            val format=if(LocalFullClock.current) "MMM d, yyyy HH:mm" else "MMM d, yyyy h:mm a"
                            val formatter=DateTimeFormatter.ofPattern(format,Locale.US).withZone(java.time.ZoneId.systemDefault())
                            if(t.started>0) Text("Started · "+formatter.format(java.time.Instant.ofEpochMilli(t.started)))
                            if(t.wall>0) Text("Stopped · "+formatter.format(java.time.Instant.ofEpochMilli(t.wall)))
                            if(t.uncertain) Text("Clock interrupted. Check the known minutes before saving.",color=MaterialTheme.colorScheme.error)
                            Text("Paused time is excluded. Adjust whole minutes below. Saving leaves linked tasks open.")
                            rule?.let { Text("Routine · "+it.title) }
                        }
                        Text(if (item.task) "What needs to be finished by this date?"
                            else "What are you planning or recording on this day?",
                            style = MaterialTheme.typography.bodyMedium)
                        TextButton(enabled = enabled, onClick = { pendingDay = item.day; picking = true }) {
                            Text((if (item.task) "Due date · " else "Activity date · ") + item.day.format(fullDate))
                        }
                        PrivateField("Title", item.title, false, enabled, 512, 1,
                            limitHit = { limit = "Title is too long." }) { item = item.copy(title = it); limit = "" }
                        if (!showTime) {
                            TextButton(enabled = enabled, onClick = { showTime = true }) {
                                Text(if (item.task) "Add due time" else "Add time")
                            }
                        } else {
                            val showStart = !item.task || initial.start >= 0
                            if(showStart) TimeEntry("Start",from,enabled) { from=it }
                            TimeEntry(if(item.task)"Due time" else "End",to,enabled) { to=it }
                            if (start == null || end == null)
                                Text("Choose a valid time.", color = MaterialTheme.colorScheme.error)
                            else if (!(if(item.task) candidate.time.valid() else candidate.time.validActivity()))
                                Text(if (item.task) "Due time must be later than the start on this day."
                                    else "Choose different times or leave one blank.", color = MaterialTheme.colorScheme.error)
                            else if(!item.task && start>=0 && end>=0 && span==0)
                                Text("Time is ambiguous or missing. Choose different times or clear them to log minutes.",color=MaterialTheme.colorScheme.error)
                            else if(!item.task && candidate.time.overnight()) Text("Ends next day · Counts on the start date")
                            if(!logged && !item.task && start!=null && start>=0 && end!=null && end>=0 && span>0)
                                EditConflictPreview(controller,candidate) { slot ->
                                    from=PlanTime.clock(slot.start())
                                    to=PlanTime.clock(slot.end())
                                }
                            TextButton(enabled = enabled, onClick = { from = ""; to = ""; showTime = false }) {
                                Text(if (item.task) "Use due date only" else "Remove times")
                            }
                        }
                        if (!item.task) {
                            item.linkedTask?.let { parent ->
                                Text("Linked to " + parent.title, style = MaterialTheme.typography.titleMedium)
                            }
                            Row {
                                TextButton(enabled = enabled, onClick = { choosingTask = true }) {
                                    Text(if (item.linkedTask == null) "Link to task" else "Change task")
                                }
                                if (item.linkedTask != null) TextButton(enabled = enabled,
                                    onClick = { item = item.copy(linkedTask = null) }) { Text("Unlink") }
                            }
                            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                                value = logged, enabled = enabled && edit.timerId==null, role = Role.Checkbox,
                                onValueChange = { item = item.copy(done = it) }),
                                verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = logged, onCheckedChange = null, enabled = enabled)
                                Text("Log as time spent", Modifier.padding(start = 12.dp))
                            }
                            if (logged) {
                                if (futureLog) Text("Choose today or an earlier date, or leave this activity planned.",
                                    color = MaterialTheme.colorScheme.error)
                                PrivateField(if(edit.timerId!=null)"Minutes spent · Adjust before saving" else "Minutes spent (optional)", spent, false, enabled, 4, 1) { spent = it }
                                when {
                                    minutes < 0 -> Text("Enter 1 to 1,440 minutes or leave blank.", color = MaterialTheme.colorScheme.error)
                                    minutes == 0 -> Text("Counts as one activity with no duration.", style = MaterialTheme.typography.bodySmall)
                                    else -> Text(PlanTime.duration(minutes) + " recorded")
                                }
                                if (span>0 && minutes!=span) {
                                    TextButton(enabled = enabled, onClick = { spent = span.toString() }) {
                                        Text("Use " + PlanTime.duration(span) + " from times")
                                    }
                                }
                            } else if (initial.minutes > 0) {
                                Text("Saving as planned removes the recorded time.", color = MaterialTheme.colorScheme.error)
                            } else if (item.linkedTask != null) {
                                Text("Planned time stays separate until you log it.", style = MaterialTheme.typography.bodySmall)
                            }
                            if(timed) Text("Review the active timer to log or move this plan.")
                            if(waiting) Text(if(fetchFailed) "Unable to load this week. Pick another date and retry." else "Loading habit entries…")
                            else SessionConnections(context,item,available,choice,enabled,{item=it},{picked=it})
                        }
                        PrivateField("Notes (optional)", item.notes, false, enabled, 4096,
                            limitHit = { limit = "Notes are too long." }) { item = item.copy(notes = it); limit = "" }
                        if (limit.isNotEmpty()) Text(limit, color = MaterialTheme.colorScheme.error)
                        if (attempted && enabled && vault.message.isNotBlank()) Text(vault.message, color = MaterialTheme.colorScheme.error)
                        Text("Save before locking. Unsaved changes clear when the vault locks.", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    if (choosingTask) TaskPicker(controller, vault.journalVersion, "Link to task", { choosingTask = false }) {
        item = item.copy(linkedTask = it)
        choosingTask = false
    }
    if (confirmExit) AlertDialog(onDismissRequest = { confirmExit = false },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text("Discard unsaved changes?") },
        confirmButton = { TextButton(onClick = dismiss) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("Keep editing") } })
}
