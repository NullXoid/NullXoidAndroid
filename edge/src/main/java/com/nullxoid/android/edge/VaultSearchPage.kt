package com.nullxoid.android.edge

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Lives only while the vault is visible. No saved-state query, results, or recent searches. */
internal class SearchSession {
    val journal = BrowserSession()
    var area by mutableStateOf<SearchArea?>(null)
    var advanced by mutableStateOf(false)
    var bookmark: SearchPosition? = null
}

internal class SearchPosition(val needle: String,val area: SearchArea?,val covered: Boolean,
    val snapshot: SearchSnapshot,val pages: List<CursorAt>,val position: ListPosition,val planId: String?)
internal class CursorAt(val index: Int = 0, val before: Long? = null)
private class ResultGroup(val area: SearchArea, val size: Int, initial: CursorAt) {
    val sources = SearchSource.entries.filter { it.area == area }
    var cursor by mutableStateOf<CursorAt?>(initial)
    var rows by mutableStateOf(listOf<SearchHit>())
    val full get() = rows.size >= size
    val more get() = cursor != null
    suspend fun advance(controller: VaultController, snapshot: SearchSnapshot, query: SearchText) {
        val at = cursor ?: return
        val source = sources[at.index]
        val available = size-rows.size
        val batch = controller.readForScreen { store,signal ->
            store.search(snapshot,signal) { it.batch(query,source,at.before,available) }
        }
        cursor = when {
            batch.before != null -> CursorAt(at.index,batch.before)
            at.index+1 < sources.size -> CursorAt(at.index+1)
            else -> null
        }
        if (batch.hits.isNotEmpty()) rows = (rows+batch.hits).sortedBy { it.rank }
    }
}

@Composable
internal fun VaultSearchPage(controller: VaultController, view: VaultView, session: SearchSession,
                             entry: (String?) -> Unit, open: (SearchHit,Destination,(Boolean)->Unit) -> Unit) {
    val journal = session.journal
    var advanced by session::advanced
    if (advanced) {
        BackHandler { advanced=false }
        Column(Modifier.fillMaxSize()) {
            TextButton({advanced=false}) { Text("‹ Search the whole vault") }
            JournalBrowser(controller,view,journal,true,entry,{})
        }
        return
    }
    val focus = LocalFocusManager.current
    val typing = WindowInsets.ime.getBottom(LocalDensity.current)>0
    var covered by remember {
        mutableStateOf(controller.app.getSharedPreferences("appearance",Context.MODE_PRIVATE)
            .getBoolean("coverCalendar",false))
    }
    val needle = journal.search.trim()
    val area = session.area
    var limit by remember { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    val query = remember(needle) {
        if (needle.isBlank() || !needle.safeCalendarText(JournalBrowse.MAX_SEARCH_BYTES)) null else SearchText(needle)
    }
    val version by controller.searchVersion.collectAsState()
    val bookmark = remember(query,area,covered,refresh,version) {
        session.bookmark?.takeIf { it.needle==needle && it.area==area && it.covered==covered }
    }
    val sameVersion=bookmark?.snapshot?.let { it.version==version && it.current() }==true
    val pages = remember(query,area,covered,refresh,version) {
        mutableStateListOf<CursorAt>().apply {
            if(bookmark!=null && sameVersion) addAll(bookmark.pages) else add(CursorAt())
        }
    }
    val page = pages.last()
    val restore=bookmark?.takeIf { !sameVersion || it.pages.last()===page }
    val results = remember(page,query,area,covered,refresh,version) {
        SearchArea.entries.filter { (area == null || it == area) && (!covered || it != SearchArea.CALENDAR) }
            .map { ResultGroup(it,if (area == null) 3 else 32,page) }
    }
    val scroll = remember(results) { LazyListState() }
    val requester=remember(results) { FocusRequester() }
    var refocus by remember(results) { mutableStateOf<String?>(null) }
    var loading by remember(results) { mutableStateOf(query != null) }
    var error by remember(results) { mutableStateOf(false) }
    var selected by remember(results) { mutableStateOf<Pair<SearchHit,SearchRecord>?>(null) }
    var opening by remember(results) { mutableStateOf(false) }
    val scope = key(results) { rememberCoroutineScope() }
    LaunchedEffect(results) {
        if (query == null) return@LaunchedEffect
        session.bookmark=null
        if(restore==null) delay(210)
        try {
            val snapshot = controller.readForScreen { db,signal -> db.beginSearch(signal) }
            snapshot.expiry?.let { at -> launch { awaitMemoryExpiry(at); refresh++ } }
            // Interleave sources so a large collection cannot monopolize the vault worker.
            while (results.any { it.more && !it.full }) {
                for (group in results) if (group.more && !group.full) group.advance(controller,snapshot,query)
            }
            if(restore!=null) {
                val same=restore.snapshot.version==snapshot.version && restore.snapshot.current()
                val rows=results.flatMap { it.rows }
                val match=rows.firstOrNull {
                    if(restore.planId!=null) it.planId==restore.planId else same && it.key==restore.position.key
                }
                if(match!=null) {
                    val at=rows.indexOf(match)+results.filter { it.rows.isNotEmpty() }
                        .indexOfFirst { it.area==match.source.area }+1+(if(pages.size>1) 1 else 0)
                    refocus=match.key
                    withFrameNanos { }
                    scroll.scrollToItem(if(same) restore.position.index else at,if(same) restore.position.offset else 0)
                    withFrameNanos { }
                    if(scroll.layoutInfo.visibleItemsInfo.none { it.key==match.key }) scroll.scrollToItem(at)
                    withFrameNanos { }
                    runCatching { requester.requestFocus() }
                    refocus=null
                }
            }
        } catch (stop: CancellationException) { throw stop }
        catch (_: SearchChanged) { refresh++ }
        catch (_: Exception) { error=true }
        finally { loading=false }
    }
    fun choose(hit: SearchHit) {
        if (opening) return
        focus.clearFocus()
        opening=true
        scope.launch {
            try {
                val record = controller.readForScreen { store,signal ->
                    store.search(hit.snapshot,signal) { it.read(hit) }
                }
                session.bookmark=SearchPosition(needle,area,covered,hit.snapshot,pages.toList(),
                    ListPosition(scroll.firstVisibleItemIndex,scroll.firstVisibleItemScrollOffset,hit.key),hit.planId)
                if (hit.source == SearchSource.ENTRY) entry((record.target as Destination.Entry).id)
                else selected=hit to record
            } catch (stop: CancellationException) { throw stop }
            catch (_: SearchChanged) { refresh++ }
            catch (_: Exception) { error=true }
            finally { opening=false }
        }
    }

    Column(Modifier.fillMaxSize()) {
        if (!typing) Row(verticalAlignment=Alignment.CenterVertically) {
            PageHeading("Search",Modifier.weight(1f))
            TextButton({advanced=true}) { Text("Journal filters") }
        }
        Surface(shape=RoundedCornerShape(20.dp),color=MaterialTheme.colorScheme.surfaceContainerHigh) {
            Row(Modifier.fillMaxWidth().padding(start=14.dp,end=6.dp),verticalAlignment=Alignment.CenterVertically) {
                LineIcon(Glyph.SEARCH,MaterialTheme.colorScheme.primary)
                Box(Modifier.weight(1f).padding(horizontal=6.dp)) {
                    PrivateField("Search your vault",journal.search,false,true,JournalBrowse.MAX_SEARCH_BYTES,1,
                        {limit=true},singleLineSearch=true,showLabel=false) {
                        limit=false; journal.search=it
                    }
                }
                if (journal.search.isNotEmpty()) ToolButton(Glyph.CLOSE,"Clear search") { journal.search="";limit=false }
            }
        }
        if (limit || '\u0000' in needle) Text("Use a shorter, plain text search.",color=MaterialTheme.colorScheme.error)
        SearchFilters(area,typing) { session.area=it }
        if (covered && (area == null || area == SearchArea.CALENDAR)) {
            TextButton({covered=false}) { Text("Reveal Calendar results") }
        }
        Box(Modifier.height(4.dp)) {
            if (loading || opening) LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(),state=scroll,
            contentPadding=PaddingValues(bottom=28.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            if (error) item {
                Text("The vault changed or a result couldn’t be opened.")
                TextButton({refresh++}) { Text("Refresh results") }
            }
            if (query == null) item { SearchGuide(area) }
            else {
                if (!loading && !error && results.isNotEmpty() && results.all { it.rows.isEmpty() }) item {
                    Text("No matches"+(area?.let { " in "+it.label } ?: ""),style=MaterialTheme.typography.titleLarge)
                    Text("Try a shorter phrase or check the spelling.")
                    if (area != null) TextButton({session.area=null}) { Text("Search all sections") }
                }
                if (pages.size>1) item { TextButton({pages.removeAt(pages.lastIndex)}) { Text("‹ Previous results") } }
                results.forEach { group ->
                    if (group.rows.isNotEmpty()) {
                        item(key=group.area.name) {
                            Row(Modifier.heightIn(min=48.dp),verticalAlignment=Alignment.CenterVertically) {
                                Text(group.area.label,Modifier.weight(1f).semantics { heading() },
                                    style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.primary)
                                if (area == null && group.full && group.more) TextButton({session.area=group.area}) {
                                    Text("View "+group.area.label+" results ›")
                                }
                            }
                        }
                        items(group.rows,key={it.key}) { hit -> SearchCard(hit,query,if(refocus==hit.key) Modifier.focusRequester(requester) else Modifier) { choose(hit) } }
                        if (area != null && !loading && group.more) item {
                            OutlinedButton({group.cursor?.let { pages.add(it) }},Modifier.fillMaxWidth()) { Text("Next results ›") }
                        }
                    }
                }
            }
        }
    }
    selected?.let { (hit,record) ->
        var failed by remember(hit) { mutableStateOf(false) }
        CalendarSheet(hit.source.area.label,{if (!opening) selected=null}) {
            Text(record.label,color=MaterialTheme.colorScheme.primary)
            Text(record.title,style=MaterialTheme.typography.titleLarge)
            val label = when (val target = record.target) {
                is Destination.Entry -> if (hit.source==SearchSource.NOTE_DRAFT) "Resume draft" else "Open journal entry"
                is Destination.Conversation -> "Open in Discuss"
                is Destination.Calendar -> listOf("Open day","Open routines","Open habits")[target.tab]
                is Destination.Memory -> "Review memory"
            }
            Button({
                opening=true
                scope.launch {
                    try {
                        controller.readForScreen { db,signal -> db.search(hit.snapshot,signal) { it.read(hit) } }
                        open(hit,record.target) { ok -> opening=false; failed=!ok }
                    } catch (stop: CancellationException) { throw stop }
                    catch (_: Exception) { opening=false; failed=true }
                }
            },enabled=!opening) { Text(label) }
            if (failed) Text("Check for a pending edit or reply and refresh the results.")
            HorizontalDivider()
            for (field in record.fields) Text(field)
        }
    }
}


@Composable
private fun SearchFilters(area: SearchArea?, typing: Boolean, change: (SearchArea?) -> Unit) {
    val device = LocalConfiguration.current
    val options = listOf(null)+SearchArea.entries
    if (typing || device.screenHeightDp < 540 || device.screenWidthDp < 350 || device.fontScale > 1.25f) {
        var menu by remember { mutableStateOf(false) }
        Box {
            TextButton({menu=true}) { Text(area?.label ?: "All"); Text("  ▾") }
            DropdownMenu(expanded=menu,onDismissRequest={menu=false}) {
                options.forEach { option ->
                    DropdownMenuItem(text={ Text(option?.label ?: "All") },onClick={menu=false; change(option)})
                }
            }
        }
    } else {
        Column(Modifier.selectableGroup().padding(top=8.dp)) {
            for (row in options.chunked(3)) Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                for (option in row) {
                    val selected = area == option
                    val colors = MaterialTheme.colorScheme
                    val tint by animateColorAsState(
                        if (selected) colors.primaryContainer else colors.surfaceContainer,
                        tween(if (LocalMotionAllowed.current) 140 else 0),label="Search section")
                    Box(Modifier.weight(1f).heightIn(min=48.dp)
                        .selectable(selected,role=Role.Tab,onClick={change(option)}),contentAlignment=Alignment.Center) {
                        Surface(Modifier.fillMaxWidth(),shape=RoundedCornerShape(13.dp),
                            color=tint,contentColor=if (selected) colors.onPrimaryContainer else colors.onSurfaceVariant) {
                            Box(Modifier.heightIn(min=40.dp).padding(horizontal=2.dp),contentAlignment=Alignment.Center) {
                                Text(option?.label ?: "All",style=MaterialTheme.typography.labelLarge,
                                    fontWeight=if (selected) FontWeight.Bold else FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchGuide(area: SearchArea?) {
    Surface(Modifier.fillMaxWidth().padding(top=14.dp),shape=RoundedCornerShape(20.dp),
        color=MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text(area?.label ?: "Find it in your vault",style=MaterialTheme.typography.titleLarge)
            Text(when (area) {
                null -> "Look up a phrase, a project name or a date like 2027-01-09. Choose a section to narrow the results."
                SearchArea.JOURNAL -> "Search entries, milestones, drafts, outlines and attachment names. Journal filters include date and sharing options."
                SearchArea.DISCUSS -> "Find your messages, replies and drafts across all conversations."
                SearchArea.CALENDAR -> "Find tasks, activities, notes, checklists, routines, habits, check-ins and timers."
                SearchArea.THOUGHTS -> "Look through original passages, saved wording and unfinished reviews."
                SearchArea.MEMORY -> "Search saved topics, facts, categories and earlier versions."
            })
            HorizontalDivider()
            Text("Private to this device · Search doesn’t change what Discuss can recall.",
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SearchCard(hit: SearchHit, query: SearchText, modifier: Modifier, choose: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    fun marked(text: String) = buildAnnotatedString {
        append(text)
        val at = query.index(text)
        if (at >= 0) addStyle(SpanStyle(background=colors.primaryContainer,color=colors.onPrimaryContainer,
            fontWeight=FontWeight.Bold),at,at+query.query.length)
    }
    Surface(onClick=choose,modifier=modifier,shape=RoundedCornerShape(16.dp),color=colors.surfaceContainer) {
        Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(marked(hit.label),style=MaterialTheme.typography.labelMedium,color=colors.primary)
                Text(marked(hit.title),style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                if (hit.snippet.isNotEmpty()) Text(marked(hit.snippet),maxLines=3,overflow=TextOverflow.Ellipsis,
                    style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant)
            }
            Spacer(Modifier.width(8.dp))
        LineIcon(Glyph.RIGHT,colors.primary)
        }
    }
}
