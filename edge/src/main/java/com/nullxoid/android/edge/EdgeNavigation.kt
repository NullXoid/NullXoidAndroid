package com.nullxoid.android.edge

import android.view.accessibility.AccessibilityManager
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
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
import kotlinx.coroutines.flow.drop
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
internal fun EdgeNavigation(pager: PagerState, page: EdgePage?, navigate: (EdgePage) -> Unit, back: () -> Unit,
    visits: EdgeVisits, privacyEpoch: Long, canLock: Boolean, lock: () -> Unit, status: OrbState, milestone: Boolean,
    pageContent: @Composable (EdgePage) -> Unit) {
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
    val canReturn = page != null || visits.available
    BackHandler(enabled = canReturn && !choosing, onBack = back)
    LaunchedEffect(pager, page) {
        snapshotFlow { pager.currentPage }.drop(1).collect { dismissKeyboard() }
    }
    LaunchedEffect(refocus, choosing) {
        if (refocus && !choosing) {
            withFrameNanos { }
            opener.requestFocus()
            refocus = false
        }
    }
    val selected = page ?: EdgePage.entries[pager.currentPage]
    val ime = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val compact = ime || LocalConfiguration.current.screenHeightDp < 490
    CompositionLocalProvider(LocalScreenChooser provides openChooser) {
        Scaffold { insets ->
            Column(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()) {
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (canReturn && !ime) ToolButton(Glyph.BACK,"Back",action=back)
                    if (compact) ScreenOpener(status, milestone, opener, true, openChooser)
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
                        Column(Modifier.fillMaxSize().arrive(visits.instance,direction=visits.direction).semantics { paneTitle = page.title }
                            .then(if (page == EdgePage.SETTINGS) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                            .padding(horizontal = if (page == EdgePage.CALENDAR && LocalConfiguration.current.screenWidthDp < 376)
                                12.dp else 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (page == EdgePage.SETTINGS) PageHeading(page.title)
                            pageContent(page)
                        }
                    } else {
                        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize().arrive(visits.instance,direction=visits.direction), verticalAlignment = Alignment.Top) { index ->
                            val dest = EdgePage.entries[index]
                            Column(Modifier.fillMaxSize().semantics { paneTitle = dest.title }.padding(horizontal = 16.dp)) {
                                pageContent(dest)
                            }
                        }
                    }
                }
                if (!compact) NavigationDock(selected, status, milestone, opener, openChooser, go)
            }
        }
        if (choosing) ScreenMenu(selected, status, milestone, canLock, lock = { choosing = false; lock() },
            dismiss = closeChooser, choose = { closeChooser(); go(it) })
    }
}

@Composable
private fun ScreenOpener(state: OrbState, milestone: Boolean, requester: FocusRequester, compact: Boolean, open: () -> Unit) {
    val mod = Modifier.focusRequester(requester).focusProperties { canFocus = true }.testTag("screens")
        .clip(RoundedCornerShape(24.dp))
        .semantics { stateDescription = if (milestone) "Milestone saved" else state.label }
        .clickable(role = Role.Button, onClickLabel = "Choose a screen", onClick = open)
        .sizeIn(minHeight = 48.dp, minWidth = 48.dp)
    if (compact) {
        Row(mod.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            NullXoidOrb(state, milestone, 30.dp)
            Text("Screens", Modifier.padding(start = 4.dp), style = MaterialTheme.typography.labelMedium)
        }
    } else {
        Column(mod.padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            NullXoidOrb(state, milestone, 44.dp)
            Text("Screens", style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun NavigationDock(current: EdgePage, status: OrbState, milestone: Boolean, requester: FocusRequester,
    open: () -> Unit, navigate: (EdgePage) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.fillMaxWidth().testTag("dock").holdAndSwipeUp(open)
        .padding(horizontal = 14.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        Surface(Modifier.widthIn(max = 440.dp).fillMaxWidth(), color = colors.surfaceContainer.copy(alpha = .96f),
            shape = RoundedCornerShape(36.dp), border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = .54f)),
            shadowElevation = 5.dp) {
            Row(Modifier.padding(horizontal = 8.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                for (page in listOf(EdgePage.JOURNAL, EdgePage.DISCUSS)) {
                    if (page == EdgePage.DISCUSS) ScreenOpener(status, milestone, requester, false, open)
                    Destination(page, page == current, Modifier.weight(1f), true, navigate)
                }
            }
        }
    }
}

@Composable
private fun Destination(page: EdgePage, active: Boolean, modifier: Modifier, dock: Boolean, navigate: (EdgePage) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val ink = if (active) colors.onPrimaryContainer else colors.onSurfaceVariant
    val fill = if (active) colors.primaryContainer else if (dock) androidx.compose.ui.graphics.Color.Transparent else colors.surfaceContainer
    val shade by animateColorAsState(fill, tween(if(LocalMotionAllowed.current) 185 else 0), label="Destination")
    val base = modifier.focusProperties { canFocus = true }.testTag("destination-${page.name}").clip(RoundedCornerShape(28.dp)).background(shade)
        .semantics { selected = active }.clickable(role = Role.Button) { navigate(page) }
        .heightIn(min = 52.dp).padding(horizontal = 6.dp, vertical = 4.dp)
    val label: @Composable () -> Unit = {
        Text(page.title, color = ink, style = if (dock) MaterialTheme.typography.labelLarge else MaterialTheme.typography.titleSmall,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
    }
    if (dock) Column(base, horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        DestinationSymbol(page, ink)
        label()
    } else Row(base, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        DestinationSymbol(page, ink)
        Spacer(Modifier.width(8.dp))
        label()
    }
}

/** Compose's AccessibilityManager exposes timeout policy. Android owns touch exploration. */
@Composable
private fun touchExplorationEnabled(): Boolean {
    val manager = LocalContext.current.getSystemService(AccessibilityManager::class.java)
    var enabled by remember(manager) { mutableStateOf(manager?.isTouchExplorationEnabled == true) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { enabled = it }
        manager?.addTouchExplorationStateChangeListener(listener)
        enabled = manager?.isTouchExplorationEnabled == true
        onDispose { manager?.removeTouchExplorationStateChangeListener(listener) }
    }
    return enabled
}

@Composable
private fun ScreenMenu(current: EdgePage, state: OrbState, milestone: Boolean, canLock: Boolean,
    lock: () -> Unit, dismiss: () -> Unit, choose: (EdgePage) -> Unit) {
    val first = remember { FocusRequester() }
    Dialog(onDismissRequest = dismiss, properties = DialogProperties(usePlatformDefaultWidth = false,
        securePolicy = SecureFlagPolicy.SecureOn)) {
        // A dedicated modal window isolates accessibility traversal and system Back.
        BoxWithConstraints(Modifier.fillMaxSize().semantics { paneTitle = "Choose a screen" },
            contentAlignment = Alignment.Center) {
            val exploring = touchExplorationEnabled()
            val linear = maxWidth < 370.dp || maxHeight < 510.dp || LocalDensity.current.fontScale > 1.2f || exploring
            val colors = MaterialTheme.colorScheme
            // Hide the private page and its Android text fields without disposing the editor.
            Box(Modifier.matchParentSize().background(Brush.radialGradient(
                listOf(colors.primaryContainer, colors.surfaceContainer, colors.background)
            ))
                .pointerInput(Unit) { detectTapGestures { dismiss() } })
            Surface(Modifier.safeDrawingPadding().padding(16.dp).arrive(sheet=true).widthIn(max = 410.dp).fillMaxWidth(),
                color = colors.surface, shape = RoundedCornerShape(30.dp), shadowElevation = 8.dp) {
                Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                        Text("Choose a screen",Modifier.weight(1f).padding(start=8.dp).semantics { heading() },
                            style=MaterialTheme.typography.titleLarge)
                        ToolButton(Glyph.CLOSE,"Close",action=dismiss)
                    }
                    if (linear) {
                        Column(Modifier.fillMaxWidth().testTag("linear-menu"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            EdgePage.entries.forEach { dest ->
                                Destination(dest, dest == current,
                                    Modifier.fillMaxWidth().then(if (dest == EdgePage.JOURNAL) Modifier.focusRequester(first) else Modifier),
                                    false, choose)
                            }
                        }
                    } else {
                        Box(Modifier.fillMaxWidth().height(276.dp).testTag("orbital-menu"), contentAlignment = Alignment.Center) {
                            Canvas(Modifier.matchParentSize()) {
                                val sky = colors.primary
                                drawCircle(Brush.radialGradient(listOf(sky.copy(alpha=.2f), sky.copy(alpha=0f))))
                                for (r in listOf(.54f, .8f)) {
                                    val w = size.width*r
                                    val h = size.height*r
                                    drawOval(sky.copy(alpha=.24f), Offset(center.x-w/2,center.y-h/2), Size(w,h),style=Stroke(1.dp.toPx()))
                                }
                            }
                            NullXoidOrb(state, milestone, 68.dp)
                            for ((dest, where) in listOf(EdgePage.JOURNAL to Alignment.CenterStart,
                                EdgePage.DISCUSS to Alignment.CenterEnd, EdgePage.SEARCH to Alignment.TopStart,
                                EdgePage.MEMORY to Alignment.TopEnd,
                                EdgePage.CALENDAR to Alignment.BottomStart, EdgePage.SETTINGS to Alignment.BottomEnd)) {
                                Destination(dest, current == dest, Modifier.align(where).width(110.dp)
                                    .then(if (dest == EdgePage.JOURNAL) Modifier.focusRequester(first) else Modifier), false, choose)
                            }
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(start=10.dp),verticalAlignment=Alignment.CenterVertically) {
                        Text(state.label,Modifier.weight(1f),style=MaterialTheme.typography.bodyMedium,color=colors.onSurfaceVariant)
                        if (canLock) ToolButton(Glyph.LOCK,"Lock vault",action=lock)
                    }
                }
            }
            LaunchedEffect(linear) { withFrameNanos { }; first.requestFocus() }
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
