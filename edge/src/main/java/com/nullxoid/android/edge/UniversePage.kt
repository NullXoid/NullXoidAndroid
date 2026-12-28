package com.nullxoid.android.edge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*
import kotlinx.coroutines.CancellationException
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

/** Stored only in the visible Journal browser. No entry body or description travels in history. */
internal class UniverseVisit(initial: YearMonth,var zone: ZoneId) {
    var month by mutableStateOf(initial)
    val pages=mutableStateListOf<StarCursor?>(null)
    var selected by mutableStateOf<String?>(null)
    var detail by mutableStateOf(false)
    var index=0
    var offset=0
    var version: Long?=null

    fun jump(to: YearMonth) {
        month=to
        pages.clear()
        pages.add(null)
        reset()
    }
    fun reset() { selected=null; detail=false; index=0; offset=0 }
}

@Composable
internal fun UniversePage(controller: VaultController,vault: VaultView,visit: UniverseVisit,zone: ZoneId,
                          close: ()->Unit,open: (String?)->Unit) {
    val month=visit.month
    val cursor=visit.pages.last()
    val monthLabel=month.format(DateTimeFormatter.ofPattern("MMMM yyyy",Locale.getDefault()))
    val dateFormat=DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)
    val version=vault.journalVersion
    var retry by remember { mutableIntStateOf(0) }
    var result by remember(month,cursor,zone,version,retry) { mutableStateOf<SkyPage?>(null) }
    var failed by remember(month,cursor,zone,version,retry) { mutableStateOf(false) }
    LaunchedEffect(month,cursor,zone,version,retry) {
        if(visit.zone!=zone || (visit.version!=null && visit.version!=version && cursor!=null)) {
            visit.zone=zone
            visit.jump(month)
            if(cursor!=null) return@LaunchedEffect
        }
        visit.version=version
        try {
            val page=controller.queryJournal { universe(month,zone,cursor) }
            if(page.points.none { it.id==visit.selected }) {
                visit.detail=false
                visit.selected=page.points.lastOrNull()?.id
            }
            result=page
        } catch(stop: CancellationException) { throw stop }
        catch(_: Exception) { failed=true }
    }
    fun back() { if(visit.detail) visit.detail=false else close() }
    BackHandler { back() }
    val page=result
    val point=page?.points?.firstOrNull { it.id==visit.selected }
    Column(Modifier.fillMaxSize().arrive(visit.detail,direction=if(visit.detail) 1 else -1)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            ToolButton(Glyph.BACK,if(visit.detail) "Back to Universe" else "Back to Journal",action=::back)
            PageHeading(if(visit.detail) "Milestone" else "Personal Universe",Modifier.weight(1f))
        }
        if(failed) {
            Text("Couldn’t open milestones.")
            TextButton({retry++}) { Text("Retry") }
        } else if(page==null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else if(point!=null && visit.detail) {
            MilestoneDetail(controller,point,dateFormat,version,open)
        } else {
            val list=remember(month,cursor) { LazyListState(visit.index,visit.offset) }
            LaunchedEffect(list) {
                snapshotFlow { list.firstVisibleItemIndex to list.firstVisibleItemScrollOffset }.collect { (i,offset) ->
                    if(month==visit.month && cursor==visit.pages.last()) {
                        visit.index=i
                        visit.offset=offset
                    }
                }
            }
            LazyColumn(Modifier.fillMaxSize(),state=list,verticalArrangement=Arrangement.spacedBy(10.dp),
                contentPadding=PaddingValues(bottom=24.dp)) {
                item {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        ToolButton(Glyph.LEFT,"Previous month",month.year>1) { visit.jump(month.minusMonths(1)) }
                        Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                            Text(monthLabel,style=MaterialTheme.typography.titleMedium)
                            Text(if(page.total==1) "1 milestone" else "${page.total} milestones",
                                style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                        }
                        ToolButton(Glyph.RIGHT,"Next month",month.year<9999) { visit.jump(month.plusMonths(1)) }
                    }
                }
                if(point==null) item {
                    Surface(color=MaterialTheme.colorScheme.surfaceContainer,shape=MaterialTheme.shapes.large) {
                        Column(Modifier.fillMaxWidth().padding(18.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                            LineIcon(Glyph.STAR,MaterialTheme.colorScheme.primary)
                            Text("No milestones this month.",style=MaterialTheme.typography.titleMedium)
                            Text("Mark a milestone in a saved journal entry to see it here.")
                            page.earlier?.let { TextButton({visit.jump(it)}) { Text("Earlier milestones") } }
                            page.later?.let { TextButton({visit.jump(it)}) { Text("Later milestones") } }
                        }
                    }
                } else {
                    item { StarField(page.points,point.id,dateFormat) { visit.selected=it.id } }
                    item {
                        Surface(color=MaterialTheme.colorScheme.secondaryContainer,shape=MaterialTheme.shapes.extraLarge) {
                            Column(Modifier.fillMaxWidth().padding(16.dp).semantics { liveRegion=LiveRegionMode.Polite },
                                verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                Text(point.day.format(dateFormat),style=MaterialTheme.typography.labelLarge)
                                Text(point.title,style=MaterialTheme.typography.titleLarge,maxLines=3,overflow=TextOverflow.Ellipsis)
                                Button({visit.detail=true},Modifier.fillMaxWidth()) { Text("View milestone") }
                            }
                        }
                    }
                    item { Text("By date",Modifier.semantics { heading() },style=MaterialTheme.typography.titleMedium) }
                    if(cursor!=null) item {
                        TextButton({visit.reset(); visit.pages.removeAt(visit.pages.lastIndex)}) { Text("Previous milestones") }
                    }
                    items(page.points,key={it.id}) { star ->
                        Row(Modifier.fillMaxWidth().heightIn(min=60.dp).clip(MaterialTheme.shapes.medium)
                            .clickable(role=Role.Button) { visit.selected=star.id; visit.detail=true }
                            .padding(8.dp),verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                            LineIcon(Glyph.STAR,if(star.id==point.id) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                            Column(Modifier.weight(1f)) {
                                Text(star.title,style=MaterialTheme.typography.titleMedium,maxLines=2,overflow=TextOverflow.Ellipsis)
                                Text(star.day.format(dateFormat),style=MaterialTheme.typography.bodySmall)
                            }
                            LineIcon(Glyph.RIGHT)
                        }
                    }
                    page.next?.let { next -> item {
                        OutlinedButton({visit.reset(); visit.pages.add(next)},Modifier.fillMaxWidth()) { Text("More milestones") }
                    } }
                }
            }
        }
    }
}

@Composable
private fun MilestoneDetail(controller: VaultController,point: SkyPoint,format: DateTimeFormatter,
                            version: Long,open: (String?)->Unit) {
    var climb by remember(point,version) { mutableStateOf<Destination.Calendar?>(null) }
    val route=LocalClimbRoute.current
    var description by remember(point,version) { mutableStateOf<String?>(null) }
    var missing by remember(point,version) { mutableStateOf(false) }
    LaunchedEffect(point,version) {
        try {
            description=controller.queryJournal { milestone(point) }
            missing=description==null
            if(!missing && !controller.app.getSharedPreferences("appearance",0).getBoolean("coverCalendar",false))
                climb=controller.readForScreen { store,signal -> store.climb(signal){ destination(point) } }
        } catch(stop: CancellationException) { throw stop }
        catch(_: Exception) { missing=true }
    }
    Column(Modifier.verticalScroll(rememberScrollState()).padding(12.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        if(missing) Text("This milestone changed. Reopen it from Journal.")
        else if(description==null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else {
            LineIcon(Glyph.STAR,MaterialTheme.colorScheme.primary)
            Text(point.title,style=MaterialTheme.typography.headlineMedium)
            Text(point.day.format(format),color=MaterialTheme.colorScheme.primary)
            if(!description.isNullOrBlank()) Text(description.orEmpty())
            Button({ open(point.cursor.entry) },Modifier.fillMaxWidth()) { Text("Open journal entry") }
            climb?.let { target -> OutlinedButton({route(target)},Modifier.fillMaxWidth()){Text("View climb")} }
            Text("Opening the source leaves its sharing settings unchanged.",style=MaterialTheme.typography.bodySmall)
        }
    }
}

/** A sparse month uses distinct, deterministic touch cells. Dense months use the full list. */
@Composable
private fun StarField(points: List<SkyPoint>,selected: String,format: DateTimeFormatter,choose: (SkyPoint)->Unit) {
    val glow=Color(0xffcdb1ff)
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp))) {
        val columns=(maxWidth.value/52).toInt().coerceAtMost(7)
        if(columns<3 || points.size>columns*3) return@BoxWithConstraints
        val cells=columns*3
        val available=(0 until cells).toMutableSet()
        val width=maxWidth
        Box(Modifier.fillMaxWidth().height(180.dp).background(
            Brush.radialGradient(listOf(Color(0xff352257),Color(0xff0d0c1a)),radius=550f))) {
            Canvas(Modifier.matchParentSize()) {
                repeat(85) { i ->
                    val x=((i*71+19)%103)/103f
                    val y=((i*i*17+3*i+13)%107)/107f
                    drawCircle(glow.copy(alpha=.18f+(i%4)*.09f),(.4f+(i%3)*.2f).dp.toPx(),Offset(size.width*x,size.height*y))
                }
                rotate(-16f) {
                    drawOval(glow.copy(alpha=.18f),Offset(size.width*.08f,size.height*.18f),
                        Size(size.width*.84f,size.height*.64f),style=Stroke(1.dp.toPx()))
                }
            }
            for((i,point) in points.withIndex()) {
                val col=(point.day.dayOfMonth-1)*columns/point.day.lengthOfMonth()
                val ideal=(intArrayOf(1,0,2)[i%3])*columns+col
                val slot=available.minBy { kotlin.math.abs(it-ideal) }
                available.remove(slot)
                val current=point.id==selected
                val x=width*((slot%columns+.5f)/columns)-24.dp
                val y=(slot/columns*60+6).dp
                Box(Modifier.offset(x,y).size(48.dp).clip(CircleShape)
                    .background(Brush.radialGradient(listOf(glow.copy(alpha=if(current) .5f else .22f),Color.Transparent)))
                    .then(if(current) Modifier.border(1.dp,glow.copy(alpha=.55f),CircleShape) else Modifier)
                    .semantics { contentDescription=point.title+", "+point.day.format(format); this.selected=current }
                    .clickable(role=Role.Button) { choose(point) },contentAlignment=Alignment.Center) {
                    LineIcon(Glyph.STAR,if(current) Color.White else glow)
                }
            }
        }
    }
}
