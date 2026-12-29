package com.nullxoid.android.edge.vault

import com.nullxoid.android.edge.memory.*
import com.nullxoid.android.edge.organize.*
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Instrumentation
import android.app.KeyguardManager
import android.app.UiAutomation
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.TextView
import android.widget.EditText
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import com.nullxoid.android.edge.EdgeActivity
import com.nullxoid.android.edge.EdgeApplication
import java.io.File
import kotlinx.coroutines.*
import kotlin.math.roundToInt
import java.nio.CharBuffer
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** Execute a short read on the real serial worker, from the instrumentation thread. */
internal fun <T> screenRead(controller: VaultController, read: (VaultStore) -> T): T {
    val result = AtomicReference<T>()
    val done = CountDownLatch(1)
    val success = java.util.concurrent.atomic.AtomicBoolean()
    InstrumentationRegistry.getInstrumentation().runOnMainSync {
        controller.withUnlockedStore({ result.set(read(it)) }) { success.set(it); done.countDown() }
    }
    check(done.await(20, TimeUnit.SECONDS) && success.get())
    return result.get()
}

/** Present on M3. The same instrumentation helper can run the original M2 app and its journal. */
internal class ScreenChatProbe(val empty: () -> Boolean, val ready: () -> Boolean,
                               val draft: String, val saved: () -> Boolean, val seed:(VaultStore)->Unit,
                               val refresh:()->Unit, val verifyOrganization:()->Unit, val capture:(EdgeActivity,String)->Unit)

/** Exercise the real activity lifecycle, controller and Android credential UI on an English test AVD. */
internal fun verifyPromptAndLock(context: Context, credential: File, entry: String, draft: String, chat: ScreenChatProbe? = null, fieldOnly: Boolean = false, continuity: Boolean = false, climb:Boolean=false, navigation:Boolean=false) {
    val instrument = InstrumentationRegistry.getInstrumentation()
    val ui = instrument.uiAutomation
    ui.serviceInfo = requireNotNull(ui.serviceInfo).apply {
        flags = flags or AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
            AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
            AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
    }
    val pin = credential.readBytes()
    check(credential.delete() && pin.size == 8 && pin.all { it.toInt() in 48..57 })
    val guard = requireNotNull(context.getSystemService(KeyguardManager::class.java))
    check(guard.isDeviceSecure && !guard.isDeviceLocked)
    val intent = Intent(context, EdgeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val activity = instrument.startActivitySync(intent) as EdgeActivity
    val edge = activity.application as EdgeApplication
    val controller = edge.vault
    val rendered = RenderedVault(instrument)
    val prompt = NativeCredential(ui, guard)
    val entered = CountDownLatch(1)
    val finishWork = CountDownLatch(1)
    val result = AtomicReference<Boolean?>()
    try {
        check((activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0)
        await("new vault screen") { controller.state.value.phase == VaultPhase.NEW }
        fun unlock(create: Boolean) {
            val caption = if (create) "Set up vault" else "Unlock vault"
            // Wait for the app window to settle after launch or dismissal of a modal.
            // Dispatch the action once, then wait exclusively for the system prompt.
            await(caption) { activity.hasWindowFocus() && !controller.state.value.busy && rendered.click(caption) }
            val title=if (create) "Set up NullXoid vault" else "Unlock NullXoid vault"
            if(climb)await("visible $caption prompt"){prompt.shows(title)}
            prompt.enter(title, pin)
            // OPEN can precede the Compose frame that replaces the locked dock. Never click
            // the old Screens action while waiting for the unlocked controls to appear.
            await("visible unlocked vault") {
                controller.unlocked.value && controller.state.value.phase == VaultPhase.OPEN &&
                    activity.hasWindowFocus() && (create || chat == null || rendered.visible("Lock vault"))
            }
        }
        if (climb) {
            await("setup directions") { activity.hasWindowFocus() && rendered.visible("Android prompt") }
            instrument.runOnMainSync {
                controller.unlock(activity,true)
                check(controller.state.value.prompt==VaultPrompt.SETUP && controller.state.value.busy)
            }
            // Cancel only once Android owns the focused prompt. A cancel on the launch frame
            // races SystemUI creating the window and can leave a stale credential surface.
            fun setupPrompt()=prompt.shows(VaultPrompt.SETUP.title)
            await("visible setup confirmation") { setupPrompt() }
            ui.waitForIdle(350,1800)
            key(ui,KeyEvent.KEYCODE_BACK)
            SystemClock.sleep(900)
            if(setupPrompt())key(ui,KeyEvent.KEYCODE_BACK)
            await("canceled confirmation") {
                activity.hasWindowFocus() && !controller.unlocked.value && controller.state.value.prompt==null &&
                    controller.state.value.phase==VaultPhase.NEW && rendered.visible("Set up vault")
            }
        }
        unlock(create = true)
        if (chat != null) check(chat.empty())
        instrument.runOnMainSync { controller.continueWithoutBackup() }
        await("encrypted recovery acknowledgement") {
            controller.state.value.step == BackupStep.NONE && !controller.state.value.busy
        }
        await("first screen is Calendar") { rendered.pane("Calendar")!=null && rendered.visible("Routines") }
        if(climb){
            val today=java.time.LocalDate.now()
            val habit=Habit("Late-night scrolling",HabitGoal.STOP,listOf(
                HabitAction("I resisted",outcome=Outcome.WIN),HabitAction("I caught myself",outcome=Outcome.HOLD),
                HabitAction("I slipped",outcome=Outcome.RESET)))
            val series=ClimbTarget(habit.id,habit.goal)
            val excerpt="The tram marker is MARBLE672."
            val quote="$excerpt The museum marker is RIVER981."
            screenRead(controller){db->
                db.updateCalendar({c->
                    c.saveHabit(habit)
                    for(i in 1..48)c.tap(habit.actions[if(i==18)2 else 0].id,today.minusDays(49L-i),id="x"+i)
                }){it()}
                val view=db.climb(android.os.CancellationSignal()){read(series.copy(tap="x7"))}
                db.updateCalendar({it.climb.saveNote(view,quote,true)}){it()}
            }
            instrument.runOnMainSync {
                controller.setTimeout(300)
                controller.calendarWrite("Ready") {}
            }
            fun tap(name:String)=await("climb tap "+name){rendered.click(name) || run{rendered.scrollSettings();false}}
            fun capture(name:String){
                ui.waitForIdle(300,1500)
                SystemClock.sleep(800)
                captureSyntheticScreen(activity,name)
            }
            await("climb seed"){!controller.state.value.busy && rendered.click("Habits")}
            tap("The Climb")
            await("day 30"){rendered.visible("Day 30") && rendered.exactLabel("47")}
            capture("climb")
            instrument.runOnMainSync { controller.offerReturn=true; controller.background() }
            await("no climb while hidden") { rendered.excludes(habit.title,quote) && !controller.unlocked.value }
            instrument.runOnMainSync { controller.foreground() }
            await("climb offers only Habits") { rendered.visible("Continue to Habits") && rendered.excludes(habit.title,quote) }
            tap("Continue to Habits")
            await("no detail reopened") { rendered.visible("New habit") && rendered.excludes("Day 30",quote) }
            tap("The Climb")
            await("climb reopened by owner") { rendered.visible("Day 30") }
            tap("I slipped")
            await("recovery"){rendered.visible(quote)}
            capture("recovery")
            tap("Open note")
            await("saved note"){rendered.visible("Edit reflection")}
            capture("reflection")
            fun ask(topic:String,answer:String,captureName:String) {
                tap("Ask once")
                await("no inference"){rendered.visible("Load a model")}
                await("reviewed text"){rendered.typeInto("Exact excerpt",excerpt)}
                await("exact question"){rendered.typeInto("Your question","What is the $topic marker? If missing answer UNKNOWN.")}
                SystemClock.sleep(400)
                if(rendered.keyboardVisible())key(ui,KeyEvent.KEYCODE_BACK)
                await("hidden keyboard"){!rendered.keyboardVisible()}
                tap("Review question")
                await("review excludes unselected text"){rendered.visible("Check the exact") && rendered.excludes("RIVER981")}
                tap("Check excerpt")
                await("checked fact"){rendered.exactLabel(answer) && rendered.excludes("RIVER981")}
                if(answer=="UNKNOWN") check(rendered.excludes("MARBLE672"))
                capture(captureName)
                tap("Close answer")
                await("return from question"){rendered.visible("Edit reflection") && rendered.excludes("UNKNOWN")}
            }
            ask("museum","UNKNOWN","ask-missing")
            ask("tram","MARBLE672","ask-found")
            await("return to reflection"){rendered.visible("Edit reflection")}
            tap("Close")
            await("back to climb"){rendered.visible(quote)}
            tap("Stop showing this")
            await("opt out"){rendered.visible("Reflection kept private.") && rendered.excludes(quote)}
            tap("Close")
            await("habits restored"){rendered.visible("Habits")}
            tap("Lock vault")
            await("no private climb"){rendered.lockPanel(entry,draft) && rendered.excludes(quote,habit.title,"MARBLE672","RIVER981") &&
                rendered.visible("Android prompt")}
            capture("unlock")
            unlock(false)
            await("calendar after climb"){rendered.visible("Routines") && rendered.excludes(quote,habit.title)}
            return
        }
        if(continuity || navigation) {
            val day=java.time.LocalDate.now()
            val tomorrow=day.plusDays(1)
            val proof=PlanItem(day,"Print the proof","Keep the margin",start=600,end=645)
            val zone=java.time.ZoneId.systemDefault()
            screenRead(controller) { db ->
                listOf("First sketch","Mixed my own ink","My first bookplate").forEachIndexed { i,title ->
                    val source=db.commitEntry(null,"Fictional studio journal $i",title)
                    val date=day.withDayOfMonth(4+8*i).atStartOfDay(zone).toInstant().toEpochMilli()
                    db.journalWrite { it.star(source,title,date,"A private studio milestone.") }
                }
            }
            instrument.runOnMainSync {
                controller.setTimeout(300)
                controller.calendarWrite("Ready") { db ->
                    db.save(proof)
                    db.save(PlanItem(day,"Pick up envelopes",task=true,end=1050))
                    db.save(PlanItem(day,"Sort the prints",task=true,done=true))
                    db.save(PlanItem(tomorrow,"Mix the ink",start=630,end=660))
                }
            }
            fun tap(name: String)=await("continuity tap $name") {
                rendered.click(name) || run { rendered.scrollSettings(); false }
            }
            fun capture(name: String) {
                ui.waitForIdle(300,1500)
                SystemClock.sleep(320)
                captureSyntheticScreen(activity,name)
            }
            if(navigation) {
                check(!controller.offerReturn)
                await("new calendar root") { rendered.selected("Calendar") && !rendered.visible("Back") &&
                    !controller.state.value.busy && rendered.visible("Review day") }
                capture("calendar")
                rendered.dock("Discuss")
                rendered.dock("Calendar")
                await("pager does not own calendar") { !rendered.visible("Back") }
                rendered.dock("Journal")
                await("journal appears") { rendered.visible("New entry") }
                capture("journal")
                // The 48 dp fast-scroll lane intentionally owns contact there. Start inside the list.
                swipe(ui,requireNotNull(rendered.taggedBounds("journal-list")),.92f,.58f,.06f,.58f,shortDrag=true)
                await("one settled swipe to Discuss") { rendered.selected("Discuss") && rendered.fieldBounds("Message")!=null }
                ui.waitForIdle(300,1500)
                swipe(ui,requireNotNull(rendered.pane("Discuss")),.12f,.58f,.86f,.58f,shortDrag=true)
                await("one settled swipe to Journal") { rendered.selected("Journal") && rendered.visible("New entry") }
                rendered.openChooser()
                await("one linear chooser") { rendered.taggedBounds("linear-menu")!=null }
                capture("menu")
                rendered.pick("Search")
            } else await("continuity seed") { !controller.state.value.busy && rendered.click("Search vault") }
            await("search exact plan") { rendered.typeInto("Search your vault","proof") }
            await("found proof") { rendered.visible(proof.title) }
            rendered.submitSearch()
            await("keyboard hidden") { !rendered.keyboardVisible() }
            tap(proof.title)
            tap("Open day")
            await("deep link opens exact row") { rendered.visible("Keep the margin") }
            tap("Back")
            await("Back reached search pane") { rendered.pane("Search")!=null }
            await("query restored") { rendered.fieldShows("proof") }
            await("return to original search") { rendered.fieldShows("proof") && rendered.visible(proof.title) }
            tap("Back")
            if(navigation) {
                await("actual search caller") { rendered.selected("Journal") && rendered.visible("New entry") }
                key(ui,KeyEvent.KEYCODE_BACK)
                await("system back to root") { rendered.selected("Calendar") && !rendered.visible("Back") }
                rendered.choose("Settings")
                tap("Offer to return after unlock")
                await("preference enabled") { controller.offerReturn }
                capture("return-settings")
                rendered.dock("Calendar")
                tap("Habits")
                fun habits() {
                    await("fresh Habits") { rendered.selected("Calendar") && rendered.visible("New habit") }
                    ui.waitForIdle(350,1500)
                }
                habits()
                // Exercise the same revocation path as ACTION_SCREEN_OFF without changing device power.
                instrument.runOnMainSync { controller.screenOff() }
                await("neutral lock gate") { rendered.lockPanel(entry,draft) && rendered.taggedBounds("dock")==null &&
                    rendered.excludes("Habits",proof.title,"New habit","Journal","Welcome back") }
                capture("unlock")
                tap("Settings")
                await("locked model management") { rendered.pane("Settings")!=null &&
                    rendered.taggedBounds("dock")==null && rendered.excludes("New habit",proof.title) }
                tap("Back")
                await("locked settings returns to gate") { rendered.pane("Vault")!=null && rendered.lockPanel(entry,draft) }
                unlock(false)
                await("safe offer before private content") { rendered.visible("Continue to Habits") &&
                    rendered.taggedBounds("dock")==null && rendered.excludes(proof.title,"New habit","Keep the margin") }
                capture("return-habits")
                tap("Continue to Habits")
                habits()
                check(controller.state.value.offer==null)
                tap("Lock vault")
                await("explicit lock") { rendered.lockPanel(entry,draft) }
                unlock(false)
                await("manual lock clears shortcut") { rendered.selected("Calendar") && rendered.visible("Review day") &&
                    rendered.excludes("Continue to Habits","New habit") }
                rendered.dock("Journal")
                await("journal before grace") { rendered.visible("New entry") }
                fun interrupt() {
                    ui.waitForIdle(350,1500)
                    instrument.runOnMainSync { controller.background() }
                    await("private shell disposed") { !controller.unlocked.value && rendered.taggedBounds("dock")==null }
                    instrument.runOnMainSync { controller.foreground() }
                }
                interrupt()
                await("grace still needs a choice") { rendered.visible("Continue to Journal") }
                capture("return-journal")
                key(ui,KeyEvent.KEYCODE_BACK)
                await("decline by Back") { rendered.selected("Calendar") && rendered.visible("Review day") }
                rendered.dock("Journal")
                await("journal before second interruption") { rendered.visible("New entry") }
                interrupt()
                await("second offer") { rendered.visible("Continue to Journal") }
                interrupt()
                await("interrupted choice cannot return") { rendered.selected("Calendar") && rendered.visible("Review day") }
                tap("Search vault")
                await("search before hide") { rendered.typeInto("Search your vault","proof") }
                await("result before hide") { rendered.visible(proof.title) }
                interrupt()
                await("search is never offered") { rendered.selected("Calendar") && !rendered.fieldShows("proof") }
                tap("Habits")
                habits()
                controller.app.getSharedPreferences("appearance",0).edit().putBoolean("coverCalendar",true).apply()
                interrupt()
                await("cover invalidated the shortcut") { rendered.visible("Show calendar") &&
                    rendered.excludes("Continue to Habits","New habit",proof.title,"Review day") }
                instrument.runOnMainSync { controller.offerReturn=false }
                return
            }
            await("return to calendar") { rendered.pane("Calendar")!=null }
            tap("Review day")
            await("open and done counts") { rendered.visible("2 open · 1 completed") }
            capture("day-review")
            tap("Move")
            await("preview overlap") { rendered.visible("Overlaps other plans by 15 min") }
            capture("move-preview")
            tap("Review move")
            await("overlap confirmation required") { rendered.visible("Keep this overlap") }
            check(!rendered.click("Move activity"))
            tap("Edit move")
            val time=if(android.text.format.DateFormat.is24HourFormat(activity)) "11:00 – 11:45" else "11:00 AM – 11:45 AM"
            tap("Use "+time+" · 45 min")
            await("move cleared") { rendered.visible("No timed overlap.") }
            tap("Review move")
            await("move summary") { rendered.visible("Only this activity moves") }
            capture("move-review")
            tap("Move activity")
            tap("View destination day")
            await("destination loaded") { activity.hasWindowFocus() && rendered.pane("Calendar")!=null }
            ui.waitForIdle(500,1600)
            capture("moved")
            await("moved plan visible") { rendered.visible(proof.title) && rendered.visible("Keep the margin") }
            check(screenRead(controller) { db ->
                val signal=android.os.CancellationSignal()
                db.agenda(day,signal).items.none { it.id==proof.id } &&
                    db.agenda(tomorrow,signal).items.single { it.id==proof.id }==
                    proof.copy(revision=2,day=tomorrow,start=660,end=705)
            })
            tap("Journal")
            tap("Personal Universe")
            await("milestone sky") { rendered.visible("3 milestones") && rendered.visible("My first bookplate") }
            capture("universe")
            tap("View milestone")
            await("milestone details") { rendered.visible("A private studio milestone.") }
            capture("universe-detail")
            tap("Open journal entry")
            await("source opened") { rendered.fieldShows("Fictional studio journal 2") }
            tap("Back to milestone")
            await("return to milestone") { rendered.visible("A private studio milestone.") }
            tap("Back to Universe")
            await("return to selection") { rendered.visible("View milestone") && rendered.visible("My first bookplate") }
            tap("Lock vault")
            await("private history cleared") { rendered.lockPanel(entry,draft) && rendered.excludes("My first bookplate","Personal Universe") }
            unlock(false)
            await("fresh calendar") { rendered.pane("Calendar")!=null && rendered.visible("Routines") }
            tap("Journal")
            await("sky cleared after lock") { rendered.visible("New entry") && !rendered.visible("View milestone") }
            return
        }
        if(fieldOnly) {
            val task=PlanItem(java.time.LocalDate.now(),"Keep me open",task=true)
            val active=SessionTimer("test-clock","Practice",task.day,null,task.taskRef(),null,120000,
                SystemClock.elapsedRealtime(),System.currentTimeMillis(),boot=android.provider.Settings.Global.getInt(context.contentResolver,android.provider.Settings.Global.BOOT_COUNT,-1))
            instrument.runOnMainSync {
                controller.calendarWrite("Ready") { db -> db.save(task);db.setTimer(active,true) }
            }
            await("routine timer tab") { rendered.click("Routines") }
            await("pause active timer") { rendered.click("Pause") }
            await("paused timer shows resume and finish") { rendered.visible("Resume") && rendered.click("Finish") }
            await("finish from pause enters review") { rendered.visible("Review session") && rendered.click("Cancel") }
            await("resume after cancelled review") { rendered.click("Resume") }
            // Substring matching "Pause" also accepts "Paused" on the previous frame.
            // Require both the committed running timer and its actual button before Finish.
            await("resumed timer persisted") {
                !controller.state.value.busy && rendered.exactLabel("Pause") &&
                    screenRead(controller) { it.currentTimer()?.running == true }
            }
            await("finish while running") { rendered.exactLabel("Pause") && rendered.click("Finish") }
            await("running timer stopped for review") {
                !controller.state.value.busy && rendered.visible("Review session") &&
                    screenRead(controller) { it.currentTimer()?.running == false }
            }
            await("save session") { rendered.click("Save session") }
            await("exactly one log and task still open") {
                !controller.state.value.busy && screenRead(controller) { store ->
                    val agenda=store.agenda(task.day,android.os.CancellationSignal())
                    store.currentTimer()==null && agenda.activities.singleOrNull()?.minutes==2 &&
                        !agenda.tasks.single().done && agenda.totals[task.id]?.minutes==2
                }
            }
            // The database commit precedes the detail sheet. Do not race its first frame.
            await("saved session detail") {
                rendered.visible("Session details") && rendered.visible("Logged · 2 min")
            }
            await("dismiss saved session") { rendered.click("Close") }
            // A real search result must lead to the writer, with no draft or generated turn added.
            val marker="Check the fit of the cedar shelf."
            val thread=screenRead(controller) { db ->
                val workshop=db.commitEntry(null,"The cedar boards are ready for the next coat of oil.","Workshop notes")
                fun keep(src:Source): PlanSource {
                    fun view()=db.readOrganization(src,OutputMode.PLAN)
                    val cards=ReviewPlan.excerpts(view().input)
                    db.changeOrganization(view(),Change.Stage(cards,cards.size)) { it() }
                    db.changeOrganization(view(),Change.Decide(cards.map { it.number }.toSet(),Choice.KEEP)) { it() }
                    db.changeOrganization(view(),Change.Accept) { it() }
                    val saved=view()
                    return PlanSource.kept(saved,saved.saved!!.cards.first())
                }
                val signal=android.os.CancellationSignal()
                val link=Planning(1,keep(Source.Entry(workshop,1)))
                val scheduled=db.readPlanning(signal) {
                    link.preview(it,PlanFields(task.day.plusDays(2),"Oil the boards","",true,-1,960,link=true))
                }
                db.confirmPlan(link,scheduled,false,signal) { it() }
                db.updateCalendar({it.save(PlanItem(task.day.plusDays(1),"Meet Alex",start=630,end=660))}) { it() }
                db.updateCalendar({ it.save(PlanItem(task.day.minusDays(1),"Pick up cedar boards",task=true)) }) { it() }
                val id=db.chatPage().id
                db.chatDraft(id,marker){it()}
                val sequence=db.sendChatDraft(id,marker){it()}
                db.saveChatAnswer(id,"Fictional response"){it()}
                keep(Source.Chat(id,listOf(sequence)))
                db.changeMemory(db.memorySnapshot(),MemoryChange.Switch(true)) {it()}
                db.changeMemory(db.memorySnapshot(WriterRef(id,sequence)),MemoryChange.Save(
                    Proposal("work_block","45 minutes",MemorySource.Writer(id,sequence),MemoryScope.Chat(id)),
                    Category.PREFERENCES,Approval.SAVE_IN_THIS_CHAT,null)) {it()}
                db.chatDraft(id,"Leave this draft"){it()}
                db.newChat()
                id
            }
            fun tapPlan(label: String) = await("plan control $label") {
                rendered.click(label) || run { rendered.scrollSettings(); false }
            }
            await("return to activity") { activity.hasWindowFocus() }
            await("direct vault search") { rendered.click("Search vault") }
            await("clearable query") { rendered.typeInto("Search your vault","cypress") }
            await("clear from search field") { rendered.click("Clear search") }
            await("vault search") { rendered.typeInto("Search your vault","cedar") }
            await("first search results") { rendered.visible("Workshop notes") }
            rendered.submitSearch()
            await("cross-section results") { !rendered.keyboardVisible() && rendered.visible(marker) }
            ui.waitForIdle(180,1200)
            captureSyntheticScreen(activity,"search")
            await("message preview") { rendered.click(marker) }
            await("message opens in Discuss") { rendered.click("Open in Discuss") }
            await("focus writer") { rendered.visible("Search match") && rendered.click("Message actions") }
            await("writer tray") { rendered.visible("Plan this") && rendered.visible("Remember") }
            ui.waitForIdle(250,1200)
            captureSyntheticScreen(activity,"match")
            tapPlan("Plan this")
            await("title choice") { rendered.click("Use original as title") }
            tapPlan("Tomorrow")
            tapPlan("Start · Set time")
            await("proposal start") { rendered.chooseTime(10,0) }
            tapPlan("End · Set time")
            await("proposal end") { rendered.chooseTime(10,45) }
            tapPlan("Link to original")
            tapPlan("Review private plan")
            await("overlap review") { rendered.visible("Overlaps other plans by 15 min") }
            ui.waitForIdle(300,1500)
            captureSyntheticScreen(activity,"conflict")
            check(!rendered.click("Save private activity"))
            val nextSlot=if(android.text.format.DateFormat.is24HourFormat(activity)) "11:00 – 11:45" else "11:00 AM – 11:45 AM"
            tapPlan("Try "+nextSlot+" · 45 min")
            tapPlan("Review private plan")
            await("rescheduled proposal") { rendered.visible("No overlap found.") && rendered.visible("Linked to original") }
            tapPlan("Edit plan")
            tapPlan("Review private plan")
            await("plan review") { rendered.visible("Save private activity") || run { rendered.scrollSettings(); false } }
            ui.waitForIdle(250,1200)
            captureSyntheticScreen(activity,"review")
            tapPlan("Save private activity")
            await("plan committed") { rendered.visible("Saved in Calendar") && rendered.click("View in Calendar") }
            await("calendar after planning") { rendered.pane("Calendar")!=null && activity.hasWindowFocus() }
            await("timeline shows appointment") { rendered.visible("Timeline") && rendered.visible("Meet Alex") || run { rendered.scrollSettings(); false } }
            ui.waitForIdle(250,1200)
            captureSyntheticScreen(activity,"timeline")
            tapPlan(marker)
            tapPlan("Connections")
            await("connection cards loaded") { rendered.visible("Kept thought") && rendered.visible("Memory · ") }
            ui.waitForIdle(300,1500)
            captureSyntheticScreen(activity,"connections")
            tapPlan("Close")
            tapPlan("Ask once in Discuss")
            tapPlan("When is it scheduled?")
            tapPlan("Use once")
            tapPlan("Done")
            val tomorrow = task.day.plusDays(1)
            check(screenRead(controller) { db ->
                val page=db.chatPage()
                db.agenda(tomorrow,android.os.CancellationSignal()).activities.single { it.title==marker }.start==660 &&
                    page.id==thread && page.total==2 && page.draft=="Leave this draft"
            })
            await("open journal from Calendar") { rendered.click("Journal") }
            await("journal link source") { rendered.click("Workshop notes") }
            tapPlan("Entry connections")
            await("linked journal cards") { rendered.visible("Kept thought") && rendered.visible("Oil the boards") }
            ui.waitForIdle(300,1500)
            captureSyntheticScreen(activity,"journal-links")
            tapPlan("Close")
            tapPlan("Journal home")
            await("new journal entry") { rendered.click("New entry") }
            await("voice entry control") { rendered.click("Voice note") }
            await("voice sheet before permission") { rendered.visible("Allow microphone") }
            check(context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO)!=android.content.pm.PackageManager.PERMISSION_GRANTED)
            await("close voice sheet") { rendered.click("Close") }
            instrument.runOnMainSync { controller.draft(null,draft) }
            await("draft stored") { controller.state.value.draftSaved && controller.state.value.draft.body==draft }
            await("lock while editing") { rendered.click("Lock vault") }
            await("draft redacted") { rendered.lockPanel(entry,draft) }
            await("lock gate replaces navigation") { rendered.taggedBounds("dock")==null &&
                rendered.pane("Vault")!=null && rendered.lockPanel(entry,draft) }
            unlock(false)
            await("calendar after unlock") {
                rendered.pane("Calendar")!=null && rendered.visible("Routines") && rendered.excludes(draft,entry)
            }
            check(controller.state.value.draft.body==draft)
            await("journal after unlock") { rendered.click("Journal") }
            await("draft requires explicit resume") { rendered.visible("Resume draft") && rendered.fieldBounds("Your words")==null }
            return
        }
        if (chat != null) {
            instrument.runOnMainSync { controller.setTimeout(300) }
            // Exercise both confirmation paths while the disposable vault has one chat.
            rendered.choose("Discuss")
            await("initial conversation", chat.ready)
            val original = screenRead(controller) { it.chatPage() }
            fun askDelete() {
                await("conversation picker") { rendered.click("Chat ${original.number} ▾") }
                await("delete conversation option") { rendered.click("Delete conversation") }
                await("numbered confirmation") { rendered.visible("Delete Chat ${original.number}?") }
            }
            askDelete()
            await("cancel deletion") { rendered.click("Keep chat") }
            await("cancel closes dialog") { !rendered.visible("Keep chat") }
            check(screenRead(controller) { it.chatPage() } == original)
            askDelete()
            await("confirm deletion") { rendered.click("Delete chat") }
            await("fresh chat after deletion") {
                chat.ready() && !controller.state.value.busy && screenRead(controller) {
                    val fresh = it.chatPage()
                    fresh.id != original.id && fresh.total == 0 && fresh.draft.isEmpty()
                }
            }
            rendered.choose("Journal")
            val seeded = AtomicReference<Boolean?>()
            instrument.runOnMainSync {
                controller.withUnlockedStore({ db ->
                    chat.seed(db)
                }, seeded::set)
            }
            await("scroll fixtures saved") { seeded.get() == true }
            val start = SystemClock.elapsedRealtime()
            // The fixture inserts messages directly on the vault worker. Release the
            // empty page opened by the deletion check before reading that transcript.
            instrument.runOnMainSync {
                edge.chat.hide()
                chat.refresh()
            }
            await("sample journal rendered") { rendered.visible("A bridge for the garden") }
            val firstDraw = SystemClock.elapsedRealtime() - start
            instrument.sendStatus(2, Bundle().apply { putString("EDGE_BROWSE_METRIC", "first_visible_ms=$firstDraw") })
            chat.verifyOrganization()
            checkVisualScreens(ui, rendered, activity, chat, controller)
            checkNavigation(ui, rendered)
            checkBrowsing(ui, rendered, activity, chat, controller)
            checkMilestone(ui, rendered, activity, chat, controller)
            await("browse locked during feedback") {
                !controller.unlocked.value && rendered.orbLabel() == "Vault locked" &&
                    rendered.lockPanel(entry, draft) && rendered.excludes("Milestone saved", "Along the river")
            }
            unlock(create = false)
            rendered.choose("Journal")
            await("browse no replay after unlock") { rendered.orbLabel() == "No model loaded" && rendered.rail() != null }
            checkUtilityDock(ui, rendered, afterUnlock = true)
        }
        instrument.runOnMainSync {
            controller.setTimeout(0)
            controller.draft(null, entry)
            controller.commitEntry()
        }
        await("encrypted entry in the visible journal") {
            !controller.state.value.busy && screenRead(controller) { db ->
                db.browse(android.os.CancellationSignal()) { it.count(BrowseQuery(search = entry)) == 1 }
            }
        }
        if (chat != null) {
            val total = screenRead(controller) { db -> db.browse(android.os.CancellationSignal()) { it.count(BrowseQuery()) } }
            await("browse refreshed count after save") { rendered.visible("$total entries") && rendered.rail() != null }
            swipe(ui, requireNotNull(rendered.rail()), .5f, .15f, .5f, 0f)
        }
        await("the saved entry rendered in the activity") { rendered.visible(entry) }
        if (chat != null) {
            val noteBounds = requireNotNull(rendered.pane("Journal"))
            await("scrollable notes") { rendered.verticalRange().second > 0f }
            swipe(ui, noteBounds, .55f, .80f, .55f, .35f)
            await("vertical note scroll") { rendered.verticalRange().first > 0f && rendered.pane("Journal") != null }
            rendered.choose("Discuss")
            await("protected chat loaded", chat.ready)
            await("editable chat field") { rendered.typeInto("Message", chat.draft) }
            await("encrypted chat draft saved", chat.saved)
            rendered.openChooser()
            check(rendered.excludes(entry, chat.draft))
            rendered.pick("Journal")
            await("return to journal list") { rendered.visible("Journal") }
            repeat(3) {
                if (rendered.verticalRange().first > 0f) swipe(ui, noteBounds, .55f, .35f, .55f, .86f)
            }
            await("new entry action") { rendered.click("New entry") }
            await("journal draft editor") { rendered.fieldBounds("Your words") != null }
            rendered.choose("Search")
            await("off-page draft search") { rendered.typeInto("Search your vault", "Winter trail notebook") }
            await("off-page draft open") { rendered.click("Winter trail notebook") }
            await("off-page draft writes") { rendered.typeInto("Your words", draft) }
            await("off-page draft settled") { controller.state.value.draftSaved && controller.state.value.draft.id == "browse-fixture-0042" }
            rendered.choose("Discuss")
            await("chat draft retained on return") { rendered.fieldShows(chat.draft) }
            rendered.choose("Journal")
            await("note draft retained on return") { rendered.fieldShows(draft) }
            val selectedWord = rendered.wordPoint("Your words", draft.substringBefore('-'))
            swipe(ui, selectedWord, .5f, .5f, .5f, .5f, hold = true)
            await("browse protected selection before background") {
                rendered.selection("Your words").let { it.first >= 0 && it.second > it.first }
            }
        }
        instrument.runOnMainSync {
            if (chat == null) controller.draft(null, draft)
            controller.withUnlockedStore({
                entered.countDown()
                check(finishWork.await(30, TimeUnit.SECONDS))
            }, result::set)
        }
        check(entered.await(10, TimeUnit.SECONDS))
        val lateBrowse = java.util.concurrent.atomic.AtomicBoolean(false)
        val browseCancelled = java.util.concurrent.atomic.AtomicBoolean(false)
        instrument.runOnMainSync {
            CoroutineScope(Dispatchers.Main.immediate).launch {
                try { controller.readForScreen { db, signal -> db.browse(signal) { it.page(BrowseQuery(), 4500) } }; lateBrowse.set(true) }
                catch (_: CancellationException) { browseCancelled.set(true) }
            }
        }
        key(ui, KeyEvent.KEYCODE_HOME)
        await("real Activity.onStop") { controller.state.value.phase == VaultPhase.HIDDEN }
        fun hidden() = !controller.unlocked.value && controller.state.value.let {
            it.original == null && it.draft.body.isEmpty() && it.revealedKey.isEmpty()
        } && chat?.empty() != false
        // background() publishes HIDDEN and revokes the chat in the same main-thread call.
        // Sample once behind that callback, with the pending store operation still blocked.
        var redactedAtStop = false
        instrument.runOnMainSync { redactedAtStop = hidden() }
        check(redactedAtStop)
        finishWork.countDown()
        await("rejection of the late protected completion") { result.get() != null }
        await("cancelled browse after lock") { browseCancelled.get() }
        check(result.get() == false && !lateBrowse.get() && hidden())

        // Bring the existing task back from the launcher. No test call synthesizes foreground/lock.
        val component = context.packageName + "/" + EdgeActivity::class.java.name
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand("am start -W --activity-single-top -n $component"))
            .use { it.readBytes() }
        await("locked screen on return") { controller.state.value.phase == VaultPhase.LOCKED }
        check(hidden())
        await("rendered lock screen with private text removed") { rendered.lockPanel(entry, draft) }
        if (chat != null) {
            await("browse locked orb") {
                rendered.orbLabel() == "Vault locked" && rendered.rail() == null &&
                    rendered.excludes("Choose a screen", "Winter trail notebook", "Milestone saved", " entries")
            }
            chat.capture(activity, "locked")
        }
        unlock(create = false)
        check(controller.state.value.draft.body == draft)
        if (chat != null) check(controller.state.value.original?.id == "browse-fixture-0042" &&
            controller.state.value.draft.id == "browse-fixture-0042" && controller.state.value.dirty)
        if (chat != null) {
            checkDockRoute(ui, rendered, "Settings", "Discuss")
            checkDockRoute(ui, rendered, "Settings", "Journal")
            instrument.sendStatus(2, Bundle().apply { putString("EDGE_BROWSE_METRIC", "dock_routes_after_home=2") })
            rendered.choose("Discuss")
            await("protected chat draft restored") { chat.saved() && rendered.fieldShows(chat.draft) }
            rendered.openChooser()
            await("lock from screen picker") { rendered.click("Lock vault") }
            await("locked chat and dismissed picker") {
                controller.state.value.phase == VaultPhase.LOCKED && rendered.pane("Vault") != null &&
                    rendered.lockPanel(entry, draft) && rendered.excludes(chat.draft)
            }
            unlock(create = false)
        }

        if (chat != null) {
            rendered.choose("Search")
            val query = "Winter trail notebook"
            await("browse protected search before lock") { rendered.typeInto("Search your vault", query) }
            await("browse protected search result") { rendered.visible(query) }
            await("browse lock from search") { rendered.click("Lock vault") }
            await("browse search redaction") { hidden() && rendered.lockPanel(entry, draft) && rendered.excludes(query) }
            unlock(create = false)
            rendered.choose("Journal")
            await("browse months before lock") { rendered.rail() != null }
            swipe(ui, requireNotNull(rendered.rail()), .5f, .12f, .5f, .99f, hold = true) {
                await("browse historical month during drag") { rendered.visible("2018") }
                instrument.runOnMainSync { controller.lock() }
                await("browse held rail redaction") {
                    hidden() && rendered.lockPanel(entry, draft) && rendered.rail() == null && rendered.excludes("2018", query)
                }
            }
            unlock(create = false)
        }

        if (chat != null) {
            checkControlledTurns(activity, controller, rendered)
            await("browse locked after controlled turns") { rendered.lockPanel(entry, draft) && hidden() }
            unlock(create = false)
            rendered.choose("Journal")
            await("browse open calendar before lock") { rendered.click("Jump to date") }
            await("browse populated calendar before lock") { rendered.visible("Go to month") }
        }
        // Android delivers ACTION_SCREEN_OFF to the production receiver. The UI must drop its
        // private view even with the normal 60s timeout restored.
        instrument.runOnMainSync { controller.setTimeout(60) }
        key(ui, KeyEvent.KEYCODE_SLEEP)
        await("screen-off lock and redacted view") {
            guard.isDeviceLocked && hidden() && rendered.excludes("Go to month", "Winter trail notebook")
        }
    } catch (error: Throwable) {
        if (error !is AssertionError && error !is Exception) throw error
        // Only categorical state leaves the process. This never includes field contents or a hierarchy dump.
        val view = controller.state.value
        val auth = when (view.message) {
            "Device authentication did not finish." -> "CANCELLED"
            "Device authentication is unavailable." -> "UNAVAILABLE"
            "Enable a secure screen lock on this phone, then try again." -> "NO_LOCK"
            else -> if (view.busy) "PENDING" else "IDLE"
        }
        val activityState = AtomicReference<String>()
        instrument.runOnMainSync {
            activityState.set(ActivityLifecycleMonitorRegistry.getInstance().getLifecycleStageOf(activity).name)
        }
        val process = "EDGE_WINDOW stage=${activityState.get()} focus=${activity.hasWindowFocus()} auth=$auth"
        throw AssertionError(rendered.diagnostic(view.phase.name) + " " + process + " " + prompt.diagnostic(), error)
    } finally {
        finishWork.countDown()
        pin.fill(0)
        instrument.runOnMainSync { activity.finishAndRemoveTask() }
    }
}

/** Query the backing Compose view on the main thread as the official Compose test API does. */
internal class RenderedVault(private val instrument: Instrumentation) {
    private fun <T> inspect(block: (List<View>, List<SemanticsNode>) -> T): T {
        val result = AtomicReference<T>()
        instrument.runOnMainSync {
            val views = mutableListOf<View>()
            fun collect(view: View) {
                views += view
                if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i))
            }
            // Dialogs and popup menus have separate roots owned by this instrumentation process.
            android.view.inspector.WindowInspector.getGlobalWindowViews().filter { it.isShown && it.hasWindowFocus() }.reversed().forEach(::collect)
            val nodes = mutableListOf<SemanticsNode>()
            fun visit(node: SemanticsNode) { nodes += node; node.children.forEach(::visit) }
            views.filterIsInstance<RootForTest>().forEach { visit(it.semanticsOwner.rootSemanticsNode) }
            result.set(block(views, nodes))
        }
        return result.get()
    }

    // Exercise the name TalkBack sees for icon actions as well as rendered button text.
    private fun texts(node: SemanticsNode) = node.config.getOrNull(SemanticsProperties.Text).orEmpty() +
        if (node.config.contains(SemanticsActions.OnClick))
            node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty().map { androidx.compose.ui.text.AnnotatedString(it) }
        else emptyList()
    private fun shown(node: SemanticsNode) = !node.boundsInWindow.isEmpty
    fun click(caption: String): Boolean = inspect { _, nodes ->
        nodes.filter { shown(it) && texts(it).any { text -> text.text == caption } }.any { label ->
            var button: SemanticsNode? = label
            var pressed = false
            while (button != null && !pressed) {
                if (button.config.contains(SemanticsProperties.Disabled)) break
                pressed = button.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true
                button = button.parent
            }
            pressed
        }
    }
    // Drive the platform picker in its own focused window, including the dialog buttons.
    fun chooseTime(hour: Int, minute: Int, clear: Boolean = false) = inspect { views, _ ->
        val picker = views.filterIsInstance<android.widget.TimePicker>().singleOrNull { it.isShown }
            ?: return@inspect false
        val id = if (clear) android.R.id.button3 else android.R.id.button1
        val action = views.firstOrNull { it.id == id && it.isShown && it.isEnabled }
            ?: return@inspect false
        if (!clear) {
            picker.hour = hour
            picker.minute = minute
        }
        action.performClick()
    }
    fun exactLabel(text: String): Boolean = inspect { _, nodes ->
        nodes.any { shown(it) && texts(it).any { s -> s.text == text } }
    }
    fun visible(text: String): Boolean = inspect { _, nodes ->
        nodes.any { shown(it) && texts(it).any { s -> s.text.contains(text) } }
    }
    fun quickWeekRoundTrip() = inspect { _, nodes ->
        for (name in listOf("Previous week", "Next week")) {
            val button = nodes.single { shown(it) && texts(it).any { text -> text.text == name } }
            check(button.config[SemanticsActions.OnClick].action?.invoke() == true)
        }
    }
    fun firstSevenDatesVisible() = inspect { _, nodes ->
        val labels = nodes.filter(::shown).flatMap { texts(it) }.map { it.text }.toSet()
        (1..7).all { it.toString() in labels }
    }
    fun pane(title: String): Rect? = inspect { views, nodes ->
        val root = views.firstOrNull() ?: return@inspect null
        val bounds = nodes.firstOrNull { node ->
            node.config.getOrNull(SemanticsProperties.PaneTitle) == title &&
                node.boundsInWindow.width > root.width * .98f
        }?.boundsInWindow ?: return@inspect null
        val screen = IntArray(2).also(root::getLocationOnScreen)
        val window = IntArray(2).also(root::getLocationInWindow)
        Rect(bounds.left.toInt(), bounds.top.toInt(), bounds.right.toInt(), bounds.bottom.toInt())
            .apply { offset(screen[0] - window[0], screen[1] - window[1]) }
    }
    fun selected(page: String) = inspect { _, nodes ->
        nodes.any { shown(it) && it.config.getOrNull(SemanticsProperties.TestTag) == "destination-${page.uppercase()}" &&
            it.config.getOrNull(SemanticsProperties.Selected) == true }
    }
    fun focused(tag: String) = inspect { _, nodes ->
        nodes.any { shown(it) && it.config.getOrNull(SemanticsProperties.TestTag) == tag &&
            it.config.getOrNull(SemanticsProperties.Focused) == true }
    }
    fun orbLabel() = inspect { _, nodes ->
        nodes.firstOrNull { shown(it) && it.config.getOrNull(SemanticsProperties.TestTag) == "screens" }
            ?.config?.getOrNull(SemanticsProperties.StateDescription)
    }
    fun rail() = taggedBounds("journal-rail")
    fun taggedBounds(tag: String): Rect? = inspect { views, nodes ->
        nodes.firstOrNull { shown(it) && it.config.getOrNull(SemanticsProperties.TestTag) == tag }?.boundsInWindow?.let {
            val root = views.first()
            val screen = IntArray(2).also(root::getLocationOnScreen)
            val window = IntArray(2).also(root::getLocationInWindow)
            Rect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()).apply {
                offset(screen[0] - window[0], screen[1] - window[1])
            }
        }
    }
    fun anchor(): Pair<String, Int>? = inspect { _, nodes ->
        nodes.filter { shown(it) && it.config.getOrNull(SemanticsProperties.TestTag)?.startsWith("journal-row-") == true }
            .minByOrNull { it.positionInRoot.y }?.let { it.config[SemanticsProperties.TestTag] to it.positionInRoot.y.roundToInt() }
    }
    fun scrollPicker(index: Int, tag: String = "journal-years") = inspect { _, nodes -> nodes.any {
        shown(it) && it.config.getOrNull(SemanticsProperties.TestTag) == tag &&
            it.config.getOrNull(SemanticsActions.ScrollToIndex)?.action?.invoke(index) == true
    } }
    fun selection(label: String) = inspect { views, _ ->
        val field = views.filterIsInstance<EditText>().first { it.isShown && it.hint == label }
        minOf(field.selectionStart, field.selectionEnd) to maxOf(field.selectionStart, field.selectionEnd)
    }
    fun wordPoint(label: String, word: String) = inspect { views, _ ->
        val field = views.filterIsInstance<EditText>().first { it.isShown && it.hint == label }
        val offset = field.text.indexOf(word)
        check(offset >= 0)
        val layout = checkNotNull(field.layout)
        val middle = offset + word.length / 2
        val line = layout.getLineForOffset(middle)
        val at = IntArray(2).also(field::getLocationOnScreen)
        val x = at[0] + field.totalPaddingLeft - field.scrollX + layout.getPrimaryHorizontal(middle).roundToInt()
        val y = at[1] + field.totalPaddingTop - field.scrollY + (layout.getLineTop(line) + layout.getLineBottom(line)) / 2
        Rect(x - 1, y - 1, x + 1, y + 1)
    }
    fun endSelectionHandle() = inspect { _, _ ->
        val handles = mutableListOf<Rect>()
        fun visit(v: View) {
            if (v.isShown && v.javaClass.name.contains("SelectionHandleView")) {
                val at = IntArray(2).also(v::getLocationOnScreen)
                handles.add(Rect(at[0], at[1], at[0] + v.width, at[1] + v.height))
            }
            if (v is ViewGroup) for (i in 0 until v.childCount) visit(v.getChildAt(i))
        }
        android.view.inspector.WindowInspector.getGlobalWindowViews().forEach(::visit)
        handles.maxByOrNull { it.centerX() }
    }
    fun fieldBounds(label: String) = inspect { views, _ ->
        views.filterIsInstance<EditText>().firstOrNull { it.isShown && it.hint == label }?.let { field ->
            val at = IntArray(2).also(field::getLocationOnScreen)
            Rect(at[0], at[1], at[0] + field.width, at[1] + field.height)
        }
    }
    fun gestureWindowReady() = inspect { views, _ ->
        // The chooser owns a secure dialog window. The activity behind it has lost focus.
        val insets = views.firstOrNull()?.rootWindowInsets
        insets != null && !insets.isVisible(android.view.WindowInsets.Type.ime()) &&
            insets.getInsets(android.view.WindowInsets.Type.systemGestures()).left > 0
    }
    fun openChooser() {
        await("screen picker button") { click("Screens") }
        await("screen picker") { pane("Choose a screen") != null }
    }
    fun pick(page: String) {
        await("screen choice $page") { pane("Choose a screen") != null && click(page) }
        await("destination $page") { pane(page) != null }
    }
    fun choose(page: String) { openChooser(); pick(page) }
    fun dock(page: String) {
        await("browse dock $page") { taggedBounds("dock") != null && click(page) }
        await("browse dock selection $page") { pane(page) != null && selected(page) }
    }
    fun typeInto(label: String, value: String): Boolean = inspect { views, _ ->
        val field = views.filterIsInstance<EditText>().firstOrNull { it.isShown && it.hint == label } ?: return@inspect false
        field.requestFocus()
        field.setText(value)
        field.text.toString() == value
    }
    fun showKeyboard(label: String) = inspect { views, _ ->
        val field = views.filterIsInstance<EditText>().firstOrNull { it.isShown && it.hint == label } ?: return@inspect false
        field.requestFocus()
        field.context.getSystemService(android.view.inputmethod.InputMethodManager::class.java)?.showSoftInput(field, 0)
        true
    }
    fun keyboardVisible() = inspect { views, _ ->
        views.firstOrNull()?.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime()) == true
    }
    fun aboveKeyboard(label: String, action: String) = inspect { views, nodes ->
        val decor = views.firstOrNull() ?: return@inspect false
        val insets = decor.rootWindowInsets ?: return@inspect false
        val bottom = decor.height - insets.getInsets(android.view.WindowInsets.Type.ime()).bottom
        val input = views.filterIsInstance<EditText>().firstOrNull { it.isShown && it.hint == label }
            ?: return@inspect false
        val field = Rect()
        insets.isVisible(android.view.WindowInsets.Type.ime()) && input.hasFocus() &&
            input.getGlobalVisibleRect(field) && field.top < bottom && field.height() > 0 &&
            listOf(action, "Lock vault", "Screens").all { expected ->
                nodes.any { node -> shown(node) && texts(node).any { it.text == expected } &&
                    node.boundsInWindow.bottom <= bottom + 2 }
            }
    }
    fun submitSearch() = inspect { views, _ ->
        views.filterIsInstance<EditText>().first { it.hint == "Search your vault" }.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH)
    }
    fun fieldShows(text: String): Boolean = inspect { views, _ ->
        views.filterIsInstance<EditText>().any { it.isShown && it.text.toString() == text }
    }
    fun scrollSettings() = inspect { views, nodes ->
        val step = (views.firstOrNull()?.height ?: return@inspect false) * .28f
        nodes.firstOrNull { shown(it) && it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null }
            ?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, step) == true
    }
    fun scrollEditorToEnd() = inspect { _, nodes ->
        nodes.firstOrNull { shown(it) && it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) != null }
            ?.config?.getOrNull(SemanticsActions.ScrollBy)?.action?.invoke(0f, 10000f) == true
    }
    fun verticalRange(): Pair<Float, Float> = inspect { _, nodes ->
        val range = nodes.filter(::shown).mapNotNull { it.config.getOrNull(SemanticsProperties.VerticalScrollAxisRange) }
            .maxByOrNull { it.maxValue() }
        if (range == null) 0f to 0f else range.value() to range.maxValue()
    }
    fun excludes(vararg values: String): Boolean = inspect { views, nodes ->
        values.all { secret -> nodes.none { texts(it).any { s -> s.text.contains(secret) } } &&
            views.filterIsInstance<TextView>().none { it.text.contains(secret) } }
    }
    fun lockPanel(entry: String, draft: String): Boolean = inspect { views, nodes ->
        nodes.any { shown(it) && texts(it).any { s -> s.text == "Unlock vault" } } &&
            nodes.none { texts(it).any { s -> s.text.contains(entry) || s.text.contains(draft) } } &&
            views.filterIsInstance<TextView>().none { it.text.contains(entry) || it.text.contains(draft) }
    }
    fun diagnostic(phase: String): String = inspect { views, nodes ->
        val count = views.count { it is RootForTest }
        val setup = nodes.any { texts(it).any { s -> s.text == "Set up vault" } }
        val unlock = nodes.any { texts(it).any { s -> s.text == "Unlock vault" } }
        "EDGE_UI_STATE phase=$phase roots=$count setup=$setup unlock=$unlock"
    }
}

private fun checkVisualScreens(ui: UiAutomation, screen: RenderedVault, activity: EdgeActivity,
                               probe: ScreenChatProbe, controller: VaultController) {
    val instrument = InstrumentationRegistry.getInstrumentation()
    val config = activity.resources.configuration
    val compact = config.fontScale > 1.2f || config.screenWidthDp < 370 || config.screenHeightDp < 510
    val firstTheme = if (config.isNightModeActive) "Dark" else "Light"
    val initial = controller.state.value.preferences
    fun apply(prefs: JournalPrefs) {
        instrument.runOnMainSync { controller.journalChange("") { it.preferences(prefs) } }
        await("browse applied appearance") {
            !controller.state.value.busy && controller.state.value.preferences == prefs &&
                screen.visible("A bridge for the garden") && screen.rail() != null
        }
    }
    fun settle() { ui.waitForIdle(180, 1800); SystemClock.sleep(220) }
    fun capture(name: String) { settle(); probe.capture(activity, name) }
    fun writing(label: String, action: String, name: String) {
        await("browse keyboard shown $action") {
            if (!screen.keyboardVisible()) screen.showKeyboard(label)
            screen.keyboardVisible() && screen.taggedBounds("dock") == null
        }
        settle()
        await("browse writing controls $action") { screen.aboveKeyboard(label, action) }
        probe.capture(activity, name)
        key(ui, KeyEvent.KEYCODE_BACK)
        await("browse keyboard dismissed $action") { !screen.keyboardVisible() && screen.taggedBounds("dock") != null }
    }

    for (prefix in listOf("", "alternate-")) {
        if (prefix.isNotEmpty()) {
            apply(initial.copy(theme = if (firstTheme == "Dark") "Light" else "Dark",
                motion = false, scrollHaptics = true))
        }
        await("browse unloaded orb") { screen.orbLabel() == "No model loaded" && screen.selected("Journal") }
        capture(prefix + "journal")
        screen.openChooser()
        val expected = "linear-menu"
        await("browse layout $expected") { screen.taggedBounds(expected) != null && screen.selected("Journal") }
        await("browse focus in menu") { screen.focused("destination-JOURNAL") }
        capture(prefix + "menu")
        // Tap the visible margin of the full-screen modal, outside the menu card.
        val panel = requireNotNull(screen.pane("Choose a screen"))
        // The fixed 16 dp horizontal margin is available even when the menu scrolls.
        swipe(ui, panel, .018f, .5f, .018f, .5f)
        await("browse outside dismissal") { screen.pane("Journal") != null && screen.focused("screens") }
        await("open synthetic source") { screen.click("A bridge for the garden") }
        await("open original words") { screen.fieldBounds("Your words") != null }
        capture(prefix + "editor")
        writing("Your words", "Save entry", prefix + "editor-ime")
        await("back to journal") { screen.click("Journal home") }
        screen.dock("Discuss")
        await("sample chat rendered") { screen.visible("Which material") || screen.visible("cedar boards") }
        capture(prefix + "discuss")
        await("reveal message tray") { screen.click("Message actions") }
        await("writer actions only") { screen.visible("Remember") && screen.visible("Plan this") && !screen.visible("Save to journal") }
        capture(prefix+"tray")
        await("switch to reply tray") { screen.click("Reply actions") }
        // At large font sizes the citation can fill the viewport above the reply action.
        // Check the writer tray closed before scrolling, then verify the actual reply controls.
        await("writer actions closed") { screen.excludes("Plan this", "Remember") }
        await("reply cannot create memories") {
            if (screen.visible("Save to journal")) screen.excludes("Plan this", "Remember")
            else {
                screen.scrollEditorToEnd()
                false
            }
        }
        capture(prefix+"reply")
        await("hide reply tray") { screen.click("Close actions") }
        writing("Message", "Send", prefix + "composer-ime")
        screen.choose("Memory")
        await("memory off by default") { screen.visible("Memory is off") }
        capture(prefix + "memory")
        if (prefix.isEmpty() && !compact) {
            fun tapMemory(text: String) = await("memory $text") {
                if (screen.click(text)) true else {
                    if (!screen.keyboardVisible()) screen.scrollEditorToEnd()
                    false
                }
            }
            tapMemory("Turn on memory")
            tapMemory("Turn on")
            tapMemory("Add memory")
            await("memory topic field") { screen.typeInto("Topic","Favorite color") }
            await("memory value field") { screen.typeInto("Fact","Turquoise") }
            settle()
            if (screen.keyboardVisible()) key(ui, KeyEvent.KEYCODE_BACK)
            await("memory editor keyboard closed") { !screen.keyboardVisible() }
            tapMemory("All chats")
            tapMemory("Review before saving")
            await("memory review value and scope") { screen.visible("Turquoise") && screen.visible("Available across all chats") }
            capture("memory-review")
            tapMemory("Save across all chats")
            await("memory list after save") { screen.visible("Saved in the encrypted vault.") }
            tapMemory("Review memory")
            await("memory detail") { screen.visible("Turquoise") && screen.visible("All memories") }
            capture("memory-detail")
            tapMemory("Forget memory")
            await("memory forget confirmation") { screen.visible("Forget this memory?") }
            tapMemory("Forget memory")
            await("memory empty after forget") { screen.visible("No saved memories") }
            tapMemory("Turn off memory")
            tapMemory("Turn off")
            await("memory paused") { screen.visible("Memory is off") }
        }
        screen.choose("Calendar")
        await("browse private calendar") { screen.visible("Today") && screen.visible("Private to this vault") }
        await("browse selected week") { screen.visible("Show full month") && screen.visible("Add task") }
        capture(prefix + "week")
        val today = java.time.LocalDate.now()
        val heading = java.time.format.DateTimeFormatter.ofPattern("EEEE, MMMM d, yyyy")
        await("previous calendar week") { screen.click("Previous week") }
        await("previous agenda loaded") { screen.exactLabel(today.minusWeeks(1).format(heading)) && screen.visible("Add task") }
        await("next calendar week") { screen.click("Next week") }
        await("current agenda restored") { screen.exactLabel(today.format(heading)) && screen.visible("Add task") }
        // Both callbacks see the same rendered frame. The second must use the new date.
        screen.quickWeekRoundTrip()
        settle()
        await("consecutive week navigation") { screen.exactLabel(today.format(heading)) && screen.visible("Add task") }
        await("expand month") { screen.click("Show full month") }
        await("browse seven calendar columns") { screen.firstSevenDatesVisible() }
        capture(prefix + "calendar")
        await("return to week") { screen.click("Show selected week") }
        await("agenda in week view") { screen.visible("Show full month") && screen.visible("Add task") }
        if (prefix.isEmpty()) {
            // While the vault worker refreshes, only the grid and controls are present.
            // Never scroll to an item index that may have disappeared during a save.
            fun agendaRow(label: String, atEnd: Boolean = false) {
                await("browse agenda $label") {
                    if (screen.visible(label)) true else {
                        if (atEnd) screen.scrollEditorToEnd() else screen.scrollPicker(1, "calendar-agenda")
                        false
                    }
                }
            }
            await("choose list layout") { screen.click("Show list") }
            await("list layout active") { screen.visible("Show timeline") }
            agendaRow("Add task")
            await("browse add task") { screen.click("Add task") }
            await("browse due date only") { screen.fieldBounds("Title") != null &&
                !screen.visible("Start ·") && !screen.visible("Due time ·") }
            await("browse enter task") { screen.typeInto("Title", "Bring sketchbook") }
            await("browse save task") { screen.click("Save task") }
            agendaRow("Tasks · 0 of 1 complete")
            agendaRow("Done", atEnd = true)
            await("browse complete task") { screen.click("Done") }
            agendaRow("Tasks · 1 of 1 complete")
            if (!compact) {
                agendaRow("Edit", atEnd = true)
                await("browse edit task") { screen.click("Edit") }
                await("browse optional deadline") { screen.click("Add due time") }
                val fullClock = android.text.format.DateFormat.is24HourFormat(activity)
                val due = if (fullClock) "16:30" else "4:30 PM"
                val end = if (fullClock) "12:15" else "12:15 PM"
                await("browse open due picker") {
                    !screen.visible("Start ·") && screen.click("Due time · Set time")
                }
                await("browse enter deadline") { screen.chooseTime(16, 30) }
                await("browse due label") { screen.visible("Due time · $due") }
                await("browse save deadline") { screen.click("Save task") }
                agendaRow("Due $due", atEnd = true)
                agendaRow("Add activity")
                await("browse new activity") { screen.click("Add activity") }
                await("browse time hidden") { !screen.visible("Start ·") &&
                    !screen.visible("End ·") && screen.click("Add time") }
                await("browse open start time") { screen.click("Start · Set time") }
                await("browse enter optional start") { screen.chooseTime(8, 30) }
                val start = if (fullClock) "08:30" else "8:30 AM"
                await("browse reopen optional start") { screen.click("Start · $start") }
                await("browse clear start") { screen.chooseTime(0, 0, clear = true) }
                await("browse open end time") { screen.visible("Start · Set time") && screen.click("End · Set time") }
                await("browse enter end only") { screen.chooseTime(12, 15) }
                await("browse end label") { screen.visible("End · $end") }
                await("browse activity title") { screen.typeInto("Title", "Sketching") }
                await("browse save activity") { screen.click("Save activity") }
                agendaRow("Ends $end", atEnd = true)
                agendaRow("Tasks · 1 of 1 complete")
                agendaRow("Plan again", atEnd = true)
                capture("agenda")
                await("browse repeat activity") { screen.click("Plan again") }
                await("browse repeat only once") { screen.click("Plan once") }
                await("browse repeated date") { screen.click("Use date") }
                await("browse repeated values") { screen.fieldShows("Sketching") && screen.visible("End · $end") }
                await("browse cancel repeat") { screen.click("Cancel") }
                agendaRow("Plan again", atEnd = true)
                agendaRow("Bring sketchbook")
                await("browse completed task details") { screen.click("Bring sketchbook") }
                await("browse completed history") { screen.visible("Completed") && screen.visible("0 logged activities") }
                await("browse reopen with history") { screen.click("Reopen task") }
                await("browse active history") { !controller.state.value.busy && screen.visible("Mark task done") }
                await("browse log linked activity") { screen.click("Log activity") }
                await("browse linked title") { screen.typeInto("Title", "Sketchbook prep") }
                await("browse log minutes") { screen.typeInto("Minutes spent (optional)", "45") }
                await("browse save logged work") { screen.click("Save activity") }
                await("browse running total") { screen.visible("45 min · 1 logged activity") }
                await("browse saved activity row") {
                    if (screen.visible("Sketchbook prep")) true else {
                        screen.scrollEditorToEnd()
                        false
                    }
                }
                await("browse finish with history") { screen.click("Mark task done") }
                await("browse final total") { screen.visible("Completed") && screen.visible("45 min · 1 logged activity") }
                await("browse leave history") { screen.click("Close") }
                await("browse habit tab") { screen.click("Habits") }
                await("browse new habit") { screen.click("New habit") }
                await("browse habit title") { screen.typeInto("Habit name","Practice") }
                await("browse habit custom label") { screen.typeInto("Label 1","I practiced") }
                await("browse save habit") {
                    if(screen.click("Save habit")) true else { screen.scrollEditorToEnd(); false }
                }
                await("browse quick action") { screen.click("＋ I practiced") }
                await("browse habit counted") { screen.visible("History · 1 this week") }
                await("browse routines tab") { screen.click("Routines") }
                await("browse new routine") { screen.click("New routine") }
                await("browse routine name") { screen.typeInto("Routine name","Workshop") }
                await("browse link habit") {
                    if(screen.click("Suggested habit action")) true else { screen.scrollEditorToEnd(); false }
                }
                await("browse choose habit") { screen.click("Practice · I practiced") }
                await("browse save routine") {
                    if(screen.click("Save routine")) true else { screen.scrollEditorToEnd(); false }
                }
                agendaRow("Log session",atEnd=true)
                await("browse log routine") { screen.click("Log session") }
                await("browse routine minutes") { screen.typeInto("Minutes spent (optional)","25") }
                await("browse save routine log") { screen.click("Save activity") }
                await("browse session detail") { screen.visible("Session details") && screen.visible("Logged · 25 min") }
                await("browse close session") { screen.click("Close") }
                await("browse habit count link") { screen.click("Habits") }
                // A routine adds a row above History. The link can be below the viewport.
                val savedWeek=screenRead(controller) { store ->
                    store.calendarWeek(java.time.LocalDate.now(),android.os.CancellationSignal())
                }
                val tap=savedWeek.events.single()
                val session=savedWeek.items.single { it.id==tap.activity }
                check(tap.label=="I practiced" && !tap.fromSession)
                check(session.done && session.minutes==25 &&
                    savedWeek.routine(session.routineId)?.title=="Workshop")
                check(savedWeek.linkedTaps(session.id)==listOf(tap))
                agendaRow("History · 1 this week",atEnd=true)
                val linkWasVisible=screen.visible("View link")
                agendaRow("View link",atEnd=true)
                instrument.sendStatus(2, Bundle().apply {
                    putString("EDGE_BROWSE_METRIC", "reused_habit_taps="+savedWeek.events.size)
                })
                instrument.sendStatus(2, Bundle().apply {
                    putString("EDGE_BROWSE_METRIC", "link_needed_scroll="+(if(linkWasVisible) 0 else 1))
                })
                await("browse back to calendar") { screen.click("Calendar") }
            }
        }
        screen.dock("Journal")
        await("browse return from composer") { screen.visible("A bridge for the garden") && screen.rail() != null }
        if (prefix.isNotEmpty()) {
            swipe(ui, requireNotNull(screen.rail()), .5f, .3f, .5f, 0f, hold = true) {
                await("browse alternate month") { screen.visible("A bridge for the garden") }
                capture(prefix + "fast-scroll")
            }
        }
    }
    apply(initial.copy(theme="AMOLED"))
    capture("amoled")
    screen.openChooser()
    await("amoled screen menu") { screen.visible("Choose a screen") }
    capture("amoled-menu")
    screen.pick("Discuss")
    await("amoled writer menu") { screen.click("Message actions") }
    await("amoled action tray") { screen.visible("Remember") }
    capture("amoled-tray")
    await("dismiss amoled tray") { screen.click("Close actions") }
    screenRead(controller) { store ->
        val date=java.time.LocalDate.now()
        store.updateCalendar({ data ->
            data.save(PlanItem(date,"Morning walk",start=495,end=535,done=true))
            data.save(PlanItem(date,"Sketch the garden",start=610,end=660))
            data.save(PlanItem(date,"Dinner with Alex",start=1215,end=1275))
        }) { it() }
    }
    screen.choose("Calendar")
    await("populated timeline") { screen.visible("Morning walk") && screen.visible("Show list") }
    capture("timeline-open")
    await("scroll to today’s timeline") { screen.scrollPicker(3,"calendar-agenda") }
    await("current time marker") { screen.visible("Now · ") && screen.visible("Dinner with Alex") }
    capture("timeline-now")
    // Stay on the timeline so the expanded controls fit below the first activity
    // even with enlarged text and the current-time marker above it.
    await("timeline activity detail") { screen.click("Morning walk") }
    await("expanded agenda item") { screen.visible("View session") }
    screen.dock("Journal")
    await("end AMOLED check") { screen.visible("A bridge for the garden") && screen.rail()!=null }
    apply(initial)
    val dock = requireNotNull(screen.taggedBounds("dock"))
    swipe(ui, dock, .5f, .6f, .5f, -.5f, hold = true)
    await("browse dock opens chooser") { screen.pane("Choose a screen") != null }
    key(ui, KeyEvent.KEYCODE_BACK)
    await("browse dock focus restored") { screen.focused("screens") && screen.selected("Journal") }
    instrument.sendStatus(2, Bundle().apply {
        putString("EDGE_BROWSE_METRIC", "night_mode=${if (firstTheme == "Dark") 1 else 0}")
        putString("EDGE_VISUAL", "chooser=linear keyboard=editor,composer themes=both")
    })
}

private fun checkMilestone(ui: UiAutomation, screen: RenderedVault, activity: EdgeActivity,
                           probe: ScreenChatProbe, controller: VaultController) {
    val instrument = InstrumentationRegistry.getInstrumentation()
    await("browse rail before milestone") { screen.rail() != null }
    swipe(ui, requireNotNull(screen.rail()), .5f, .22f, .5f, 0f)
    await("browse milestone original") { screen.click("Along the river") }
    await("browse milestone editor") { screen.fieldBounds("Your words") != null && controller.state.value.draftSaved }
    fun prefs(feedback: String) {
        val prefs = JournalPrefs(celebration = feedback, motion = false, scrollHaptics = true)
        instrument.runOnMainSync { controller.journalChange("") { it.preferences(prefs) } }
        await("browse feedback changed") { !controller.state.value.busy && controller.state.value.preferences == prefs }
    }
    fun mark() {
        await("browse scroll milestone") { screen.scrollEditorToEnd() }
        await("browse mark milestone") { screen.click("Mark as a milestone") }
        await("browse confirm milestone") { screen.click("Confirm milestone") }
        await("browse star committed") { controller.state.value.original?.star != null && screen.pane("Journal") != null }
    }
    prefs("Quiet")
    mark()
    check(screen.orbLabel() == "No model loaded")
    await("browse scroll to undo") { screen.scrollEditorToEnd() }
    await("browse undo milestone") { screen.click("Undo milestone") }
    await("browse undo complete") { !controller.state.value.busy && controller.state.value.original?.star == null }
    prefs("Celebratory")
    mark()
    await("browse confirmed gold") { screen.orbLabel() == "Milestone saved" }
    probe.capture(activity, "confirmed")
    await("browse lock during confirmation") { screen.click("Lock vault") }
}

private fun checkBrowsing(ui: UiAutomation, screen: RenderedVault, activity: EdgeActivity,
                          probe: ScreenChatProbe, controller: VaultController) {
    fun tap(label: String) = await("browse control $label") { screen.click(label) }
    fun visible(label: String) = await("browse view $label") { screen.visible(label) }
    fun settledAnchor(): Pair<String, Int> {
        var last: Pair<String, Int>? = null
        var since = 0L
        await("browse stable row after diagonal drag") {
            val row = screen.anchor()
            if (row != last) {
                last = row
                since = SystemClock.elapsedRealtime()
            }
            row != null && row.first.startsWith("journal-row-browse-fixture-") &&
                SystemClock.elapsedRealtime() - since >= 350
        }
        return checkNotNull(last)
    }
    val instrument = InstrumentationRegistry.getInstrumentation()
    await("browse rail loaded") { screen.rail() != null }
    val rail = requireNotNull(screen.rail())
    instrument.sendStatus(2, Bundle().apply { putString("EDGE_BROWSE_METRIC", "font_scale_percent=${(activity.resources.configuration.fontScale * 100).roundToInt()}") })
    val start = SystemClock.elapsedRealtime()
    swipe(ui, rail, .5f, .15f, .5f, .99f)
    await("browse distant drag") { screen.anchor()?.first?.startsWith("journal-row-browse-fixture-0") == true }
    instrument.sendStatus(2, Bundle().apply { putString("EDGE_BROWSE_METRIC", "drag_to_visible_ms=${SystemClock.elapsedRealtime() - start}") })
    swipe(ui, requireNotNull(screen.rail()), .5f, .90f, .5f, 0f, hold = true) {
        await("browse held rail resolved") { screen.visible("A bridge for the garden") }
        probe.capture(activity, "fast-scroll")
    }
    visible("A bridge for the garden")
    check(screen.pane("Choose a screen") == null)
    swipe(ui, rail, .5f, .15f, .5f, .70f)
    await("browse middle anchor") { screen.anchor()?.first?.startsWith("journal-row-browse-fixture-") == true }
    // A short diagonal swipe must cross slop before the hold timeout. Synchronous
    // per-move injection can take seconds on a loaded host and open the hold chooser.
    val bounds = requireNotNull(screen.taggedBounds("journal-list"))
    val before = settledAnchor()
    val x = bounds.centerX()
    val y = bounds.centerY()
    val dx = (bounds.width() * .035f).roundToInt()
    val dy = (bounds.height() * .17f).roundToInt()
    val drag = "input touchscreen swipe $x ${y + dy} ${x - dx} $y 270"
    ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(drag)).use { it.readBytes() }
    await("browse diagonal drag moved the list") { screen.anchor()?.let { it != before } == true }
    val anchor = settledAnchor()
    check(anchor != before && screen.pane("Choose a screen") == null)
    screen.dock("Discuss")
    screen.dock("Journal")
    await("browse position after dock") { screen.anchor() == anchor }
    for (page in listOf("Discuss", "Search", "Settings")) {
        screen.choose(page)
        screen.choose("Journal")
        await("browse position on return") { screen.anchor() == anchor }
    }
    screen.openChooser()
    key(ui, KeyEvent.KEYCODE_BACK)
    await("browse position after chooser") { screen.anchor() == anchor }
    // A source opens by its stable ID while the journal is several years away.
    screen.choose("Discuss")
    tap("Journal source · A bridge for the garden")
    visible("Your words")
    val field = requireNotNull(screen.fieldBounds("Your words"))
    val word = screen.wordPoint("Your words", "finished")
    swipe(ui, word, .5f, .5f, .5f, .5f, hold = true)
    await("browse text selection") { screen.selection("Your words").let { it.first >= 0 && it.second > it.first } }
    val selected = screen.selection("Your words")
    await("browse native selection handle") { screen.endSelectionHandle() != null }
    val handle = requireNotNull(screen.endSelectionHandle())
    val dragArea = Rect(handle.centerX(), handle.centerY(), handle.centerX() + field.width() / 4, handle.centerY() + 2)
    swipe(ui, dragArea, 0f, 0f, 1f, 0f)
    await("browse moved native selection") { screen.selection("Your words").let { it != selected && it.second > it.first } }
    check(screen.pane("Choose a screen") == null && screen.visible("Your words"))
    tap("Back to Discuss")
    if (android.provider.Settings.Secure.getInt(activity.contentResolver, "navigation_mode", 0) == 2) {
        screen.choose("Settings")
        screen.openChooser()
        await("browse gesture window and keyboard ready") {
            screen.gestureWindowReady()
        }
        ui.waitForIdle(200, 2000)
        val display = activity.windowManager.currentWindowMetrics.bounds
        val middle = requireNotNull(screen.pane("Choose a screen")).centerY()
        val left = display.left + (3 * activity.resources.displayMetrics.density).roundToInt()
        // Dispatch one timed physical-edge gesture. Per-event instrumentation sync can hold
        // the finger past SystemUI's gesture timeout on a busy, enlarged-text emulator.
        val command = "input touchscreen swipe $left $middle ${display.centerX()} $middle 220"
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(command)).use { it.readBytes() }
        await("browse Android edge Back") { screen.pane("Choose a screen") == null && screen.pane("Settings") != null }
        instrument.sendStatus(2, Bundle().apply { putString("EDGE_BROWSE_METRIC", "system_edge_back=1") })
    }
    screen.choose("Journal")
    await("browse position after source") { screen.anchor() == anchor }

    val counts = screenRead(controller) { db -> db.browse(android.os.CancellationSignal()) { browse ->
        browse.count(BrowseQuery(milestones = true)) to browse.count(BrowseQuery(milestones = true, shared = true))
    } }
    tap("All entries")
    tap("Milestones")
    visible("${counts.first} entries")
    tap("Milestones")
    tap("Shared with AI")
    visible("Milestones + Shared with AI")
    visible("${counts.second} entries")
    tap("Milestones + Shared with AI")
    tap("All entries")
    await("browse anchor after clearing filters") { screen.anchor() == anchor }

    tap("Newest first")
    tap("Alphabetical")
    checkTitleIndex(ui, screen, controller) { probe.capture(activity, "titles") }
    tap("A–Z titles")
    tap("Newest first")
    await("browse restored after title sort") { screen.anchor() == anchor }
    screen.choose("Search")
    await("browse full collection search") { screen.typeInto("Search your vault", "Winter trail notebook") }
    visible("Winter trail notebook")
    check(screen.showKeyboard("Search your vault"))
    await("browse results with keyboard") { screen.keyboardVisible() && screen.visible("Winter trail notebook") }
    screen.submitSearch()
    await("browse keyboard closed") { !screen.keyboardVisible() && screen.visible("Journal filters") }
    probe.capture(activity, "search")
    tap("Winter trail notebook")
    visible("Your words")
    val edited = "I kept the original trail drawing."
    await("browse edit off page") { screen.typeInto("Your words", edited) }
    screen.choose("Discuss")
    tap("Journal source · A bridge for the garden")
    visible("Save your open draft?")
    tap("Save and open")
    await("browse saved draft and opened source") { controller.state.value.original?.title == "A bridge for the garden" && screen.visible("Your words") }
    check(screenRead(controller) { it.entry("browse-fixture-0042")?.body } == edited)
    tap("Back to Discuss")
    screen.choose("Search")
    await("browse search for milestone") { screen.typeInto("Search your vault", "A bridge for the garden") }
    visible("A bridge for the garden")
    screen.submitSearch()
    tap("Journal filters")
    tap("Jump to date")
    val year = java.time.LocalDate.now().year
    tap(year.toString())
    await("browse older year in selector") { screen.visible("2017") || screen.scrollPicker(year - 2017) }
    tap("2017")
    tap("January")
    visible("★ 1 milestone")
    probe.capture(activity, "history")
    tap("Sun, Jan 15")
    visible("Milestone · source written")
    probe.capture(activity, "milestone-day")
    tap("Jump to date")
    // January 16 is deliberately empty under this exact-title owner search.
    tap("Mon, Jan 16")
    visible("No matches on this day.")
    tap("Previous populated day")
    visible("Milestone · source written")
    tap(java.time.LocalDate.of(2017,1,15).format(java.time.format.DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.LONG)) + " · Clear date")
    screen.choose("Journal")
}

private fun checkTitleIndex(ui: UiAutomation, screen: RenderedVault, controller: VaultController, capture: () -> Unit) {
    fun tap(label: String) = await("browse control $label") { screen.click(label) }
    fun groups(milestones: Boolean) = screenRead(controller) { db ->
        db.browse(android.os.CancellationSignal()) {
            it.sections(BrowseQuery(sort = JournalSort.TITLE, milestones = milestones)).toSortedMap()
        }
    }
    fun reached(label: String, row: Int) {
        await("browse target $label") {
            screen.anchor()?.first == "journal-row-" + browseFixtureId(row) && screen.visible(label)
        }
    }

    // Derive the displayed counts from the fixture. The destination IDs below are independent
    // of the SQL used by the UI, including case/width normalization and stable-ID tie breaks.
    val all = groups(false)
    fun select(section: Int, label: String, row: Int) {
        val caption = "$label · ${all.getValue(section)}"
        tap("Jump to letter")
        await("browse rendered title list") { screen.visible("Title index") && screen.visible("B ·") }
        if (section == 1) capture()
        else await("browse reveal $label") { screen.scrollPicker(all.keys.indexOf(section), "journal-letters") }
        tap(caption)
        reached(label, row)
    }
    select(1, "B", 13)        // Birch trail
    select(26, "Numbers", 4)  // Full-width digits
    select(28, "Untitled", 0)

    val starred = groups(true)
    tap("All entries")
    tap("Milestones")
    await("browse filtered title list") { screen.visible("${starred.values.sum()} entries") && screen.rail() != null }
    val sections = starred.keys.toList()
    val cedar = sections.indexOf(2).toFloat() / sections.lastIndex
    check(cedar in 0f..1f)
    swipe(ui, requireNotNull(screen.rail()), .5f, .90f, .5f, cedar)
    reached("C", 518) // First starred Cedar footbridge. The unfiltered one is row 14.
    tap("Milestones")
    tap("All entries")
    reached("Untitled", 0)
}

private fun checkNavigation(ui: UiAutomation, rendered: RenderedVault) {
    fun bounds(page: String): Rect {
        await("destination $page") { rendered.pane(page) != null }
        return requireNotNull(rendered.pane(page))
    }
    swipe(ui, bounds("Journal"), .78f, .72f, .22f, .72f)
    swipe(ui, bounds("Discuss"), .22f, .72f, .78f, .72f)
    // The pager must settle before comparing a short drag with a held drag.
    val journal = bounds("Journal")
    ui.waitForIdle(250,3000)
    swipe(ui, journal, .76f, .80f, .76f, .38f, shortDrag = true)
    ui.waitForIdle(250,3000)
    await("browse journal after short drag") {
        rendered.pane("Journal") != null && rendered.pane("Choose a screen") == null
    }
    swipe(ui, bounds("Journal"), .76f, .80f, .76f, .38f, hold = true)
    await("held upward swipe opened picker") { rendered.pane("Choose a screen") != null }
    check(listOf("Journal", "Discuss", "Settings", "Search", "Calendar").all(rendered::visible))
    rendered.pick("Settings")
    await("vault restore control") { rendered.visible("Restore encrypted backup") }
    rendered.openChooser()
    key(ui, KeyEvent.KEYCODE_BACK)
    bounds("Settings")
    rendered.choose("Search")
    await("private search ready") {
        rendered.fieldBounds("Search your vault") != null && rendered.exactLabel("All") && rendered.visible("Journal filters")
    }
    rendered.choose("Journal")
    checkUtilityDock(ui, rendered, afterUnlock = false)
}

/** Test 09: a pressed indication or a working chooser alone does not prove the dock navigated. */
private fun checkDockRoute(ui: UiAutomation, screen: RenderedVault, source: String, target: String, theme: String? = null) {
    screen.choose(source)
    if (theme != null) {
        // Vault, clock and voice settings precede Appearance on smaller displays.
        await("browse appearance $theme") {
            if (screen.pane(source) == null) false
            else if (screen.exactLabel(theme)) screen.click(theme)
            else {
                screen.scrollSettings()
                ui.waitForIdle(180, 1200)
                false
            }
        }
        await("browse selected $theme") { screen.visible("✓ $theme") }
    } else if (source == "Settings" && target == "Discuss") {
        swipe(ui, requireNotNull(screen.pane(source)), .5f, .75f, .5f, .35f)
    }
    val tag = "destination-${target.uppercase()}"
    await("browse dock ready on $source") {
        screen.pane("Choose a screen") == null && screen.pane(source) != null &&
            screen.taggedBounds("dock") != null && screen.taggedBounds(tag) != null
    }
    ui.waitForIdle(200, 2500)
    val button = requireNotNull(screen.taggedBounds(tag))
    check(requireNotNull(screen.taggedBounds("dock")).contains(button))
    val tap = "input touchscreen tap ${button.centerX()} ${button.centerY()}"
    ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand(tap)).use { it.readBytes() }
    await("browse dock $source to $target") {
        screen.pane(source) == null && screen.pane(target) != null && screen.selected(target) &&
            (if (target == "Journal") screen.rail() != null else screen.fieldBounds("Message") != null)
    }
}

private fun checkUtilityDock(ui: UiAutomation, screen: RenderedVault, afterUnlock: Boolean) {
    // Return to the previous page, then switch to the opposite page from the same utility.
    checkDockRoute(ui, screen, "Settings", "Journal")
    checkDockRoute(ui, screen, "Settings", "Discuss")
    checkDockRoute(ui, screen, "Search", "Discuss")
    checkDockRoute(ui, screen, "Search", "Journal")
    if (afterUnlock) {
        // The milestone fixture uses System. Exercise in-place theme changes and restore it.
        checkDockRoute(ui, screen, "Settings", "Discuss", "Dark")
        checkDockRoute(ui, screen, "Settings", "Journal", "Light")
        checkDockRoute(ui, screen, "Settings", "Journal", "System")
    }
    InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply {
        putString("EDGE_BROWSE_METRIC", if (afterUnlock) "dock_routes_after_unlock=7" else "dock_routes=4")
    })
}

private fun swipe(ui: UiAutomation, bounds: Rect, x1: Float, y1: Float, x2: Float, y2: Float, hold: Boolean = false, shortDrag: Boolean = false, beforeUp: () -> Unit = {}) {
    val down = SystemClock.uptimeMillis()
    fun send(action: Int, t: Float) {
        val x = bounds.left + bounds.width() * (x1 + (x2 - x1) * t)
        val y = bounds.top + bounds.height() * (y1 + (y2 - y1) * t)
        // Synchronous injection can stall on a loaded AVD. Give the ordinary
        // swipe its intended event times so that it cannot turn into a long press.
        val now = SystemClock.uptimeMillis()
        val time = if (shortDrag) minOf(now, down + (192 * t).toLong()) else now
        val event = MotionEvent.obtain(down, time, action, x, y, 0)
        event.source = InputDevice.SOURCE_TOUCHSCREEN
        try { check(ui.injectInputEvent(event, true)) } finally { event.recycle() }
    }
    send(MotionEvent.ACTION_DOWN, 0f)
    if (hold) SystemClock.sleep(ViewConfiguration.getLongPressTimeout().toLong() + 150)
    for (step in 1..12) {
        SystemClock.sleep(16)
        send(MotionEvent.ACTION_MOVE, step / 12f)
    }
    try { beforeUp() } finally { send(MotionEvent.ACTION_UP, 1f) }
}

internal fun await(description: String, ready: () -> Boolean) {
    val end = SystemClock.elapsedRealtime() + when (description) {
        "scroll fixtures saved" -> 90_000L
        "settled native credential editor" -> 40_000L
        else -> 20_000L
    }
    do {
        if (ready()) return
        SystemClock.sleep(100)
    } while (SystemClock.elapsedRealtime() < end)
    throw AssertionError("Timed out waiting for $description")
}

private fun key(ui: UiAutomation, code: Int) {
    val down = SystemClock.uptimeMillis()
    for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
        val event = KeyEvent(down, SystemClock.uptimeMillis(), action, code, 0, 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_KEYBOARD)
        check(ui.injectInputEvent(event, true)) { "Could not deliver test key event" }
    }
}

private val credentialPackages = setOf("android", "com.android.systemui", "com.android.settings")

private fun click(node: AccessibilityNodeInfo): Boolean {
    var button: AccessibilityNodeInfo? = node
    while (button != null && !button.isClickable) button = button.parent
    return button?.performAction(AccessibilityNodeInfo.ACTION_CLICK) == true
}

/** Drive the actual BiometricPrompt credential editor, not the lock screen, status bar or IME window. */
private class NativeCredential(private val ui: UiAutomation, private val guard: KeyguardManager) {
    private data class Surface(val window: Int, val editor: AccessibilityNodeInfo, val bounds: Rect)
    private var title = ""
    private var selectedWindow = -1
    private var clickedFallback = false
    private var stable = false
    private var received = false
    private var delivery = "NONE"
    private var confirmation = "NONE"
    private var observed = "NONE"
    private var seenEditor = false
    private var seenFocus = false

    // Some SystemUI Compose windows expose their title only by traversing the current
    // accessibility tree. A text-search query against the cached root can miss it.
    fun shows(expectedTitle: String): Boolean {
        if (guard.isDeviceLocked) return false
        if (android.os.Build.VERSION.SDK_INT >= 33) ui.clearCache()
        fun named(node: AccessibilityNodeInfo): Boolean {
            if (node.isVisibleToUser && !node.isPassword && !node.isEditable &&
                (node.text ?: node.contentDescription)?.toString()==expectedTitle) return true
            for (i in 0 until node.childCount) if (node.getChild(i)?.let(::named)==true) return true
            return false
        }
        return ui.windows.any { window ->
            if (!window.isFocused) return@any false
            val root=window.root ?: return@any false
            root.packageName?.toString() in credentialPackages && named(root)
        }
    }

    private fun surface(selectFallback: Boolean = false): Surface? {
        observed = "NONE"
        if (guard.isDeviceLocked) { observed = "KEYGUARD"; return null }
        // A system window can replace the initially visible, unfocused credential editor.
        // Avoid holding UiAutomation's cached window or child nodes across a transition.
        if (selectFallback && android.os.Build.VERSION.SDK_INT >= 33) ui.clearCache()
        val windows = ui.windows.filter {
            (it.isFocused || it.isActive) &&
                (it.type == AccessibilityWindowInfo.TYPE_APPLICATION || it.type == AccessibilityWindowInfo.TYPE_SYSTEM)
        }.sortedByDescending { it.isFocused }
        for (window in windows) {
            if (selectedWindow != -1 && selectedWindow != window.id) continue
            val root = window.root ?: continue
            val system = root.packageName?.toString() in credentialPackages
            if (window.isFocused || observed == "NONE") observed = if (system) "SYSTEM" else "OTHER"
            if (!system) continue
            var named = false
            var credentialLayout = false
            var choice: AccessibilityNodeInfo? = null
            var editor: AccessibilityNodeInfo? = null
            val nodes = ArrayDeque<AccessibilityNodeInfo>()
            nodes.add(root)
            while (nodes.isNotEmpty()) {
                val node = nodes.removeFirst()
                val id = node.viewIdResourceName.orEmpty().substringAfterLast('/')
                if (node.isVisibleToUser && node.isEnabled) {
                    if (node.isEditable && (node.isPassword || id == "lockPassword")) {
                        editor = node
                    } else if (!node.isPassword && !node.isEditable) {
                        val label = (node.text ?: node.contentDescription)?.toString().orEmpty()
                        if (label == title) named = true
                        if (id == "auth_credential_input" || id == "auth_credential_header") credentialLayout = true
                        if (label.equals("Use PIN", true) || label.equals("Use screen lock", true) ||
                            label.equals("Use device credential", true)) choice = node
                    }
                }
                for (i in 0 until node.childCount) node.getChild(i)?.let(nodes::addLast)
            }
            val field = editor
            if (field != null && (named || credentialLayout && field.viewIdResourceName.orEmpty().endsWith("/lockPassword"))) {
                if (!field.refresh() || !field.isVisibleToUser || !field.isEnabled || !field.isEditable) continue
                val bounds = Rect().also(field::getBoundsInScreen)
                if (!bounds.isEmpty) {
                    seenEditor = true
                    if (field.isFocused) seenFocus = true
                    return Surface(window.id, field, bounds)
                }
            }
            if (selectFallback && named && !clickedFallback && choice != null) {
                clickedFallback = click(choice)
            }
        }
        return null
    }

    // API 37 AOSP presents a Compose number pad with no editable password node.
    // Restricted to the synthetic, x86_64 test application on this disposable AVD.
    private fun enterAvdPad(pin: ByteArray): Boolean {
        if (android.os.Build.VERSION.SDK_INT != 37 ||
            android.os.Build.SUPPORTED_ABIS.first() != "x86_64" ||
            !android.os.Build.MODEL.contains("Android SDK built for x86_64") ||
            InstrumentationRegistry.getInstrumentation().targetContext.packageName !=
                "com.nullxoid.android.edge.testbuild") return false
        data class Pad(val id: Int, val buttons: Map<Char,AccessibilityNodeInfo>, val submit: AccessibilityNodeInfo)
        fun pad(): Pad? {
            if (guard.isDeviceLocked) return null
            ui.clearCache()
            for (window in ui.windows) {
                if (!window.isFocused || (selectedWindow != -1 && selectedWindow != window.id)) continue
                val root = window.root ?: continue
                if (root.packageName?.toString() != "com.android.systemui") continue
                var named=false
                var submit: AccessibilityNodeInfo?=null
                val buttons=mutableMapOf<Char,AccessibilityNodeInfo>()
                fun visit(n: AccessibilityNodeInfo, onPad: Boolean) {
                    val id=n.viewIdResourceName.orEmpty().substringAfterLast('/')
                    val inside=onPad || id=="cred_pin_pad"
                    if (n.isVisibleToUser && n.isEnabled) {
                        if (id=="title" && n.text?.toString()==title) named=true
                        if (inside && id=="key_enter" && n.isClickable) submit=n
                        if (inside && n.className?.toString()=="android.widget.TextView") {
                            val digit=n.text?.toString()?.singleOrNull()
                            if (digit!=null && digit in '0'..'9') buttons[digit]=n
                        }
                    }
                    for (i in 0 until n.childCount) n.getChild(i)?.let { visit(it,inside) }
                }
                visit(root,false)
                if (named && buttons.size==10 && submit!=null) return Pad(window.id,buttons,checkNotNull(submit))
            }
            return null
        }
        val deadline=SystemClock.elapsedRealtime()+6000
        while (SystemClock.elapsedRealtime()<deadline) {
            val panel=pad()
            if (panel==null) { SystemClock.sleep(150); continue }
            selectedWindow=panel.id
            SystemClock.sleep(450)
            checkNotNull(pad())
            stable=true
            delivery="PAD"
            for (digit in pin) {
                val current=checkNotNull(pad())
                check(click(current.buttons.getValue(digit.toInt().toChar())))
                SystemClock.sleep(130)
            }
            received=true
            val current=pad()
            if (current!=null) {
                confirmation="PAD"
                check(click(current.submit))
            }
            await("native credential pad dismissed") { pad()==null }
            return true
        }
        return false
    }


    fun enter(expectedTitle: String, pin: ByteArray) {
        title = expectedTitle
        selectedWindow = -1
        seenEditor = false
        seenFocus = false
        clickedFallback = false
        stable = false
        received = false
        delivery = "NONE"
        confirmation = "NONE"
        if (enterAvdPad(pin)) return
        var previous: Pair<Int, Rect>? = null
        var settledAt = 0L
        var focusedAt = 0L
        var requested = false
        var clicked = false
        var ready: Surface? = null
        await("settled native credential editor") {
            val panel = surface(selectFallback = true)
            val now = SystemClock.elapsedRealtime()
            if (panel == null) {
                previous = null
                focusedAt = 0L
                return@await false
            }
            val geometry = panel.window to panel.bounds
            if (geometry != previous) {
                previous = geometry
                settledAt = now
                focusedAt = 0L
                requested = false
                clicked = false
            }
            if (!panel.editor.isFocused) {
                // Let SystemUI finish its entrance animation before asking for input focus.
                // Target only the verified editor; never tap remembered screen coordinates.
                focusedAt = 0L
                if (!requested && now - settledAt >= 750) {
                    requested = true
                    panel.editor.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
                } else if (requested && !clicked && now - settledAt >= 1500 && panel.editor.isClickable) {
                    clicked = true
                    panel.editor.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                }
                return@await false
            }
            if (focusedAt == 0L) focusedAt = now
            if (now - focusedAt < 500L) return@await false
            ready = panel
            true
        }
        val panel = requireNotNull(ready)
        selectedWindow = panel.window
        stable = true
        val changedTo = AtomicInteger(-1)
        ui.setOnAccessibilityEventListener { event ->
            if (event.windowId == selectedWindow && event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED) {
                // Character counts are enough to acknowledge delivery; never read or retain event text.
                val source = event.source
                if (source?.isEditable == true && source.viewIdResourceName == panel.editor.viewIdResourceName) {
                    changedTo.set(event.fromIndex + event.addedCount)
                }
            }
        }
        try {
            val setText = AccessibilityNodeInfo.AccessibilityAction.ACTION_SET_TEXT.id
            if (panel.editor.actionList.any { it.id == setText }) {
                delivery = "EDITOR"
                val chars = CharArray(pin.size) { pin[it].toInt().toChar() }
                val args = Bundle().apply {
                    putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, CharBuffer.wrap(chars))
                }
                try {
                    check(panel.editor.performAction(setText, args)) { "System credential editor rejected input" }
                } finally { args.clear(); chars.fill('\u0000') }
            } else {
                delivery = "KEYS"
                for (i in pin.indices) {
                    val current = surface()
                    check(current?.editor?.isFocused == true)
                    key(ui, KeyEvent.KEYCODE_0 + pin[i].toInt() - 48)
                    await("credential key delivered") {
                        changedTo.get() == i + 1 || surface()?.editor?.textSelectionEnd == i + 1
                    }
                }
            }
            await("credential field accepted input") {
                changedTo.get() == pin.size || surface()?.editor?.textSelectionEnd == pin.size
            }
            received = true
        } finally { ui.setOnAccessibilityEventListener(null) }

        // Some device policies auto-confirm. Once the editor is gone, never send a stray Enter.
        val field = surface()?.editor
        if (field == null) {
            confirmation = "CLOSED"
            return
        }
        check(field.isFocused)
        val ime = AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id
        if (field.actionList.any { it.id == ime }) {
            confirmation = "IME"
            check(field.performAction(ime)) { "System credential editor rejected confirmation" }
        } else {
            confirmation = "KEY"
            key(ui, KeyEvent.KEYCODE_ENTER)
        }
        await("native credential window dismissed") { surface() == null }
    }

    fun diagnostic(): String {
        val present = title.isNotEmpty() && runCatching { surface() != null }.getOrDefault(false)
        return "EDGE_CREDENTIAL stable=$stable received=$received method=$delivery confirm=$confirmation visible=$present " +
            "EDGE_PROMPT top=$observed editor=$seenEditor focused=$seenFocus fallback=$clickedFallback"
    }
}
