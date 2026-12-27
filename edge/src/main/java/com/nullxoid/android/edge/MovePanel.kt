package com.nullxoid.android.edge

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun MovePanel(vault: VaultController, session: Moving, close: ()->Unit, view: (PlanItem)->Unit) {
    val original=session.original
    val following=original.day.plusDays(1).takeIf { it.year<=2100 } ?: original.day
    val scope=rememberCoroutineScope()
    val format=DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)
    var choice by remember { mutableStateOf(MoveChoice(following,original.start)) }
    var picking by remember { mutableStateOf(false) }
    var confirming by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf<PlanItem?>(null) }
    var failure by remember { mutableStateOf<String?>(null) }
    var overlap by remember { mutableStateOf(false) }
    var review by remember(choice) { mutableStateOf<MoveReview?>(null) }
    var blocked by remember(choice) { mutableStateOf<String?>(null) }
    fun edit(next: MoveChoice) {
        if(next==choice || saving) return
        session.edit()
        choice=next
        confirming=false
        overlap=false
    }
    LaunchedEffect(choice) {
        val requested=choice
        try {
            val result=vault.planningRead(session) { session.preview(it,requested) }
            if(choice==requested) review=result
        } catch(stop: CancellationException) { throw stop }
        catch(problem: MoveBlocked) { blocked=problem.reason }
        catch(_: Exception) { blocked="Unable to check this move. Reopen the plan." }
    }
    val receipt=saved
    val error=failure
    val draft=review
    val kind=if(original.task) "task" else "activity"
    if(receipt!=null) {
        CalendarSheet("Plan moved",close) {
            Text(receipt.title,style=MaterialTheme.typography.titleLarge)
            Text(receipt.day.format(format)+" · "+receipt.clockLabel())
            Button({view(receipt)},Modifier.fillMaxWidth()) { Text("View destination day") }
            TextButton(close) { Text("Return to original day") }
        }
    } else if(error!=null) {
        CalendarSheet("Check Calendar",close) {
            Text(error)
            Button(close) { Text("Close") }
        }
    } else if(picking) {
        var day by remember { mutableStateOf(choice.day) }
        CalendarSheet("Choose a day",{picking=false}) {
            MonthGrid(day,emptyMap(),LocalDate.now(),currentDay={day}) { day=it }
            Button({edit(choice.copy(day=day)); picking=false}) { Text("Use "+day.format(format)) }
        }
    } else if(confirming && draft!=null) {
        fun revise() { if(!saving) { confirming=false; overlap=false } }
        CalendarSheet("Review move",::revise) {
            Text(original.title,style=MaterialTheme.typography.titleLarge)
            MoveSummary("From",original)
            MoveSummary("To",draft.item)
            Text("Only this $kind moves. Priority, links and recorded work stay intact.")
            if(draft.conflicts.minutes>0) {
                ConflictChart(draft.item.time,draft.conflicts)
                if(!saving) CheckField("Keep this overlap",overlap) { overlap=it }
            }
            if(saving) LinearProgressIndicator(Modifier.fillMaxWidth())
            Button({
                if(!saving) {
                    saving=true
                    scope.launch {
                        try {
                            vault.confirmMove(session,draft,overlap)
                            saved=draft.item.copy(revision=draft.item.revision+1)
                        } catch(stop: CancellationException) { throw stop }
                        catch(problem: MoveBlocked) { failure=problem.reason }
                        catch(_: Exception) { failure="The result is uncertain. Check the plan in Calendar before trying again." }
                        finally { saving=false }
                    }
                }
            },Modifier.fillMaxWidth(),enabled=!saving && (draft.conflicts.minutes==0 || overlap)) { Text("Move "+kind) }
            OutlinedButton(::revise,Modifier.fillMaxWidth(),enabled=!saving) { Text("Edit move") }
        }
    } else {
        CalendarSheet("Move "+kind,close) {
            Text(original.title,style=MaterialTheme.typography.titleLarge)
            Text("From "+original.day.format(format)+" · "+original.clockLabel(),color=MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton({picking=true},Modifier.fillMaxWidth()) { Text("New date · "+choice.day.format(format)) }
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                TextButton({edit(choice.copy(day=original.day))}) { Text("Original date") }
                TextButton({edit(choice.copy(day=LocalDate.now().plusDays(1)))}) { Text("Tomorrow") }
            }
            if(original.fixedLength) TimeEntry("Start",PlanTime.clock(choice.start),true) {
                edit(choice.copy(start=PlanTime.minute(it) ?: -1))
            } else Text(if(original.task) "The due time stays the same. Linked activities keep their own dates."
                else "This moves the date only. Use Edit to set times.")
            if(blocked!=null) Text(blocked.orEmpty(),color=MaterialTheme.colorScheme.error)
            else if(draft==null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else if(original.fixedLength) {
                Text(draft.item.clockLabel(),style=MaterialTheme.typography.titleMedium)
                if(draft.conflicts.minutes==0) Text("No timed overlap.",
                    Modifier.semantics { liveRegion=LiveRegionMode.Polite })
                else {
                    ConflictChart(draft.item.time,draft.conflicts)
                    val slot=draft.conflicts.alternative
                    if(slot==null) Text("No later opening fits on this date.")
                    else FilledTonalButton({edit(choice.copy(start=slot.start()))},Modifier.fillMaxWidth()) {
                        Text("Use "+slot.clockLabel(choice.day))
                    }
                }
            }
            Button({confirming=true},Modifier.fillMaxWidth(),enabled=draft!=null && !draft.conflicts.uncertain) {
                Text("Review move")
            }
            TextButton(close) { Text("Cancel") }
        }
    }
}

@Composable
private fun MoveSummary(label: String, item: PlanItem) {
    Surface(shape=MaterialTheme.shapes.large,color=MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text(label,style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
            Text(item.day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL)),style=MaterialTheme.typography.titleMedium)
            Text(item.clockLabel())
        }
    }
}
