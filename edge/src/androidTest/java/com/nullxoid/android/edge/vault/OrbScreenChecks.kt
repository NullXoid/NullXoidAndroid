package com.nullxoid.android.edge.vault

import android.content.res.Configuration
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentDialog
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.test.platform.app.InstrumentationRegistry
import com.nullxoid.android.edge.*
import com.nullxoid.android.edge.memory.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/**
 * Exercise the production navigation, composer and turn pipeline in a short window.
 * The backend and window are test-only. No test hook or model bypass ships in Edge.
 */
internal fun checkControlledTurns(activity: EdgeActivity, vault: VaultController, screen: RenderedVault) {
    check(activity.packageName == "com.nullxoid.android.edge.testbuild" && vault.unlocked.value)
    val instrument = InstrumentationRegistry.getInstrumentation()
    val worker = Executors.newSingleThreadExecutor()
    val timer = Executors.newSingleThreadScheduledExecutor()
    val outputs = LinkedBlockingQueue<InferenceSession.Output>()
    val cancellations = AtomicInteger()
    val start = CountDownLatch(1)
    val status = MutableStateFlow<InferenceSession.View?>(null)
    val session = InferenceSession({
        check(start.await(30, TimeUnit.SECONDS))
        object : InferenceSession.Engine {
            override fun newTurn() = object : InferenceSession.Turn {
                override fun start(prompt: String, output: InferenceSession.Output) {
                    outputs.add(output)
                    output.text("Synthetic local turn")
                }
                override fun cancel() { cancellations.incrementAndGet() }
                override fun close() = Unit
            }
            override fun close() = Unit
        }
    }, worker, timer, 10000L) { status.value = it }
    status.value = session.view()
    val chat = PrivateChat(vault, session)
    var activeDialog: ComponentDialog? = null
    val compactConfig = Configuration(activity.resources.configuration).apply {
        screenWidthDp = 320
        screenHeightDp = 360
    }
    try {
        instrument.runOnMainSync {
            val dialog = ComponentDialog(activity, android.R.style.Theme_Material_NoActionBar)
            activeDialog = dialog
            val window = checkNotNull(dialog.window)
            window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            dialog.setContentView(ComposeView(dialog.context).apply {
                setContent {
                    val view by status.collectAsState()
                    val state = checkNotNull(view)
                    val protection by vault.state.collectAsState()
                    val open = protection.phase == VaultPhase.OPEN
                    val prefs = protection.preferences
                    CompositionLocalProvider(LocalConfiguration provides compactConfig) {
                        JournalTheme(prefs) {
                            NavigationFeedback(protection.epoch, open, prefs) { flash ->
                                EdgeNavigation(rememberPagerState(initialPage = 1) { 2 }, null, {}, {},
                                    androidx.compose.runtime.remember { com.nullxoid.android.edge.EdgeVisits() }, protection.epoch, open, vault::lock,
                                    orbState(open, state.phase, state.stopped, false), flash) { page ->
                                    if (open && page == EdgePage.DISCUSS) {
                                        PrivateChatPanel(chat, vault, state.phase, {}, {}, {})
                                    }
                                }
                            }
                        }
                    }
                }
            })
            dialog.show()
            val scale = activity.resources.displayMetrics.density
            window.setLayout((320 * scale).roundToInt(), (360 * scale).roundToInt())
        }
        fun label(value: String) = screen.orbLabel() == value && screen.visible(value)
        await("browse compact composer") {
            screen.taggedBounds("dock") == null && label("No model loaded") &&
                screen.fieldBounds("Message") != null && chat.state.value.draftSaved
        }
        val original = checkNotNull(chat.state.value.page).id
        instrument.runOnMainSync { chat.newChat() }
        await("browse separate synthetic chat") { chat.state.value.page?.id?.let { it != original } == true }
        session.select(File(activity.cacheDir, "controlled-orb-test"))
        await("browse loading ring") { label("Loading model") }
        start.countDown()
        await("browse ready ring") { label("Model ready") }
        fun send(message: String): InferenceSession.Output {
            await("browse type controlled turn") { screen.typeInto("Message", message) }
            await("browse send controlled turn") { chat.state.value.draftSaved && screen.click("Send") }
            val out = checkNotNull(outputs.poll(10, TimeUnit.SECONDS))
            await("browse local work and stop") {
                label("Working locally") && screen.visible("Stop") && screen.visible("Lock vault")
            }
            return out
        }
        // Seed an approved fact in another chat, then send through the real controller.
        val prepared = CountDownLatch(1)
        instrument.runOnMainSync {
            vault.withUnlockedStore({ db ->
                db.changeMemory(db.memorySnapshot(),MemoryChange.Switch(true)) { it() }
                val fact=Proposal("project_code","SEAGLASS-4",MemorySource.Manual,MemoryScope.AllChats)
                db.changeMemory(db.memorySnapshot(),MemoryChange.Save(fact,Category.PROJECTS,
                    Approval.SAVE_ACROSS_CHATS,null)) { it() }
            }) { ok -> if(ok) prepared.countDown() }
        }
        check(prepared.await(10,TimeUnit.SECONDS))
        val initialChat=checkNotNull(chat.state.value.page).id
        instrument.runOnMainSync { chat.newChat() }
        await("memory available in another chat") {
            chat.state.value.page?.let { it.id!=initialChat && it.memoryEnabled }==true
        }
        instrument.runOnMainSync { chat.edit("What is my project code?") }
        await("memory question saved") { chat.state.value.draftSaved }
        instrument.runOnMainSync { chat.send() }
        await("memory linked in Discuss") {
            chat.state.value.page?.messages?.lastOrNull()?.let {
                it.body=="SEAGLASS-4" && it.memoryTopic=="project_code" && it.sources.isEmpty()
            }==true && chat.state.value.phase==ChatPhase.IDLE
        }
        check(outputs.isEmpty())
        val removed = CountDownLatch(1)
        instrument.runOnMainSync {
            chat.hide()
            vault.withUnlockedStore({ db ->
                val view=db.memorySnapshot()
                db.changeMemory(view,MemoryChange.Forget(view.heads.single().revision)) { it() }
                db.changeMemory(db.memorySnapshot(),MemoryChange.Switch(false)) { it() }
            }) { ok -> if(ok) { chat.hide(); chat.show(); removed.countDown() } }
        }
        check(removed.await(10,TimeUnit.SECONDS))
        await("memory reply gone on reopening") {
            chat.state.value.page?.let { !it.memoryEnabled && it.messages.none { m -> m.memoryTopic!=null } }==true &&
                chat.state.value.draftSaved && screen.fieldBounds("Message")!=null
        }
        val first = send("Synthetic stop test")
        await("browse stop controlled turn") { screen.click("Stop") }
        await("browse stopping ring") { label("Stopping") && cancellations.get() == 1 }
        first.ended(false)
        await("browse stopped ring") { label("Stopped") && chat.state.value.phase == ChatPhase.IDLE }
        val second = send("Synthetic lock test")
        await("browse lock controlled turn") { screen.click("Lock vault") }
        await("browse closed ring during work") { !vault.unlocked.value && label("Vault locked") }
        // The session is deliberately left alive until after the late callback.
        // This isolates the locked UI and vault fence from the separate native Stop test.
        second.text("Late synthetic output")
        second.ended(false)
        await("browse late output redaction") {
            session.view().phase == InferenceSession.Phase.READY && label("Vault locked") &&
                screen.excludes("Late synthetic output", "Synthetic local turn", "Working locally", "Model ready")
        }
        instrument.sendStatus(2, Bundle().apply { putString("EDGE_BROWSE_METRIC", "compact_turn_lock=1") })
    } finally {
        start.countDown()
        instrument.runOnMainSync { chat.hide(); activeDialog?.dismiss() }
        session.select(null)
        worker.shutdown()
        worker.awaitTermination(10, TimeUnit.SECONDS)
        timer.shutdownNow()
    }
}
