package com.nullxoid.android.edge

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun PlanningPanel(vault: VaultController, moved: (PlanItem)->Unit, calendar: (LocalDate) -> Unit) {
    val session by vault.activePlanning.collectAsState()
    val current = session ?: return
    key(current) {
        val close = { vault.dismissPlanning(current) }
        DisposableEffect(current) { onDispose { close() } }
        LaunchedEffect(current) {
            while (current.active()) delay(500)
            close()
        }
        when (current) {
            is Planning -> CreatePlan(vault,current,close) { close(); calendar(it) }
            is Moving -> MovePanel(vault,current,close) { item -> close(); moved(item) }
            is Asking -> AskOnce(vault,current,close)
        }
    }
}

private fun LocalDate.longLabel() = format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL))

@Composable
internal fun CheckField(label: String, selected: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(selected,role=Role.Checkbox,onValueChange=change),
        verticalAlignment=Alignment.CenterVertically) {
        Checkbox(selected,onCheckedChange=null)
        Spacer(Modifier.width(12.dp))
        Text(label)
    }
}

private class PlanDraft {
    var title by mutableStateOf("")
    var notes by mutableStateOf("")
    var task by mutableStateOf(false)
    var day by mutableStateOf<LocalDate?>(null)
    var start by mutableIntStateOf(-1)
    var end by mutableIntStateOf(-1)
    var link by mutableStateOf(false)
    var applied by mutableStateOf<WorkBlock?>(null)
    var limit by mutableStateOf("")
    fun clearBlock() {
        if (applied != null) end = -1
        applied = null
    }
    fun fields() = PlanFields(checkNotNull(day),title,notes,task,start,end,applied,link)
}

@Composable
private fun CreatePlan(vault: VaultController, session: Planning, close: () -> Unit, calendar: (LocalDate) -> Unit) {
    val source = session.source
    val scope = rememberCoroutineScope()
    val draft = remember { PlanDraft() }
    var showPreference by remember { mutableStateOf(false) }
    var checked by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var offer by remember { mutableStateOf<WorkBlock?>(null) }
    var ready by remember { mutableStateOf<PlanPreview?>(null) }
    var saved by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(true) }
    var failure by remember { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf(false) }
    suspend fun runStep(action: suspend () -> Unit) {
        try { action() }
        catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) {
            session.edit()
            failure = if (ready == null) "This source or preference is unavailable. Reopen the original to start again."
                else "Couldn’t confirm the save. Check Calendar before starting another review."
        } finally { busy = false }
    }
    fun launchStep(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        vault.interacted()
        scope.launch { runStep(action) }
    }
    LaunchedEffect(session) {
        runStep { showPreference = vault.planningRead(session) { it.open(source) } }
    }
    LaunchedEffect(offer,saved) {
        val block = offer ?: return@LaunchedEffect
        if (!saved) {
            while (block.validAt(System.currentTimeMillis())) delay(500)
            if (draft.applied != null) close() else offer = null
        }
    }
    val review = ready
    when {
        failure != null -> CalendarSheet("Review closed",close) { Text(failure.orEmpty()) }
        saved -> CalendarSheet("Saved in Calendar",close) {
            Text(draft.title,style=MaterialTheme.typography.titleLarge)
            Text(checkNotNull(draft.day).longLabel())
            Button({calendar(checkNotNull(draft.day))}) { Text("View in Calendar") }
            OutlinedButton(close) { Text("Return to original") }
        }
        busy -> CalendarSheet("Private plan",close) { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        picking -> {
            var selected by remember { mutableStateOf(draft.day ?: LocalDate.now()) }
            CalendarSheet("Choose a day",{picking=false}) {
                MonthGrid(selected, emptyMap(), LocalDate.now(),currentDay={selected}) { selected=it }
                Button({
                    draft.clearBlock()
                    draft.day=selected
                    picking=false
                }) { Text("Use "+selected.longLabel()) }
            }
        }
        review != null -> ConfirmPlan(review,close,edit={ next ->
            session.edit()
            ready=null
            if (next != null) {
                draft.start=next.start()
                draft.end=next.end()
            }
        }) { overlap ->
            launchStep {
                vault.confirmPlan(session,review,overlap)
                saved=true
            }
        }
        else -> CalendarSheet("Plan this",close) {
            Text(if (source.writer == null) "Original journal passage" else "Your original words",
                style=MaterialTheme.typography.labelLarge)
            TitleChoice(source.original,"Use original as title",draft)
            source.wording?.let {
                Text("Saved wording",style=MaterialTheme.typography.labelLarge)
                TitleChoice(it,"Use saved wording as title",draft)
            }
            Text("Choose a title above or write your own. Nothing is sent to a model.",style=MaterialTheme.typography.bodySmall)
            PrivateField("Plan title",draft.title,false,true,512,1,{draft.limit="Title limit reached (512 bytes)."}) {
                draft.title=it; draft.limit=""
            }
            PrivateField("Private notes (optional)",draft.notes,false,true,4096,2,{draft.limit="Notes limit reached (4096 bytes)."}) {
                draft.notes=it; draft.limit=""
            }
            if (draft.limit.isNotEmpty()) Text(draft.limit,color=MaterialTheme.colorScheme.error)
            Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                FilterChip(!draft.task,{ if (draft.task) { draft.task=false; draft.end=-1 } },{Text("Activity")})
                FilterChip(draft.task,{
                    if (!draft.task) {
                        draft.clearBlock()
                        draft.task=true; draft.start=-1; draft.end=-1
                    }
                },{Text("Task")})
            }
            OutlinedButton({picking=true},Modifier.fillMaxWidth()) {
                Text(draft.day?.longLabel() ?: "Choose a day")
            }
            if (draft.day == null) Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                TextButton({ draft.day=LocalDate.now() }) { Text("Today") }
                TextButton({ draft.day=LocalDate.now().plusDays(1) }) { Text("Tomorrow") }
            }
            Text(if (draft.task) "Due time is optional." else "Leave both times blank for a date-only activity.")
            if (!draft.task) TimeEntry("Start",PlanTime.clock(draft.start),true) {
                draft.clearBlock()
                draft.start=PlanTime.minute(it) ?: -1
            }
            TimeEntry(if (draft.task) "Due" else "End",PlanTime.clock(draft.end),true) {
                draft.applied=null
                draft.end=PlanTime.minute(it) ?: -1
            }
            if (!draft.task && showPreference) {
                if (checking) LinearProgressIndicator(Modifier.fillMaxWidth())
                else if (!checked) TextButton({
                    if (!checking) {
                        checking=true
                        scope.launch {
                            try {
                                offer=vault.planningRead(session) { it.preference(source) }
                                checked=true
                            } catch (stop: CancellationException) { throw stop }
                            catch (_: Exception) { close() }
                            finally { checking=false }
                        }
                    }
                }) { Text("Check my work block preference") }
                else BlockChoice(draft,offer,session)
            }
            CheckField("Link to original",draft.link) { draft.link=it }
            if(draft.link) Text("Show the source and any applied preference in Connections. No change to sharing.",
                style=MaterialTheme.typography.bodySmall)
            val valid = draft.start < 0 || draft.start != draft.end
            if (!valid) Text("Choose different start and end times.",color=MaterialTheme.colorScheme.error)
            else if (draft.end in 0 until draft.start) Text("Ends the next day")
            Button({
                val fields = draft.fields()
                launchStep { ready=vault.planningRead(session) { session.preview(it,fields) } }
            },enabled=!checking && draft.day != null && draft.title.isNotBlank() && valid &&
                draft.title.safeCalendarText(512) && draft.notes.safeCalendarText(4096)) { Text("Review private plan") }
            TextButton(close) { Text("Cancel") }
        }
    }
}

@Composable
private fun TitleChoice(value: String, action: String, draft: PlanDraft) {
    Text(value)
    if (value.isNotBlank() && value.safeCalendarText(512)) {
        OutlinedButton({ draft.title=value; draft.limit="" }) { Text(action) }
    } else Text("Write a shorter title below (up to 512 bytes).")
}

@Composable
private fun BlockChoice(draft: PlanDraft, offer: WorkBlock?, session: Planning) {
    if (offer == null) {
        Text("No usable work block. Set the end time manually or review Preferences in Memory.")
        return
    }
    val day = draft.day
    val end = day?.let { preferredEnd(it,draft.start,offer.minutes,session.zone) }
    Text(offer.scope.label+" · "+offer.minutes+" minutes")
    when {
        day == null || draft.start < 0 -> Text("Choose a date and start time to use this duration.")
        end == null -> Text("Check the clock change. Set the times manually in Calendar.")
        draft.applied != null -> TextButton({draft.clearBlock()}) { Text("Remove preference") }
        else -> OutlinedButton({ draft.end=end; draft.applied=offer }) {
            Text("Apply · end at "+displayMinute(end,LocalFullClock.current)+if (end < draft.start) " next day" else "")
        }
    }
}


@Composable
private fun ConfirmPlan(review: PlanPreview, close: () -> Unit, edit: (PlanTime?) -> Unit, save: (Boolean) -> Unit) {
    val item = review.item
    val conflict = review.conflicts
    var overlap by remember(review) { mutableStateOf(false) }
    CalendarSheet(if (item.task) "Review task" else "Review activity",close) {
        Surface(Modifier.fillMaxWidth(),shape=MaterialTheme.shapes.extraLarge,
            color=MaterialTheme.colorScheme.surfaceContainer) {
            Column(Modifier.padding(18.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
                Text(item.title,style=MaterialTheme.typography.titleLarge)
                HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
                Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    LineIcon(Glyph.CALENDAR,MaterialTheme.colorScheme.primary)
                    Column(Modifier.weight(1f)) {
                        Text(item.day.longLabel(),style=MaterialTheme.typography.titleMedium)
                        Text(item.clockLabel(),color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (item.notes.isNotBlank()) Text(item.notes)
                review.block?.let { Text(it.scope.label+" · "+it.minutes+" minutes") }
            }
        }
        if (!item.task && item.start >= 0 && item.end >= 0) {
            HorizontalDivider()
            Text("Checks timed activities in Edge",style=MaterialTheme.typography.labelMedium)
            when {
                conflict.uncertain -> Text("A clock change affects this interval. Choose other times or review it manually in Calendar.")
                conflict.minutes == 0 -> Text("No overlap found.")
                else -> {
                    ConflictChart(item.time,conflict)
                    conflict.alternative?.let { slot ->
                        OutlinedButton({edit(slot)}) { Text("Try "+slot.clockLabel(item.day)) }
                    } ?: Text("No later slot fits today. Edit the day or times to choose another.")
                    CheckField("Keep this overlap",overlap) { overlap=it }
                }
            }
        }
        if(review.link) Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            LineIcon(Glyph.LINK,MaterialTheme.colorScheme.primary)
            Text("Linked to original · Private",style=MaterialTheme.typography.labelLarge)
        }
        Text("This private copy stays in Calendar if you delete the original. It won’t log time, share the source or add a memory.",
            Modifier.padding(horizontal=6.dp,vertical=8.dp),style=MaterialTheme.typography.bodyMedium,
            color=MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Button({save(overlap)},Modifier.weight(1f).heightIn(min=48.dp),
                enabled=!conflict.uncertain && (conflict.minutes == 0 || overlap)) {
                Text(if (item.task) "Save private task" else "Save private activity")
            }
            ToolButton(Glyph.EDIT,"Edit plan") { edit(null) }
        }
    }
}

@Composable
private fun AskOnce(vault: VaultController, session: Asking, close: () -> Unit) {
    val item = session.item
    val scope = rememberCoroutineScope()
    var date by remember { mutableStateOf(true) }
    var time by remember { mutableStateOf(item.time != null) }
    var title by remember { mutableStateOf(false) }
    var review by remember { mutableStateOf<Disclosure?>(null) }
    var answer by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    val choice = review
    key(choice) {
        CalendarSheet("Discuss · Ask once",close) {
            Text("One plan · On this device",style=MaterialTheme.typography.labelLarge)
            Text("This temporary answer uses only the fields you choose. It won’t enter chat history, Memory or a model.")
            if (choice == null) {
                CheckField("Date · "+item.day.longLabel(),date) { date=it }
                if (item.time != null) CheckField("Time · "+item.select(false,true,false).timeText,time) { time=it }
                CheckField(if (title) "Title · "+item.title else "Include title",title) { title=it }
                HorizontalDivider()
                val fields = item.select(date,time,title)
                val options = PlanQuestion.entries.filter(fields::available)
                if (options.isEmpty()) Text("Choose at least one field.")
                else Text("Choose a question",style=MaterialTheme.typography.titleMedium)
                for (q in options) OutlinedButton({
                    if (session.active() && review == null) review=session.preview(date,time,title,q)
                }) { Text(q.prompt) }
            } else {
                Text(choice.question.prompt,style=MaterialTheme.typography.titleLarge)
                choice.fields.day?.let { Text("Date · $it") }
                choice.fields.timeText?.let { Text("Time · $it") }
                choice.fields.title?.let { Text("Title · $it") }
                val result = answer
                when {
                    result != null -> {
                        HorizontalDivider()
                        Text(result,style=MaterialTheme.typography.headlineSmall)
                        Button(close) { Text("Done") }
                    }
                    busy -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    else -> {
                        Button({
                            if (!busy && answer == null) {
                                busy=true
                                scope.launch {
                                    try { answer=vault.useOnce(session,choice) }
                                    catch (cancel: CancellationException) { throw cancel }
                                    catch (_: Exception) { close() }
                                }
                            }
                        }) { Text("Use once") }
                        TextButton({session.edit(); review=null}) { Text("Change fields") }
                    }
                }
            }
        }
    }
}
