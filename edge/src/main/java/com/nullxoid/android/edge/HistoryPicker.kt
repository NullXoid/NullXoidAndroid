package com.nullxoid.android.edge

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.CancellationException

private enum class DateLevel { YEAR, MONTH, DAY }

@Composable
internal fun HistoryPicker(vault: VaultController, q: BrowseQuery, version: Long,
                           anchor: LocalDate?,
                           close: () -> Unit, select: (LocalDate) -> Unit, goToMonth: (YearMonth) -> Unit) {
    val initial = q.day ?: anchor ?: LocalDate.now(q.zone)
    var bounds by remember(q, version) { mutableStateOf<Pair<LocalDate, LocalDate>?>(null) }
    var boundsRead by remember(q, version) { mutableStateOf(false) }
    var month by remember { mutableStateOf(YearMonth.from(initial)) }
    var level by remember { mutableStateOf(DateLevel.DAY) }
    var months by remember(month.year, version, q) { mutableStateOf<Map<YearMonth, DateCounts>>(emptyMap()) }
    var days by remember(month, version, q) { mutableStateOf<Map<LocalDate, DateCounts>>(emptyMap()) }
    var loading by remember(month, level, version, q) { mutableStateOf(true) }
    var error by remember(month, level, version, q) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var typedYear by remember { mutableStateOf("") }
    LaunchedEffect(q, month, level, version, attempt) {
        loading = true
        error = false
        try {
            if (!boundsRead) {
                bounds = vault.queryJournal { this.bounds(q) }
                boundsRead = true
            }
            when (level) {
                DateLevel.MONTH -> months = vault.queryJournal { this.months(q, month.year) }
                DateLevel.DAY -> days = vault.queryJournal { this.days(q, month) }
                DateLevel.YEAR -> Unit
            }
        } catch (stop: CancellationException) { throw stop }
        catch (_: Exception) { error = true }
        finally { loading = false }
    }
    val oldest = minOf(bounds?.first?.year ?: initial.year, initial.year)
    val newest = maxOf(bounds?.second?.year ?: initial.year, initial.year)
    val monthName = month.month.getDisplayName(TextStyle.FULL, Locale.getDefault())
    AlertDialog(onDismissRequest = close, title = { Text("Jump to date") }, text = {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { level = DateLevel.YEAR; typedYear = "" }) { Text(month.year.toString()) }
                TextButton(onClick = { level = DateLevel.MONTH }) { Text(monthName) }
            }
            if (q.search.isNotEmpty() || q.milestones || q.shared) Text("Showing dates that match your filters.", style = MaterialTheme.typography.labelMedium)
            when {
                error -> { Text("Could not read these dates."); TextButton(onClick = { attempt++ }) { Text("Retry") } }
                loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                level == DateLevel.YEAR -> {
                    if (newest - oldest > 15) PrivateField("Find year", typedYear, false, true, 10, 1) { typedYear = it }
                    val single = typedYear.toIntOrNull()?.takeIf { it in oldest..newest }
                    val size = if (typedYear.isBlank()) newest - oldest + 1 else if (single != null) 1 else 0
                    val state = remember(typedYear) { LazyListState(if (typedYear.isBlank()) (newest - month.year).coerceIn(0, size - 1) else 0) }
                    if (size == 0) Text("No matching year.")
                    LazyColumn(state = state, modifier = Modifier.fillMaxWidth().heightIn(max = 300.dp).testTag("journal-years")) {
                        items(size) { i -> val year = single ?: (newest - i)
                            DateOption(year.toString(), "", year == month.year) { month = month.withYear(year); level = DateLevel.MONTH }
                        }
                    }
                }
                level == DateLevel.MONTH -> {
                    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                        items(12) { i -> val m = YearMonth.of(month.year, i + 1)
                            DateOption(m.month.getDisplayName(TextStyle.FULL, Locale.getDefault()), marks(months[m]), m == month) {
                                month = m; level = DateLevel.DAY
                            }
                        }
                    }
                }
                else -> {
                    if (q.sort == JournalSort.DATE && days.values.any { it.entries > 0 })
                        TextButton(onClick = { goToMonth(month) }) { Text("Go to month") }
                    val selected = q.day?.takeIf { YearMonth.from(it) == month }
                    val firstMarked = days.keys.minOrNull()
                    val firstVisible = (selected ?: firstMarked ?: month.atDay(1)).dayOfMonth - 1
                    val state = remember(month, level) { LazyListState(firstVisible) }
                    LazyColumn(state = state, modifier = Modifier.fillMaxWidth().heightIn(max = 330.dp)) {
                        items(month.lengthOfMonth()) { i -> val day = month.atDay(i + 1)
                            DateOption(day.format(DateTimeFormatter.ofPattern("EEE, MMM d")), marks(days[day]), selected == day) { select(day) }
                        }
                    }
                }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text("Close") } })
}

private fun marks(c: DateCounts?): String = if (c == null) "" else buildList {
    if (c.entries > 0) add("${c.entries} ${if (c.entries == 1) "entry" else "entries"}")
    if (c.milestones > 0) add("★ ${c.milestones} ${if (c.milestones == 1) "milestone" else "milestones"}")
}.joinToString(" · ")

@Composable
private fun DateOption(label: String, detail: String, selected: Boolean, choose: () -> Unit) {
    Column(Modifier.fillMaxWidth().selectable(selected = selected, role = Role.RadioButton, onClick = choose)
        .heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Center) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
        if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NearbyDates(vault: VaultController, q: BrowseQuery, version: Long, select: (LocalDate) -> Unit) {
    val day = q.day ?: return
    var neighbors by remember(q, version) { mutableStateOf<Pair<LocalDate?, LocalDate?>?>(null) }
    var failed by remember(q, version) { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    LaunchedEffect(q, version, attempt) {
        failed = false
        try { neighbors = vault.queryJournal { neighbor(q, day, false) to neighbor(q, day, true) } }
        catch (stop: CancellationException) { throw stop }
        catch (_: Exception) { failed = true }
    }
    if (failed) TextButton(onClick = { attempt++ }) { Text("Retry nearby dates") }
    neighbors?.let { (previous, next) ->
        FlowRow {
            previous?.let { TextButton(onClick = { select(it) }) { Text("Previous populated day") } }
            next?.let { TextButton(onClick = { select(it) }) { Text("Next populated day") } }
        }
    }
}
