package com.nullxoid.android.edge.vault

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Instrumentation
import android.app.KeyguardManager
import android.app.UiAutomation
import android.content.Context
import android.content.Intent
import android.graphics.Rect
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.TextView
import androidx.compose.ui.node.RootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import com.nullxoid.android.edge.EdgeActivity
import com.nullxoid.android.edge.EdgeApplication
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Present on M3. The same instrumentation helper can run the original M2 app and its journal. */
internal class ScreenChatProbe(val empty: () -> Boolean, val ready: () -> Boolean,
                               val edit: () -> Unit, val saved: () -> Boolean)

/** Exercise the real activity lifecycle, controller and Android credential UI on an English test AVD. */
internal fun verifyPromptAndLock(context: Context, credential: File, entry: String, draft: String, chat: ScreenChatProbe? = null) {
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
    val entered = CountDownLatch(1)
    val finishWork = CountDownLatch(1)
    val result = AtomicReference<Boolean?>()
    try {
        check((activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0)
        await("new vault screen") { controller.state.value.phase == VaultPhase.NEW }
        fun unlock(create: Boolean) {
            val caption = if (create) "Set up vault" else "Unlock vault"
            await(caption) { rendered.click(caption) }
            submitDevicePin(ui, pin)
            await("visible unlocked vault") { controller.unlocked.value && controller.state.value.phase == VaultPhase.OPEN }
        }
        unlock(create = true)
        if (chat != null) check(chat.empty())
        instrument.runOnMainSync { controller.continueWithoutBackup() }
        await("encrypted recovery acknowledgement") {
            controller.state.value.step == BackupStep.NONE && !controller.state.value.busy
        }
        if (chat != null) await("protected chat loaded", chat.ready)
        instrument.runOnMainSync {
            controller.setTimeout(0)
            controller.draft(null, entry)
            controller.commitEntry()
        }
        await("encrypted entry in the visible journal") { controller.state.value.entries.any { it.body == entry } }
        await("the saved entry rendered in the activity") { rendered.visible(entry) }
        if (chat != null) {
            instrument.runOnMainSync { chat.edit() }
            await("encrypted chat draft saved", chat.saved)
        }
        instrument.runOnMainSync {
            controller.draft(null, draft)
            controller.withUnlockedStore({
                entered.countDown()
                check(finishWork.await(30, TimeUnit.SECONDS))
            }, result::set)
        }
        check(entered.await(10, TimeUnit.SECONDS))
        key(ui, KeyEvent.KEYCODE_HOME)
        await("real Activity.onStop") { controller.state.value.phase == VaultPhase.HIDDEN }
        fun hidden() = !controller.unlocked.value && controller.state.value.let {
            it.entries.isEmpty() && it.draft.body.isEmpty() && it.revealedKey.isEmpty()
        } && chat?.empty() != false
        check(hidden())
        finishWork.countDown()
        await("rejection of the late protected completion") { result.get() != null }
        check(result.get() == false && hidden())

        // Bring the existing task back from the launcher. No test call synthesizes foreground/lock.
        val component = context.packageName + "/" + EdgeActivity::class.java.name
        ParcelFileDescriptor.AutoCloseInputStream(ui.executeShellCommand("am start -W --activity-single-top -n $component"))
            .use { it.readBytes() }
        await("locked screen on return") { controller.state.value.phase == VaultPhase.LOCKED }
        check(hidden())
        await("rendered lock screen with private text removed") { rendered.lockPanel(entry, draft) }
        unlock(create = false)
        check(controller.state.value.entries.any { it.body == entry } && controller.state.value.draft.body == draft)
        if (chat != null) await("protected chat draft restored", chat.saved)

        // Android delivers ACTION_SCREEN_OFF to the production receiver. The UI must drop its
        // private view even with the normal 60s timeout restored.
        instrument.runOnMainSync { controller.setTimeout(60) }
        key(ui, KeyEvent.KEYCODE_SLEEP)
        await("screen-off lock and redacted view") { guard.isDeviceLocked && hidden() }
    } catch (error: AssertionError) {
        // Only report categorical window state. No labels, hierarchy dump, note or credential leaves this process.
        throw AssertionError(rendered.diagnostic(controller.state.value.phase.name), error)
    } finally {
        finishWork.countDown()
        pin.fill(0)
        instrument.runOnMainSync { activity.finishAndRemoveTask() }
    }
}

/** Query the backing Compose view on the main thread as the official Compose test API does. */
private class RenderedVault(private val instrument: Instrumentation) {
    private fun <T> inspect(block: (List<View>, List<SemanticsNode>) -> T): T {
        val result = AtomicReference<T>()
        instrument.runOnMainSync {
            val views = mutableListOf<View>()
            fun collect(view: View) {
                views += view
                if (view is ViewGroup) for (i in 0 until view.childCount) collect(view.getChildAt(i))
            }
            ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED)
                .filterIsInstance<EdgeActivity>().filter { it.hasWindowFocus() }.forEach { collect(it.window.decorView) }
            val nodes = mutableListOf<SemanticsNode>()
            fun visit(node: SemanticsNode) { nodes += node; node.children.forEach(::visit) }
            views.filterIsInstance<RootForTest>().forEach { visit(it.semanticsOwner.rootSemanticsNode) }
            result.set(block(views, nodes))
        }
        return result.get()
    }

    private fun texts(node: SemanticsNode) = node.config.getOrNull(SemanticsProperties.Text).orEmpty()
    private fun shown(node: SemanticsNode) = !node.boundsInWindow.isEmpty
    fun click(caption: String): Boolean = inspect { _, nodes ->
        nodes.filter { shown(it) && texts(it).any { text -> text.text == caption } }.any { label ->
            var button: SemanticsNode? = label
            var pressed = false
            while (button != null && !pressed) {
                pressed = button.config.getOrNull(SemanticsActions.OnClick)?.action?.invoke() == true
                button = button.parent
            }
            pressed
        }
    }
    fun visible(text: String): Boolean = inspect { _, nodes ->
        nodes.any { shown(it) && texts(it).any { s -> s.text.contains(text) } }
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

private fun await(description: String, ready: () -> Boolean) {
    val end = SystemClock.elapsedRealtime() + 20_000L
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

private fun tap(ui: UiAutomation, bounds: Rect) {
    val down = SystemClock.uptimeMillis()
    for (action in listOf(MotionEvent.ACTION_DOWN, MotionEvent.ACTION_UP)) {
        val event = MotionEvent.obtain(down, SystemClock.uptimeMillis(), action,
            bounds.exactCenterX(), bounds.exactCenterY(), 0)
        try {
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            check(ui.injectInputEvent(event, true)) { "System credential control was unavailable" }
        } finally { event.recycle() }
    }
}

private fun systemRoots(ui: UiAutomation): List<AccessibilityNodeInfo> =
    (listOfNotNull(ui.rootInActiveWindow) + ui.windows.filter { it.isFocused || it.isActive }.mapNotNull { it.root })
        .filter { it.packageName?.toString() in credentialPackages }

private fun submitDevicePin(ui: UiAutomation, pin: ByteArray) {
    // Inject digits only into a system-owned credential view. Never read passwords from nodes.
    val keypad = mutableMapOf<Int, Rect>()
    var enter: Rect? = null
    await("native system credential prompt") {
        keypad.clear()
        enter = null
        val nodes = ArrayDeque<AccessibilityNodeInfo>()
        nodes.addAll(systemRoots(ui))
        var pinView = false
        while (nodes.isNotEmpty()) {
            val node = nodes.removeFirst()
            val cls = node.className?.toString().orEmpty()
            val label = if (node.isPassword) "" else
                (node.text ?: node.contentDescription)?.toString().orEmpty()
            val id = node.viewIdResourceName.orEmpty()
            val suffix = id.substringAfterLast('/').lowercase()
            val number = Regex("(?:key|digit|num)_?([0-9])").matchEntire(suffix)?.groupValues?.get(1)
                ?: label.trim().takeIf { it.length == 1 && it[0] in '0'..'9' }
            val bounds = Rect().also { node.getBoundsInScreen(it) }
            if (!bounds.isEmpty) {
                if (number != null) keypad.putIfAbsent(number.toInt(), bounds)
                if (suffix in listOf("key_enter", "keyenter", "enter_key", "confirm_button") ||
                    label.equals("Enter", true) || label.equals("OK", true)) enter = bounds
            }
            if (node.isPassword || cls.endsWith("EditText") || cls.endsWith("PasswordTextView") ||
                id.endsWith("/pinEntry") || id.endsWith("/lockPassword") ||
                label.contains("enter", true) && label.contains("PIN", true)) pinView = true
            if (label.equals("Use PIN", true) || label.equals("Use screen lock", true) ||
                label.equals("Use device credential", true)) {
                if (click(node)) return@await false
            }
            for (index in 0 until node.childCount) node.getChild(index)?.let(nodes::addLast)
        }
        pinView || keypad.size == 10
    }
    for (digit in pin) {
        check(systemRoots(ui).isNotEmpty())
        val number = digit.toInt() - 48
        if (keypad.size == 10) tap(ui, requireNotNull(keypad[number]))
        else key(ui, KeyEvent.KEYCODE_0 + number)
    }
    if (systemRoots(ui).isNotEmpty()) {
        enter?.let { tap(ui, it) } ?: key(ui, KeyEvent.KEYCODE_ENTER)
    }
}
