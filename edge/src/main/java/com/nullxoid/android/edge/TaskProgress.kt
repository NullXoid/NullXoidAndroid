package com.nullxoid.android.edge

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.nullxoid.android.edge.vault.*
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

private val briefDate get() = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)

@Composable
internal fun CalendarDialog(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false,
        securePolicy = SecureFlagPolicy.SecureOn, dismissOnClickOutside = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.safeDrawingPadding().imePadding().padding(horizontal = 16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleLarge)
                    TextButton(onClick = close) { Text("Close") }
                }
                content()
            }
        }
    }
}

/** The search and history lists fetch one small page at a time on the unlocked vault worker. */
@Composable
private fun <T> ColumnScope.PlanRows(query: String, version: Long, empty: String,
                                     load: suspend (Int) -> PlanPage<T>,
                                     header: (@Composable () -> Unit)? = null,
                                     row: @Composable (T) -> Unit) {
    var offset by remember(query, version) { mutableIntStateOf(0) }
    var retry by remember { mutableIntStateOf(0) }
    var page by remember(query, version, offset, retry) { mutableStateOf<PlanPage<T>?>(null) }
    var failed by remember(query, version, offset, retry) { mutableStateOf(false) }
    LaunchedEffect(query, version, offset, retry) {
        try { page = load(offset) }
        catch (stop: CancellationException) { throw stop }
        catch (_: Exception) { failed = true }
    }
    val loaded = page
    key(query, version, offset) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            if (header != null) item { header() }
            when {
                failed -> item { TextButton(onClick = { retry++ }) { Text("Couldn’t load this list. Retry") } }
                loaded == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                loaded.rows.isEmpty() -> item { Text(empty, Modifier.padding(vertical = 16.dp)) }
                else -> items(loaded.rows) { entry -> row(entry) }
            }
        }
    }
    if (loaded != null && (offset > 0 || loaded.hasNext)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(enabled = offset > 0, onClick = { offset -= PLAN_PAGE }) { Text("Previous") }
            TextButton(enabled = loaded.hasNext, onClick = { offset += PLAN_PAGE }) { Text("Next") }
        }
    }
}

@Composable
internal fun TaskPicker(controller: VaultController, version: Long, title: String, close: () -> Unit,
                        pick: (TaskRef) -> Unit) {
    var search by remember { mutableStateOf("") }
    CalendarDialog(title, close) {
        PrivateField("Search tasks", search, false, true, 512, 1, singleLineSearch = true) {
            search = it
            controller.interacted()
        }
        val term = search
        PlanRows<TaskRef>(term, version, "No matching tasks.", load = { offset ->
            controller.readForScreen { store, signal -> store.taskChoices(term, offset, signal) }
        }) { task ->
            Column(Modifier.fillMaxWidth().clickable { pick(task) }.padding(vertical = 12.dp)) {
                Text(task.title, style = MaterialTheme.typography.titleMedium)
                Text((if (task.done) "Done" else "Open") + " · Due " + task.day.format(briefDate))
            }
            HorizontalDivider()
        }
    }
}

@Composable internal fun PlanItem.displayStatus() = activityStatus(clockLabel())
internal fun PlanItem.activityStatus(schedule: String=timeLabel()) = when {
    !done -> "Planned · " + schedule
    minutes == 0 -> "Logged · Duration unknown"
    else -> "Logged · " + PlanTime.duration(minutes)
}

@Composable
internal fun TaskProgressDialog(controller: VaultController, vault: VaultView, task: PlanItem?,
                                totals: ActivityTotals, loading: Boolean, close: () -> Unit,
                                edit: (PlanItem) -> Unit, save: (PlanItem) -> Unit, openRoutines: (TaskRef) -> Unit) {
    CalendarDialog("Task progress", close) {
        if (task == null) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth()) else Text("Task unavailable. Reopen the calendar.")
            return@CalendarDialog
        }
        val active = !vault.busy
        PlanRows<PlanItem>(task.id, vault.journalVersion, "Log your first activity or link one from Calendar.", load = { offset ->
            controller.readForScreen { store, signal -> store.taskActivities(task.id, offset, signal) }
        }, header = {
            Column(Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(task.title, style = MaterialTheme.typography.headlineSmall)
                Text((if (task.done) "Completed" else "Open") + " · Due " + task.day.format(briefDate) +
                    if (task.end >= 0) " at " + displayMinute(task.end,LocalFullClock.current) else "")
                Text(totals.summary, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleLarge)
                if (totals.withoutTime > 0) Text("${totals.withoutTime} without a recorded duration")
                if (totals.planned > 0) Text("${totals.planned} planned separately")
                if (task.notes.isNotBlank()) Text(task.notes)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { edit(PlanItem(LocalDate.now(), done = true, linkedTask = task.taskRef())) },
                        enabled = active, modifier = Modifier.weight(1f)) { Text("Log activity") }
                    OutlinedButton(onClick = { edit(PlanItem(LocalDate.now(), linkedTask = task.taskRef())) },
                        enabled = active, modifier = Modifier.weight(1f)) { Text("Plan activity") }
                }
                TextButton(enabled = active, onClick = { save(task.copy(done = !task.done)) }) {
                    Text(if (task.done) "Reopen task" else "Mark task done")
                }
                if(!task.done) TextButton(enabled=active,onClick={openRoutines(task.taskRef())}) { Text("Routines for this task") }
                if (vault.message.isNotBlank()) Text(vault.message, style = MaterialTheme.typography.bodySmall)
            }
            Text("Activity history", Modifier.semantics { heading() }.padding(vertical = 8.dp),
                style = MaterialTheme.typography.titleMedium)
        }) { activity ->
            Column(Modifier.fillMaxWidth().clickable(enabled = active, onClickLabel = "Edit activity") {
                edit(activity)
            }.padding(vertical = 12.dp)) {
                Text(activity.title, style = MaterialTheme.typography.titleMedium)
                Text(activity.day.format(briefDate) + " · " + activity.displayStatus())
            }
            HorizontalDivider()
        }
    }
}
