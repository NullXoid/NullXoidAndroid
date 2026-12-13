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
    NOTES("Notes", "Journal entries and drafts"),
    CHAT("Chat", "Private conversations"),
    MODELS("Models", "Installed models and local inference"),
    VAULT("Vault", "Encrypted backups and auto-lock")
}

@Composable
internal fun EdgeNavigation(
    pager: PagerState,
    privacyEpoch: Long,
    canLock: Boolean,
    lock: () -> Unit,
    pageContent: @Composable (EdgePage) -> Unit,
) {
    val pages = EdgePage.entries
    var choosing by remember(privacyEpoch) { mutableStateOf(false) }
    val scroll = remember(privacyEpoch) { pages.map { ScrollState(0) } }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    fun leaveEditor() {
        focus.clearFocus(force = true)
        keyboard?.hide()
    }
    fun openChooser() {
        leaveEditor()
        choosing = true
    }
    BackHandler(enabled = choosing) { choosing = false }
    LaunchedEffect(pager, focus, keyboard) {
        snapshotFlow { pager.currentPage }.drop(1).collect { leaveEditor() }
    }

    Scaffold { insets ->
        Column(Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding()
            .then(if (choosing) Modifier else Modifier.holdAndSwipeUp { openChooser() })) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("NullXoid Edge", modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                if (canLock) TextButton(onClick = lock) { Text("Lock vault") }
                TextButton(onClick = { if (choosing) choosing = false else openChooser() }) {
                    Text(if (choosing) "Close" else "Screens")
                }
            }
            HorizontalDivider()
            if (choosing) {
                ScreenChooser(pages[pager.currentPage]) { page ->
                    pager.requestScrollToPage(page.ordinal)
                    choosing = false
                }
            } else {
                HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), key = { pages[it].name },
                    verticalAlignment = Alignment.Top) { index ->
                    val page = pages[index]
                    Column(Modifier.fillMaxSize().semantics { paneTitle = page.title }
                        .verticalScroll(scroll[index]).padding(horizontal = 20.dp, vertical = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(page.title, modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge)
                        pageContent(page)
                    }
                }
            }
        }
    }
}

@Composable
private fun ScreenChooser(current: EdgePage, select: (EdgePage) -> Unit) {
    Column(Modifier.fillMaxSize().semantics { paneTitle = "Choose a screen" }.verticalScroll(rememberScrollState())
        .padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Choose a screen", modifier = Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium)
        Text("Swipe sideways to change screens. Hold an empty area, then swipe up to open this list.",
            style = MaterialTheme.typography.bodyMedium)
        for (page in EdgePage.entries) {
            val active = page == current
            OutlinedCard(onClick = { select(page) }, modifier = Modifier.fillMaxWidth().semantics { selected = active },
                colors = CardDefaults.outlinedCardColors(containerColor = if (active) MaterialTheme.colorScheme.secondaryContainer
                    else MaterialTheme.colorScheme.surface)) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                    Text(page.title, style = MaterialTheme.typography.titleMedium)
                    Text(page.detail, style = MaterialTheme.typography.bodyMedium)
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
