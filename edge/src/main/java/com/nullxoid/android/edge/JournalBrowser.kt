package com.nullxoid.android.edge

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filter
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private const val PAGE = 32
private const val WINDOW = 3 * PAGE
private val monthFormat = DateTimeFormatter.ofPattern("MMMM uuuu")
private val dayFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG)
internal fun localDay(ms: Long, zone: ZoneId): LocalDate = Instant.ofEpochMilli(ms).atZone(zone).toLocalDate()
internal fun sectionName(section: Int) = when (section) {
    in 0..25 -> ('A' + section).toString()
    26 -> "Numbers"
    27 -> "Other characters"
    else -> "Untitled"
}

private data class Bookmark(val row: BrowseRow, val offset: Int)
private data class ViewKey(val sort: JournalSort, val stars: Boolean, val shared: Boolean, val text: String, val day: LocalDate?)
private fun BrowseQuery.viewKey() = ViewKey(sort, milestones, shared, search, day)

/** Created for one unlocked visibility epoch; navigation data never enters an Activity saved-state bundle. */
internal class BrowserSession {
    var universe by mutableStateOf<UniverseVisit?>(null)
    var sort by mutableStateOf(JournalSort.DATE)
    var stars by mutableStateOf(false)
    var shared by mutableStateOf(false)
    var day by mutableStateOf<LocalDate?>(null)
    var search by mutableStateOf("")
    private val bookmarks = object : LinkedHashMap<ViewKey, Bookmark>(16, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<ViewKey, Bookmark>?) = size > 16
    }
    fun rememberPosition(query: BrowseQuery, row: BrowseRow, offset: Int) {
        bookmarks[query.viewKey()] = Bookmark(row, offset)
    }
    fun position(query: BrowseQuery): Pair<BrowseRow, Int>? =
        bookmarks[query.viewKey()]?.let { it.row to it.offset }
    fun all() { stars = false; shared = false; day = null }
}

@Composable
private fun localZone(): ZoneId {
    val context = LocalContext.current
    var zone by remember { mutableStateOf(ZoneId.systemDefault()) }
    DisposableEffect(context) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) { zone = ZoneId.systemDefault() }
        }
        context.registerReceiver(receiver, IntentFilter(Intent.ACTION_TIMEZONE_CHANGED))
        onDispose { context.unregisterReceiver(receiver) }
    }
    return zone
}

internal suspend fun <T> VaultController.queryJournal(read: JournalBrowse.() -> T): T =
    readForScreen { store, signal -> store.browse(signal) { it.read() } }

private data class Window(val start: Int, val rows: List<BrowseRow>) {
    operator fun get(index: Int) = rows.getOrNull(index - start)
}
private fun JournalBrowse.window(q: BrowseQuery, index: Int): Window {
    val start = (index / PAGE * PAGE - PAGE - 1).coerceAtLeast(0)
    return Window(start, page(q, start, WINDOW))
}
private data class Frame(val count: Int, val bounds: Pair<LocalDate, LocalDate>?,
                         val sections: Map<Int, Int>)
private data class InitialPage(val frame: Frame, val index: Int, val offset: Int, val window: Window)
private sealed interface Jump {
    data class Month(val value: YearMonth) : Jump
    data class Section(val value: Int) : Jump
    data class Position(val index: Int) : Jump
    data object End : Jump
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun JournalBrowser(controller: VaultController, v: VaultView, session: BrowserSession, searchPage: Boolean,
                           open: (String?) -> Unit, resume: () -> Unit) {
    val zone = localZone()
    val sky=session.universe
    if(!searchPage && sky!=null) {
        Returnable(com.nullxoid.android.edge.vault.ReturnArea.UNIVERSE)
        UniversePage(controller,v,sky,zone,{session.universe=null},open)
        return
    }
    val chooseScreen = LocalScreenChooser.current
    val needle = if (searchPage) session.search.trim() else ""
    val q = remember(session.sort, session.stars, session.shared, needle, session.day, zone) {
        BrowseQuery(session.sort, session.stars, session.shared, needle, session.day, zone)
    }
    val list = remember(v.epoch, searchPage) { LazyListState() }
    var menu by remember { mutableStateOf(false) }
    var picker by remember { mutableStateOf("") }
    var monthChoice by remember { mutableStateOf<YearMonth?>(null) }
    Returnable(com.nullxoid.android.edge.vault.ReturnArea.JOURNAL,!searchPage && !menu && picker.isEmpty())
    var retries by remember { mutableIntStateOf(0) }
    var loadError by remember(q, v.journalVersion) { mutableStateOf(false) }
    var frame by remember(q, v.journalVersion, retries) { mutableStateOf<Frame?>(null) }
    var window by remember(q, v.journalVersion, retries) { mutableStateOf(Window(0, emptyList())) }
    var ready by remember(q, v.journalVersion, retries) { mutableStateOf(false) }
    var jump by remember(q, v.journalVersion) { mutableStateOf<Jump?>(null) }
    var jumpSequence by remember(q, v.journalVersion) { mutableIntStateOf(0) }
    fun go(target: Jump) { if (target != jump) { jump = target; jumpSequence++ } }
    LaunchedEffect(ready, q, monthChoice) {
        val month = monthChoice
        if (ready && q.day == null && month != null) { go(Jump.Month(month)); monthChoice = null }
    }
    LaunchedEffect(q, v.journalVersion, retries) {
        loadError = false
        try {
            val anchor = session.position(q)
            val loaded = controller.queryJournal {
                val n = count(q)
                val index = if (n == 0 || anchor == null) 0 else rank(q, anchor.first).coerceIn(0, n - 1)
                InitialPage(Frame(n, if (n > 1 && q.sort == JournalSort.DATE && q.day == null) writingBounds(q) else null, if (q.sort == JournalSort.TITLE) sections(q) else emptyMap()),
                    index, anchor?.second ?: 0, this.window(q, index))
            }
            window = loaded.window
            frame = loaded.frame
            // The LazyColumn must have the new item provider before measuring the requested row.
            if (loaded.frame.count > 0) {
                withFrameNanos { }
                list.scrollToItem(loaded.index)
                val height = list.layoutInfo.visibleItemsInfo.firstOrNull { it.index == loaded.index }?.size ?: 0
                val offset = loaded.offset.coerceIn(0, (height - 1).coerceAtLeast(0))
                if (offset > 0) list.scrollToItem(loaded.index, offset)
            }
            ready = true
        } catch (stop: CancellationException) { throw stop }
        catch (_: Exception) { loadError = true }
    }
    val info = frame
    LaunchedEffect(ready, q, v.journalVersion, info) {
        if (!ready || info == null || info.count == 0) return@LaunchedEffect
        snapshotFlow { list.firstVisibleItemIndex / PAGE }.distinctUntilChanged().collectLatest { block ->
            val index = block * PAGE
            if (jump == null && (window[index] == null || window[minOf(index + PAGE, info.count - 1)] == null)) {
                val requestedAt = jumpSequence
                try {
                    val next = controller.queryJournal { this.window(q, index) }
                    if (requestedAt == jumpSequence && jump == null && list.firstVisibleItemIndex / PAGE == block) window = next
                } catch (stop: CancellationException) { throw stop }
                catch (_: Exception) { if (requestedAt == jumpSequence && jump == null) loadError = true }
            }
        }
    }
    val requestedJump = jumpSequence
    LaunchedEffect(ready, q, v.journalVersion, requestedJump) {
        val target = jump ?: return@LaunchedEffect
        // A pointer event can change the request before Compose cancels this effect next frame.
        fun current() = requestedJump == jumpSequence && jump == target
        if (!ready || info == null || info.count == 0 || !current()) return@LaunchedEffect
        try {
            val (index, data) = controller.queryJournal {
                val i = when (target) {
                    is Jump.Month -> monthRank(q, target.value)
                    is Jump.Section -> info.sections.filterKeys { it < target.value }.values.sum()
                    is Jump.Position -> target.index
                    Jump.End -> info.count - 1
                }.coerceIn(0, info.count - 1)
                i to this.window(q, i)
            }
            if (!current()) return@LaunchedEffect
            window = data
            list.scrollToItem(index)
            if (current()) jump = null
        } catch (stop: CancellationException) { throw stop }
        catch (_: Exception) { if (current()) { jump = null; loadError = true } }
    }
    // Record continuously, also while an ordinary fling is in progress. Each query owns its anchor.
    LaunchedEffect(ready, q, v.journalVersion) {
        if (ready) snapshotFlow {
            val i = list.firstVisibleItemIndex
            if (jump == null) window[i]?.let { it to list.firstVisibleItemScrollOffset } else null
        }.collect { it?.let { (row, offset) -> session.rememberPosition(q, row, offset) } }
    }
    val first = window[list.firstVisibleItemIndex]
    val chosen = q.day
    val filters = buildList {
        if (q.milestones) add("Milestones")
        if (q.shared) add("Shared with AI")
    }.joinToString(" + ").ifBlank { "All entries" }
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboard = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    fun showPicker(which: String) { focus.clearFocus(); keyboard?.hide(); picker = which }

    val density = androidx.compose.ui.platform.LocalDensity.current
    val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
    val systemEnd = if (direction == androidx.compose.ui.unit.LayoutDirection.Ltr)
        WindowInsets.systemGestures.getRight(density, direction) else WindowInsets.systemGestures.getLeft(density, direction)
    val railInset = with(density) { (systemEnd.toDp() - 16.dp).coerceAtLeast(0.dp) }
    val enteringSearch = searchPage && WindowInsets.ime.getBottom(androidx.compose.ui.platform.LocalDensity.current) > 0
    Column(Modifier.fillMaxSize()) {
        if (!enteringSearch) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            PageHeading(if (searchPage) "Journal filters" else "Journal",Modifier.weight(1f))
            if (!searchPage) {
                VoiceShortcut(controller,v)
                if (v.dirty) Button(onClick=resume,enabled=!v.busy) { Text("Resume draft") }
                else ToolButton(Glyph.COMPOSE,"New entry",enabled=!v.busy,filled=true) { open(null) }
            }
        }
        if (searchPage) {
            var tooLong by remember { mutableStateOf(false) }
            PrivateField("Search your journal", session.search, false, true, JournalBrowse.MAX_SEARCH_BYTES, 1, { tooLong = true }, singleLineSearch = true) {
                tooLong = false; session.search = it
            }
            if (tooLong) Text("This search is too long. Try a shorter phrase.")
        }
        if (v.message.isNotBlank() && !searchPage) Text(v.message, style = MaterialTheme.typography.labelMedium)
        if (!enteringSearch) FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(2.dp),verticalArrangement=Arrangement.Center) {
            Box {
                TextButton(onClick = { menu = true }) { Text(filters) }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if(!searchPage) DropdownMenuItem(text={Text("Personal Universe")},onClick={
                        menu=false
                        session.universe=UniverseVisit(YearMonth.from(session.day ?: LocalDate.now(zone)),zone)
                    })
                    DropdownMenuItem(text = { Text("All entries") }, onClick = { session.all(); menu = false })
                    DropdownMenuItem(text = { Text(if (q.milestones) "✓ Milestones" else "Milestones") },
                        onClick = { session.stars = !session.stars; menu = false })
                    DropdownMenuItem(text = { Text(if (q.shared) "✓ Shared with AI" else "Shared with AI") },
                        onClick = { session.shared = !session.shared; menu = false })
                }
            }
            TextButton(onClick = { showPicker("sort") }) { Text(if (q.sort == JournalSort.DATE) "Newest first" else "A–Z titles") }
            ToolButton(Glyph.CALENDAR,"Jump to date") { showPicker("date") }
            if(!searchPage) ToolButton(Glyph.STAR,"Personal Universe") {
                session.universe=UniverseVisit(YearMonth.from(session.day ?: LocalDate.now(zone)),zone)
            }
            if (q.sort == JournalSort.TITLE) TextButton(onClick = { showPicker("letters") }) { Text("Jump to letter") }
        }
        if (chosen != null) TextButton(onClick = { session.day = null }) { Text("${chosen.format(dayFormat)} · Clear date") }
        when {
            loadError -> { Text("The journal could not be read."); TextButton(onClick = { retries++ }) { Text("Retry") } }
            info == null -> LinearProgressIndicator(Modifier.fillMaxWidth().semantics { contentDescription = "Reading journal" })
            info.count == 0 -> {
                Text(if (chosen != null) "No matches on this day." else if (q.search.isNotEmpty() || q.milestones || q.shared)
                    "No matching entries." else "Your first entry begins with your own words.")
                if (q.search.isNotEmpty()) TextButton(onClick = { session.search = "" }) { Text("Clear search") }
                if (q.milestones || q.shared) TextButton(onClick = { session.stars = false; session.shared = false }) { Text("Clear filters") }
                if (chosen != null) NearbyDates(controller, q, v.journalVersion) { session.day = it }
            }
            else -> {
                Text("${info.count} ${if (info.count == 1) "entry" else "entries"}", style = MaterialTheme.typography.labelMedium)
                Row(Modifier.weight(1f).fillMaxWidth().padding(end = railInset)) {
                    LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxHeight().testTag("journal-list").holdAndSwipeUp(chooseScreen)) {
                        items(info.count) { index ->
                            val row = window[index]
                            if (row == null) Spacer(Modifier.fillMaxWidth().height(84.dp))
                            else {
                                val group = if (q.sort == JournalSort.TITLE) sectionName(row.section) else localDay(row.date, zone).format(dayFormat)
                                val prior = window[index - 1]
                                if (chosen == null && (index == 0 || prior == null ||
                                    (if (q.sort == JournalSort.TITLE) prior.section != row.section else localDay(prior.date, zone) != localDay(row.date, zone)))) {
                                    val openDay=LocalDateLink.current
                                    val header=if(q.sort==JournalSort.TITLE) Modifier else Modifier
                                        .fillMaxWidth().heightIn(min=48.dp).clickable(onClickLabel="Open day in Calendar") {
                                            openDay(localDay(row.date,zone))
                                        }
                                    Text(group, header.padding(top = 8.dp).semantics { heading() },
                                        style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                                }
                                BrowseEntry(row, chosen, zone) { open(row.id) }
                            }
                        }
                    }
                    if (chosen == null && info.count > 1) {
                        val bounds = info.bounds
                        val latest = YearMonth.from(bounds?.second ?: LocalDate.now(zone))
                        val earliest = YearMonth.from(bounds?.first ?: LocalDate.now(zone))
                        val months = ChronoUnit.MONTHS.between(earliest, latest).coerceAtLeast(0)
                        val letters = info.sections.keys.sorted()
                        // Keep the bubble on the last resolved, populated group while a newer drag is pending.
                        val marker = first?.let { if (q.sort == JournalSort.TITLE) sectionName(it.section)
                            else YearMonth.from(localDay(it.date, zone)).format(monthFormat) }.orEmpty()
                        val fraction = if (q.sort == JournalSort.DATE && months > 0 && first != null)
                            ChronoUnit.MONTHS.between(YearMonth.from(localDay(first.date, zone)), latest).toFloat() / months
                        else if (q.sort == JournalSort.TITLE && letters.size > 1) letters.indexOf(first?.section ?: -1).coerceAtLeast(0).toFloat() / letters.lastIndex
                        else list.firstVisibleItemIndex.toFloat() / (info.count - 1)
                        val oneGroup = if (q.sort == JournalSort.TITLE) letters.size == 1 else months == 0L
                        FastRail(marker, fraction, { showPicker(if (q.sort == JournalSort.TITLE) "letters" else "date") }) { f ->
                            if (f >= .999f) go(Jump.End)
                            else if (oneGroup) go(Jump.Position(((info.count - 1) * f).roundToInt()))
                            else if (q.sort == JournalSort.DATE) go(Jump.Month(latest.minusMonths((months * f.toDouble()).roundToLong())))
                            else if (letters.isNotEmpty()) go(Jump.Section(letters[(letters.lastIndex * f).roundToInt()]))
                        }
                    }
                }
            }
        }
    }
    when (picker) {
        "date" -> HistoryPicker(controller, q, v.journalVersion, first?.let { localDay(it.date, zone) },
            { picker = "" }, { session.day = it; picker = "" }, { session.day = null; monthChoice = it; picker = "" })
        "sort", "letters" -> AlertDialog(onDismissRequest = { picker = "" }, title = { Text(if (picker == "sort") "Sort entries" else "Title index") },
            text = {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 340.dp).testTag(if (picker == "letters") "journal-letters" else "journal-sort")) {
                    if (picker == "sort") items(2) { i ->
                        val sort = if (i == 0) JournalSort.DATE else JournalSort.TITLE
                        TextButton(onClick = { session.sort = sort; picker = "" }) { Text(if (i == 0) "Newest first" else "Alphabetical") }
                    } else {
                        val groups = info?.sections.orEmpty().toSortedMap().entries.toList()
                        if (groups.isEmpty()) item { Text("No matching titles.") }
                        items(groups.size) { i -> val g = groups[i]
                            TextButton(onClick = { go(Jump.Section(g.key)); picker = "" }) { Text("${sectionName(g.key)} · ${g.value}") }
                        }
                    }
                }
            }, confirmButton = { TextButton(onClick = { picker = "" }) { Text("Close") } })
    }
}

@Composable
private fun BrowseEntry(row: BrowseRow, selected: LocalDate?, zone: ZoneId, open: () -> Unit) {
    Column(Modifier.fillMaxWidth().testTag("journal-row-" + row.id).clickable(role = Role.Button, onClick = open).heightIn(min = 48.dp)
        .padding(vertical = 11.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (selected != null) {
            val entry = localDay(row.date, zone) == selected
            val star = row.starDay?.let { localDay(it, zone) == selected } == true
            Text(if (entry && star) "Entry and milestone" else if (star) "Milestone · source written ${localDay(row.date, zone).format(dayFormat)}" else "Journal entry",
                style = MaterialTheme.typography.labelMedium)
        }
        row.starTitle?.let { Text("★  $it", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary) }
        if (row.title.isNotBlank()) Text(row.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium, fontWeight=androidx.compose.ui.text.font.FontWeight.SemiBold)
        Text(row.preview, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
            color=MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha=.55f))
}

@Composable
private fun FastRail(label: String, fraction: Float, choose: () -> Unit, scrub: (Float) -> Unit) {
    val current by rememberUpdatedState(scrub)
    var dragging by remember { mutableStateOf(false) }
    val pick by rememberUpdatedState(choose)
    val motion = LocalMotionAllowed.current
    val haptics = LocalScrollHaptics.current
    val view = LocalView.current
    val resolved by rememberUpdatedState(label)
    LaunchedEffect(dragging, haptics) {
        if (!dragging || !haptics) return@LaunchedEffect
        var lastTick = 0L
        // Only signal changes to resolved groups. A quick scrub can cross dozens in a second.
        snapshotFlow { resolved }.filter { it.isNotBlank() }.distinctUntilChanged().drop(1).collect {
            val now = SystemClock.uptimeMillis()
            if (dragging && now - lastTick >= 180L) {
                view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                lastTick = now
            }
        }
    }
    BoxWithConstraints(Modifier.width(48.dp).fillMaxHeight().testTag("journal-rail").semantics {
        contentDescription = "Journal fast scroll"
        stateDescription = label
        role = Role.Button
        onClick("Choose a jump destination") { pick(); true }
    }.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            // This dedicated lane owns its gesture from contact, including a press before a drag.
            down.consume()
            fun scrubAt(y: Float) { current((y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)) }
            dragging = true
            try {
                scrubAt(down.position.y)
                do {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    change.consume()
                    scrubAt(change.position.y)
                } while (change.pressed)
            } finally { dragging = false }
        }
    }) {
        val travel = (maxHeight - 48.dp).coerceAtLeast(0.dp)
        val colors = MaterialTheme.colorScheme
        Box(Modifier.align(Alignment.Center).fillMaxHeight().width(2.dp).padding(vertical = 24.dp)
            .background(colors.primary.copy(alpha = .24f)))
        Box(Modifier.align(Alignment.TopCenter).offset(y = travel * fraction.coerceIn(0f, 1f)).size(48.dp)) {
            Box(Modifier.align(Alignment.Center).size(24.dp).drawWithCache {
                val fill = Brush.radialGradient(
                    listOf(Color(0xFFF7F0FF), Color(0xFFC3A6FF), Color(0xFF9068D9)),
                    center = Offset(size.width * .38f, size.height * .35f),
                    radius = size.minDimension * .52f
                )
                onDrawBehind {
                    drawCircle(colors.primary.copy(alpha = .14f))
                    drawCircle(colors.primary, radius = 8.dp.toPx())
                    drawCircle(fill, radius = 7.dp.toPx())
                }
            })
            // Keep the bubble in the vault's own view and outside the drag lane.
            AnimatedVisibility(
                visible = dragging && label.isNotEmpty(),
                modifier = Modifier.align(Alignment.CenterEnd).offset(x = (-44).dp)
                    .wrapContentSize(Alignment.CenterEnd, unbounded = true),
                enter = if (motion) fadeIn(tween(90)) else EnterTransition.None,
                exit = if (motion) fadeOut(tween(110)) else ExitTransition.None
            ) {
                Surface(
                    modifier = Modifier.widthIn(max = 216.dp).clearAndSetSemantics { },
                    color = colors.primaryContainer.copy(alpha = .95f),
                    contentColor = colors.onPrimaryContainer,
                    shape = MaterialTheme.shapes.large
                ) {
                    Text(label, Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}
