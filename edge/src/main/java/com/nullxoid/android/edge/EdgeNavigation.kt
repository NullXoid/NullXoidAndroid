package com.nullxoid.android.edge

import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.composed
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.*
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import kotlin.math.abs
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color

internal val LocalScreenChooser = staticCompositionLocalOf<() -> Unit> { {} }

internal enum class EdgePage(val title: String, val detail: String) {
    JOURNAL("Journal", "Your writing and milestones"),
    DISCUSS("Discuss", "Conversations with NullXoid"),
    SEARCH("Search", "Find words, conversations and plans"),
    CALENDAR("Calendar", "Plan activities and tasks"),
    MEMORY("Memory", "Review and manage saved facts"),
    SETTINGS("Settings", "Models, appearance and vault security")
}

@Composable
internal fun EdgeNavigation(navigate: (EdgePage) -> Unit, back: () -> Unit,
    visits: EdgeVisits, privacyEpoch: Long, canLock: Boolean, lock: () -> Unit, status: OrbState, milestone: Boolean,
    canSwipe:Boolean=true, pageContent: @Composable (EdgePage) -> Unit) {
    val selected=visits.page
    val page=selected.takeUnless { it.pagerIndex!=null }
    // Navigation owns the initial index. Never restore a private pager from saved instance state.
    val pager=remember(visits,selected) { PagerState(currentPage=selected.pagerIndex ?: 0) { 2 } }
    val dispatcher=LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
    var swiped by remember(visits) { mutableLongStateOf(-1) }
    var choosing by remember(privacyEpoch, canLock) { mutableStateOf(false) }
    var refocus by remember(privacyEpoch) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val opener = remember { FocusRequester() }
    fun dismissKeyboard() { focus.clearFocus(force = true); keyboard?.hide() }
    val openChooser: () -> Unit = { dismissKeyboard(); choosing = true }
    val closeChooser: () -> Unit = { choosing = false; refocus = true }
    // Pass the same action to both controls. Local callable references can compare
    // equal across sessions even when they capture different navigation callbacks.
    val dateLink=LocalDateLink.current
    val go: (EdgePage) -> Unit = { dest -> dismissKeyboard(); navigate(dest) }
    val canReturn=visits.canBack
    val localBack=visits.editor || selected==EdgePage.JOURNAL && visits.browsing.universe!=null ||
        selected==EdgePage.SEARCH && visits.searching.advanced
    BackHandler(enabled = canReturn && !choosing, onBack = back)
    val latestGo by rememberUpdatedState(go)
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { index ->
            if(selected.pagerIndex!=null && index!=selected.pagerIndex && selected==visits.page) {
                swiped=visits.instance+1
                latestGo(pagerPage(index))
            }
        }
    }
    LaunchedEffect(refocus, choosing) {
        if (refocus && !choosing && canLock) {
            withFrameNanos { }
            opener.requestFocus()
            refocus = false
        }
    }
    val ime = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val compact = ime || LocalConfiguration.current.screenHeightDp < 490
    val returning=LocalReturnController.current
    CompositionLocalProvider(LocalReturnController provides returning.takeUnless{choosing || pager.isScrollInProgress},
        LocalScreenChooser provides openChooser) {
        Scaffold { insets ->
            Column(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (canReturn && !ime && !localBack) ToolButton(Glyph.BACK,"Back") { dispatcher?.onBackPressed() ?: back() }
                    if (canLock && compact) ScreenOpener(status, milestone, opener, true, openChooser)
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp).heightIn(min=48.dp).then(
                        if (canLock && page != EdgePage.CALENDAR) Modifier.clickable(role=Role.Button,
                            onClickLabel="Open Calendar") { dismissKeyboard();dateLink(java.time.LocalDate.now()) }.calendarSwipe { dismissKeyboard();dateLink(java.time.LocalDate.now()) }
                        else Modifier),verticalArrangement=Arrangement.Center) {
                        if (!compact && canLock && page != EdgePage.CALENDAR) Text(java.time.LocalDate.now().calendarLabel(), style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        Text(status.label, style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
                    }
                    if (canLock && !compact && page != EdgePage.SEARCH)
                        ToolButton(Glyph.SEARCH,"Search vault") { go(EdgePage.SEARCH) }
                    if (canLock) ToolButton(Glyph.LOCK,"Lock vault",action=lock)
                }
                if(canLock && page!=EdgePage.CALENDAR && !ime && !compact) TimerShortcut()
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    if (page != null) {
                        val arrival=if(visits.instant) Modifier else Modifier.arrive(visits.instance,direction=visits.direction)
                        Column(Modifier.fillMaxSize().then(arrival).semantics { paneTitle = page.title }
                            .then(if (page == EdgePage.SETTINGS) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                            .padding(horizontal = if (page == EdgePage.CALENDAR && LocalConfiguration.current.screenWidthDp < 376)
                                12.dp else 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (page == EdgePage.SETTINGS) PageHeading(page.title)
                            pageContent(page)
                        }
                    } else {
                        val universe=selected==EdgePage.JOURNAL && !visits.editor && visits.browsing.universe!=null
                        val arrival=if(visits.instant || universe || swiped==visits.instance) Modifier
                            else Modifier.arrive(visits.instance,direction=visits.direction)
                        HorizontalPager(state=pager, userScrollEnabled=canLock && canSwipe && !choosing && !visits.editor &&
                            visits.browsing.universe==null && !ime && visits.cards==null,
                            modifier=Modifier.fillMaxSize().then(arrival), verticalAlignment=Alignment.Top) { index ->
                            val dest=pagerPage(index)
                            Column(Modifier.fillMaxSize().semantics { paneTitle = dest.title }.padding(horizontal = 16.dp)) {
                                CompositionLocalProvider(LocalReturnController provides LocalReturnController.current.takeIf { dest==selected }) {
                                    if(dest==selected || pager.isScrollInProgress) pageContent(dest)
                                }
                            }
                        }
                    }
                }
                if (canLock && !compact) NavigationDock(selected, status, milestone, opener, openChooser, go)
            }
        }
        if (choosing) ScreenMenu(selected, status, milestone, canLock, lock = { choosing = false; lock() },
            dismiss = closeChooser, choose = { closeChooser(); go(it) })
    }
}

@Composable
private fun ScreenOpener(state: OrbState, milestone: Boolean, requester: FocusRequester, compact: Boolean, open: () -> Unit) {
    val mod = Modifier.focusRequester(requester).focusProperties { canFocus = true }.testTag("screens")
        .clip(RoundedCornerShape(14.dp))
        .semantics { stateDescription = if (milestone) "Milestone saved" else state.label }
        .clickable(role = Role.Button, onClickLabel = "Choose a screen", onClick = open)
        .sizeIn(minHeight = 48.dp, minWidth = 48.dp).padding(horizontal=6.dp)
    val short=compact || compactDock()
    val button=if(short)mod.semantics { contentDescription="Screens" } else mod
    Column(button, horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center) {
        NullXoidOrb(state,milestone,if(compact)30.dp else 26.dp)
        if(!short)Text("Screens",style=MaterialTheme.typography.labelMedium)
    }
}

@Composable
private fun compactDock() = LocalDensity.current.fontScale>1.2f || LocalConfiguration.current.screenWidthDp<360

private val primary=listOf(EdgePage.CALENDAR,EdgePage.JOURNAL,EdgePage.DISCUSS)
private val menuOrder=primary+listOf(EdgePage.SEARCH,EdgePage.MEMORY,EdgePage.SETTINGS)

@Composable
private fun NavigationDock(current:EdgePage,status:OrbState,milestone:Boolean,requester:FocusRequester,
    open:()->Unit,navigate:(EdgePage)->Unit) {
    val colors=MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().testTag("dock").holdAndSwipeUp(open),horizontalAlignment=Alignment.CenterHorizontally) {
        HorizontalDivider(color=colors.outlineVariant.copy(alpha=.55f))
        Row(Modifier.widthIn(max=500.dp).fillMaxWidth().padding(horizontal=4.dp,vertical=5.dp),
            verticalAlignment=Alignment.CenterVertically) {
            for(dest in primary)Destination(dest,current==dest,Modifier.weight(1f),true,navigate)
            Box(Modifier.weight(1f),contentAlignment=Alignment.Center) {
                ScreenOpener(status,milestone,requester,false,open)
            }
        }
    }
}

@Composable
private fun Destination(page:EdgePage,active:Boolean,modifier:Modifier,dock:Boolean,navigate:(EdgePage)->Unit) {
    val colors=MaterialTheme.colorScheme
    val short=dock && compactDock()
    val fill=if(active) colors.primaryContainer else Color.Transparent
    val shade by animateColorAsState(fill,tween(if(LocalMotionAllowed.current)165 else 0),label="Destination")
    val ink=if(active)colors.onPrimaryContainer else colors.onSurfaceVariant
    val mod=modifier.focusProperties { canFocus=true }.testTag("destination-"+page.name)
        .clip(RoundedCornerShape(18.dp)).semantics {
            selected=active
            if(short)contentDescription=page.title
        }.clickable(role=Role.Tab){navigate(page)}.heightIn(min=48.dp)
    if(dock)Column(mod, horizontalAlignment=Alignment.CenterHorizontally, verticalArrangement=Arrangement.Center) {
        Box(Modifier.background(shade,RoundedCornerShape(20.dp)).padding(horizontal=14.dp,vertical=3.dp)) {
            DestinationSymbol(page,ink)
        }
        if(!short)Text(page.title,style=MaterialTheme.typography.labelMedium,
            color=if(active)colors.primary else ink,fontWeight=if(active)FontWeight.Bold else FontWeight.Medium)
    } else Row(mod.background(shade).padding(horizontal=14.dp,vertical=12.dp),verticalAlignment=Alignment.CenterVertically) {
        DestinationSymbol(page,ink)
        Spacer(Modifier.width(14.dp))
        Text(page.title,Modifier.weight(1f),color=ink,style=MaterialTheme.typography.titleMedium)
        if(active)Text("✓",color=ink,modifier=Modifier.clearAndSetSemantics {})
    }
}

@Composable
private fun ScreenMenu(current: EdgePage, state: OrbState, milestone: Boolean, canLock: Boolean,
    lock: () -> Unit, dismiss: () -> Unit, choose: (EdgePage) -> Unit) {
    val first=remember { FocusRequester() }
    val colors=MaterialTheme.colorScheme
    Dialog(onDismissRequest=dismiss,properties=DialogProperties(usePlatformDefaultWidth=false,
        securePolicy=SecureFlagPolicy.SecureOn)) {
        Box(Modifier.fillMaxSize().semantics { paneTitle="Choose a screen" },contentAlignment=Alignment.Center) {
            Box(Modifier.matchParentSize().background(colors.background).pointerInput(Unit) { detectTapGestures { dismiss() } })
            Surface(Modifier.safeDrawingPadding().padding(16.dp).widthIn(max=420.dp).fillMaxWidth().arrive(sheet=true),
                color=colors.surfaceContainer,shape=RoundedCornerShape(28.dp)) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        PageHeading("Screens",Modifier.weight(1f).padding(start=10.dp))
                        ToolButton(Glyph.CLOSE,"Close",action=dismiss)
                    }
                    Column(Modifier.fillMaxWidth().testTag("linear-menu"),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        for(dest in menuOrder)Destination(dest,current==dest,Modifier.fillMaxWidth().then(
                            if(dest==current) Modifier.focusRequester(first) else Modifier),false,choose)
                    }
                    HorizontalDivider()
                    Row(Modifier.fillMaxWidth().padding(start=10.dp),verticalAlignment=Alignment.CenterVertically) {
                        NullXoidOrb(state,milestone,28.dp)
                        Text(state.label,Modifier.weight(1f).padding(start=12.dp),style=MaterialTheme.typography.bodyMedium,
                            color=colors.onSurfaceVariant)
                        if(canLock)ToolButton(Glyph.LOCK,"Lock vault",action=lock)
                    }
                }
            }
            LaunchedEffect(Unit) { withFrameNanos { };first.requestFocus() }
        }
    }
}

/** Observe the press before a settling pager consumes it. Ordinary drags pass through untouched. */
@Composable
internal fun Modifier.holdAndSwipeUp(open: () -> Unit): Modifier {
    val onOpen by rememberUpdatedState(open)
    var armed by remember { mutableStateOf(false) }
    val ink=MaterialTheme.colorScheme.primary
    val color by animateColorAsState(if(armed) ink.copy(alpha=.18f) else Color.Transparent,
        tween(if(!armed && LocalMotionAllowed.current) 150 else 0),label="Hold feedback")
    return drawWithContent {
        drawContent()
        drawRect(color)
        if(armed) drawRect(ink,style=Stroke(3.dp.toPx()))
    }.pointerInput(Unit) {
        val distance = 48.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val slop = viewConfiguration.touchSlop
            try {
                // A stationary pointer sends no move event when the long press matures.
                val cancelled=withTimeoutOrNull(viewConfiguration.longPressTimeoutMillis) {
                    while(true) {
                        val c=awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                        if(!c.pressed || c.id!=down.id || (c.position-down.position).getDistance()>slop) break
                    }
                    true
                }
                if(cancelled==true) return@awaitEachGesture
                armed=true
                while(true) {
                    val c=awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                    if(!c.pressed || c.id!=down.id) break
                    val delta=c.position-down.position
                    if(delta.getDistance()<=slop) continue
                    if(-delta.y<=abs(delta.x)*1.3f) break
                    c.consume()
                    if(-delta.y>=distance) { onOpen();break }
                }
            } finally { armed=false }
        }
    }
}

// Only the app header owns this gesture. Leave horizontal paging and the OS edges alone.
private fun Modifier.calendarSwipe(open: () -> Unit) = composed {
    val current by rememberUpdatedState(open)
    pointerInput(Unit) {
        awaitEachGesture {
            val down=awaitFirstDown(requireUnconsumed=false)
            while(true) {
                val c=awaitPointerEvent().changes.singleOrNull() ?: break
                if(!c.pressed || c.id!=down.id) break
                val delta=c.position-down.position
                if(abs(delta.y)>24.dp.toPx() || delta.x>viewConfiguration.touchSlop) break
                if(delta.x < -viewConfiguration.touchSlop) c.consume()
                if(delta.x < -48.dp.toPx()) { current();break }
            }
        }
    }
}
