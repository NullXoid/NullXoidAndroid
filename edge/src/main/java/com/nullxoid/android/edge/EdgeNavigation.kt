package com.nullxoid.android.edge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
import kotlin.math.abs

internal enum class EdgePage(val title: String, val detail: String) {
    JOURNAL("Journal", "Your writing and milestones"),
    DISCUSS("Discuss", "Conversations with NullXoid"),
    SEARCH("Search", "Find an entry or milestone"),
    SETTINGS("Settings", "Models, appearance and vault security")
}

@Composable
internal fun EdgeNavigation(pager: PagerState, page: EdgePage?, navigate: (EdgePage) -> Unit, back: () -> Unit,
    privacyEpoch: Long, canLock: Boolean, lock: () -> Unit, pageContent: @Composable (EdgePage) -> Unit) {
    var choosing by remember(privacyEpoch) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun openChooser() { focus.clearFocus(force=true); keyboard?.hide(); choosing=true }
    BackHandler(enabled=choosing || page!=null) { if(choosing) choosing=false else back() }
    LaunchedEffect(pager, page) { snapshotFlow { pager.currentPage }.drop(1).collect { focus.clearFocus(force=true); keyboard?.hide() } }
    Scaffold { insets ->
        Column(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()
            .then(if(choosing) Modifier else Modifier.holdAndSwipeUp { openChooser() })) {
            Row(Modifier.fillMaxWidth().padding(horizontal=8.dp),verticalAlignment=Alignment.CenterVertically) {
                TextButton(onClick={ if(page!=null) back() else openChooser() }, modifier=Modifier.weight(1f)) {
                    Text(if(page!=null) "Back" else "NullXoid", maxLines=1) }
                if(canLock) TextButton(onClick=lock) { Text("Lock vault") }
                TextButton(onClick={ navigate(EdgePage.SEARCH); choosing=false }) { Text("Search") }
                TextButton(onClick={ if(choosing) choosing=false else openChooser() }) { Text(if(choosing) "Close" else "Screens") }
            }
            HorizontalDivider()
            if(choosing) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).semantics { paneTitle="Choose a screen" }
                    .padding(20.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text("Choose a screen",style=MaterialTheme.typography.headlineLarge)
                    for(dest in EdgePage.entries) TextButton(onClick={ navigate(dest); choosing=false },modifier=Modifier.fillMaxWidth()) {
                        Column(Modifier.fillMaxWidth().padding(vertical=6.dp)) {
                            Text(dest.title,style=MaterialTheme.typography.titleLarge)
                            Text(dest.detail,style=MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
            } else if (page!=null) {
                Column(Modifier.fillMaxSize().semantics { paneTitle=page.title }.verticalScroll(rememberScrollState())
                    .padding(horizontal=20.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    Text(page.title,Modifier.semantics { heading() }, style=MaterialTheme.typography.headlineLarge)
                    pageContent(page)
                }
            } else {
                HorizontalPager(state=pager,modifier=Modifier.weight(1f),verticalAlignment=Alignment.Top) { index ->
                    val dest=EdgePage.entries[index]
                    Column(Modifier.fillMaxSize().semantics { paneTitle=dest.title }.padding(horizontal=16.dp)) { pageContent(dest) }
                }
                HorizontalDivider()
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                    for(dest in listOf(EdgePage.JOURNAL,EdgePage.DISCUSS,EdgePage.SETTINGS)) {
                        val active=dest.ordinal==pager.currentPage
                        TextButton(onClick={ navigate(dest) },modifier=Modifier.weight(1f).semantics { selected=active }) {
                            Text(dest.title,color=if(active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

/** Let controls claim their down event, and let ordinary drags reach the pager or the page scroller. */
@Composable
private fun Modifier.holdAndSwipeUp(open: () -> Unit): Modifier {
    val onOpen by rememberUpdatedState(open)
    return pointerInput(Unit) {
        val distance = 48.dp.toPx()
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Final)
            if (down.isConsumed) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            var draggingUp = false
            while (true) {
                val change = awaitPointerEvent(PointerEventPass.Initial).changes.singleOrNull() ?: break
                if (change.id != down.id || !change.pressed || change.isConsumed) break
                val delta = change.position - down.position
                if (change.uptimeMillis - down.uptimeMillis < viewConfiguration.longPressTimeoutMillis) {
                    if (delta.getDistance() > slop) break
                    continue
                }
                val up = -delta.y
                if (!draggingUp) {
                    if (delta.getDistance() <= slop) continue
                    if (up <= abs(delta.x) * 1.3f) break
                    draggingUp = true
                }
                change.consume()
                if (up >= distance && up > abs(delta.x) * 1.3f) {
                    onOpen()
                    break
                }
            }
        }
    }
}
