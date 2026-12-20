package com.nullxoid.android.edge

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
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
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.WeekFields
import java.util.Locale

private val fullDate get() = DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy", Locale.getDefault())

@Composable
internal fun CalendarPage(controller: VaultController, vault: VaultView) {
    val today = LocalDate.now()
    var day by remember { mutableStateOf(today) }
    var editing by remember { mutableStateOf<PlanItem?>(null) }
    var removing by remember { mutableStateOf<PlanItem?>(null) }
    var retry by remember { mutableIntStateOf(0) }
    var failed by remember(day, retry, vault.journalVersion) { mutableStateOf(false) }
    var data by remember(day, retry, vault.journalVersion) { mutableStateOf<Agenda?>(null) }
    val list = rememberLazyListState()
    LaunchedEffect(day, retry, vault.journalVersion) {
        val target = day
        try { data = controller.readForScreen { store, signal -> store.agenda(target, signal) } }
        catch (stop: CancellationException) { throw stop }
        catch (_: Exception) { failed = true }
    }
    fun save(item: PlanItem, delete: Boolean = false) {
        controller.changePlan(item, delete) {
            day = item.day
            editing = null
            removing = null
        }
    }
    LazyColumn(Modifier.fillMaxSize().testTag("calendar-agenda"), state = list,
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Calendar", Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                TextButton(onClick = { day = LocalDate.now() }) { Text("Today") }
            }
            Text("Private to this vault · No sync or alerts", style = MaterialTheme.typography.bodySmall)
            MonthGrid(day, data?.counts.orEmpty(), today) { day = it }
        }
        item {
            Text(day.format(fullDate), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ editing = PlanItem(day) }, Modifier.weight(1f), enabled = !vault.busy) { Text("Add activity") }
                OutlinedButton({ editing = PlanItem(day, task = true) }, Modifier.weight(1f), enabled = !vault.busy) { Text("Add task") }
            }
            if (vault.message.isNotBlank()) Text(vault.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            when {
                failed -> TextButton(onClick = { retry++ }) { Text("Unable to load plans. Retry") }
                data == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                data?.items?.isEmpty() == true -> Text("Nothing planned for this day.", Modifier.padding(vertical = 12.dp))
                else -> data?.items?.let { rows ->
                    Text("${rows.count { it.done }} of ${rows.size} complete", style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        items(data?.items.orEmpty(), key = { it.id }) { item ->
            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(14.dp)) {
                    Text((if (item.task) "Task" else "Activity") + " · " + item.timeLabel() +
                        if (item.done) " · Done" else "", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary)
                    Text(item.title, style = MaterialTheme.typography.titleMedium)
                    if (item.notes.isNotBlank()) Text(item.notes)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        TextButton(enabled = !vault.busy, onClick = { save(item.copy(done = !item.done)) }) {
                            Text(if (item.done) "Reopen" else "Done")
                        }
                        TextButton(enabled = !vault.busy, onClick = { editing = item }) { Text("Edit") }
                        TextButton(enabled = !vault.busy, onClick = { removing = item }) { Text("Delete") }
                    }
                }
            }
        }
    }
    editing?.let { initial ->
        PlanEditor(initial, vault, controller::interacted, { editing = null }) { save(it) }
    }
    removing?.let { item ->
        AlertDialog(onDismissRequest = { if (!vault.busy) removing = null },
            properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
            title = { Text("Delete this plan?") },
            text = { Text(item.title + "\n" + item.day.format(fullDate) + "\nThis cannot be undone.") },
            confirmButton = { TextButton(enabled = !vault.busy, onClick = { save(item, true) }) { Text("Delete plan") } },
            dismissButton = { TextButton(enabled = !vault.busy, onClick = { removing = null }) { Text("Keep") } })
    }
}

@Composable
private fun MonthGrid(day: LocalDate, counts: Map<LocalDate, Int>, today: LocalDate, select: (LocalDate) -> Unit) {
    val month = YearMonth.from(day)
    val locale = Locale.getDefault()
    val start = WeekFields.of(locale).firstDayOfWeek
    val offset = (month.atDay(1).dayOfWeek.value - start.value + 7) % 7
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = month > YearMonth.of(1900, 1), onClick = { select(day.minusMonths(1)) },
            modifier = Modifier.semantics { contentDescription = "Previous month" }) { Text("‹", style = MaterialTheme.typography.titleLarge) }
        Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
            Text(day.format(DateTimeFormatter.ofPattern("MMMM yyyy", locale)), style = MaterialTheme.typography.titleMedium)
        }
        TextButton(enabled = month < YearMonth.of(2100, 12), onClick = { select(day.plusMonths(1)) },
            modifier = Modifier.semantics { contentDescription = "Next month" }) { Text("›", style = MaterialTheme.typography.titleLarge) }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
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
                repeat((offset + month.lengthOfMonth() + 6) / 7) { week ->
                    Row {
                        repeat(7) { col ->
                            val number = week * 7 + col + 1 - offset
                            if (number !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f))
                            else {
                                val date = month.atDay(number)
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
                                    Text(number.toString(), color = ink, fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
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
private fun PlanEditor(initial: PlanItem, vault: VaultView, interact: () -> Unit,
                       dismiss: () -> Unit, save: (PlanItem) -> Unit) {
    var item by remember { mutableStateOf(initial) }
    var from by remember { mutableStateOf(PlanItem.clock(item.start)) }
    var to by remember { mutableStateOf(PlanItem.clock(item.end)) }
    var picking by remember { mutableStateOf(false) }
    var pendingDay by remember { mutableStateOf(initial.day) }
    LaunchedEffect(item, from, to, pendingDay, picking) { interact() }
    var limit by remember { mutableStateOf("") }
    var attempted by remember { mutableStateOf(false) }
    var confirmExit by remember { mutableStateOf(false) }
    val start = PlanItem.minute(from)
    val end = PlanItem.minute(to)
    val candidate = item.copy(start = start ?: -2, end = end ?: -2, title = item.title.trim())
    val enabled = !vault.busy
    fun close() {
        if (!enabled) return
        if (picking) picking = false
        else if (item != initial || from != PlanItem.clock(initial.start) || to != PlanItem.clock(initial.end)) confirmExit = true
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
                    Button(enabled = enabled && (picking || candidate.valid()), onClick = {
                        if (picking) {
                            item = item.copy(day = pendingDay)
                            picking = false
                        } else { attempted = true; save(candidate) }
                    }) { Text(if (picking) "Use date" else "Save plan") }
                }
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text((if (item.revision == 0L) "New " else "Edit ") + if (item.task) "task" else "activity",
                        Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
                    if (picking) {
                        MonthGrid(pendingDay, emptyMap(), LocalDate.now()) { pendingDay = it }
                        Text(pendingDay.format(fullDate))
                    } else {
                        TextButton(enabled = enabled, onClick = { pendingDay = item.day; picking = true }) {
                            Text("Change date · " + item.day.format(fullDate))
                        }
                        PrivateField("Title", item.title, false, enabled, 512, 1,
                            limitHit = { limit = "Title is too long." }) { item = item.copy(title = it); limit = "" }
                        Text("Use 24-hour time, e.g. 09:30. Leave both blank for an untimed plan.",
                            style = MaterialTheme.typography.bodyMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.weight(1f)) { PrivateField("Start", from, false, enabled, 5, 1) { from = it } }
                            Box(Modifier.weight(1f)) { PrivateField("End", to, false, enabled, 5, 1) { to = it } }
                        }
                        if (start == null || end == null || end >= 0 && (start < 0 || end <= start))
                            Text("Enter a valid start and an optional later end on the same day.", color = MaterialTheme.colorScheme.error)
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
    if (confirmExit) AlertDialog(onDismissRequest = { confirmExit = false },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
        title = { Text("Discard unsaved changes?") },
        confirmButton = { TextButton(onClick = dismiss) { Text("Discard") } },
        dismissButton = { TextButton(onClick = { confirmExit = false }) { Text("Keep editing") } })
}
