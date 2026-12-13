package com.nullxoid.android.edge.vault

import android.app.KeyguardManager
import android.app.UiAutomation
import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.platform.app.InstrumentationRegistry
import com.nullxoid.android.edge.EdgeActivity
import com.nullxoid.android.edge.EdgeApplication
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** Exercise the real activity lifecycle, controller and Android credential UI on an English test AVD. */
internal fun verifyPromptAndLock(context: Context, credential: File, entry: String, draft: String, chatDraft: String) {
    val instrument = InstrumentationRegistry.getInstrumentation()
    val ui = instrument.uiAutomation
    val pin = credential.readBytes()
    check(credential.delete() && pin.size == 8 && pin.all { it.toInt() in 48..57 })
    val guard = requireNotNull(context.getSystemService(KeyguardManager::class.java))
    check(guard.isDeviceSecure && !guard.isDeviceLocked)
    val intent = Intent(context, EdgeActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    val activity = instrument.startActivitySync(intent) as EdgeActivity
    val edge = activity.application as EdgeApplication
    val controller = edge.vault
    val chat = edge.chat
    val entered = CountDownLatch(1)
    val finishWork = CountDownLatch(1)
    val result = AtomicReference<Boolean?>()
    try {
        check((activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0)
        await("new vault screen") { controller.state.value.phase == VaultPhase.NEW }
        fun unlock(create: Boolean) {
            val caption = if (create) "Set up vault" else "Unlock vault"
            await(caption) {
                val root = ui.rootInActiveWindow ?: return@await false
                root.packageName?.toString() == context.packageName &&
                    root.findAccessibilityNodeInfosByText(caption).any(::click)
            }
            submitDevicePin(ui, pin)
            await("visible unlocked vault") { controller.unlocked.value && controller.state.value.phase == VaultPhase.OPEN }
        }
        unlock(create = true)
        check(chat.state.value.page == null)
        instrument.runOnMainSync { controller.continueWithoutBackup() }
        await("encrypted recovery acknowledgement") {
            controller.state.value.step == BackupStep.NONE && !controller.state.value.busy
        }
        await("protected chat loaded") { chat.state.value.page != null && chat.state.value.draftSaved }
        instrument.runOnMainSync {
            controller.setTimeout(0)
            controller.draft(null, entry)
            controller.commitEntry()
        }
        await("encrypted entry in the visible journal") { controller.state.value.entries.any { it.body == entry } }
        await("the saved entry rendered in the activity") {
            ui.rootInActiveWindow?.let { it.packageName?.toString() == context.packageName && containsPrivateText(it, entry, draft) } == true
        }
        instrument.runOnMainSync { chat.edit(chatDraft) }
        await("encrypted chat draft saved") { chat.state.value.draftSaved && chat.state.value.draft == chatDraft }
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
        } && chat.state.value.let { it.page == null && it.draft.isEmpty() && it.stream.isEmpty() }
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
        await("rendered lock screen with private text removed") {
            val root = ui.rootInActiveWindow ?: return@await false
            root.packageName?.toString() == context.packageName &&
                root.findAccessibilityNodeInfosByText("Unlock vault").isNotEmpty() &&
                !containsPrivateText(root, entry, draft)
        }
        unlock(create = false)
        check(controller.state.value.entries.any { it.body == entry } && controller.state.value.draft.body == draft)
        await("protected chat draft restored") { chat.state.value.draftSaved && chat.state.value.draft == chatDraft }

        // Android delivers ACTION_SCREEN_OFF to the production receiver. The UI must drop its
        // private view even with the normal 60s timeout restored.
        instrument.runOnMainSync { controller.setTimeout(60) }
        key(ui, KeyEvent.KEYCODE_SLEEP)
        await("screen-off lock and redacted view") { guard.isDeviceLocked && hidden() }
    } finally {
        finishWork.countDown()
        pin.fill(0)
        instrument.runOnMainSync { activity.finishAndRemoveTask() }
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

private fun containsPrivateText(node: AccessibilityNodeInfo, entry: String, draft: String): Boolean {
    val text = node.text?.toString().orEmpty()
    if (text.contains(entry) || text.contains(draft)) return true
    return (0 until node.childCount).any {
        node.getChild(it)?.let { child -> containsPrivateText(child, entry, draft) } == true
    }
}

private fun submitDevicePin(ui: UiAutomation, pin: ByteArray) {
    // Inject digits only into a system-owned credential view. Never read passwords from nodes.
    await("native system credential prompt") {
        val root = ui.rootInActiveWindow ?: return@await false
        if (root.packageName?.toString() !in credentialPackages) return@await false
        val nodes = ArrayDeque<AccessibilityNodeInfo>()
        nodes.add(root)
        var pinView = false
        while (nodes.isNotEmpty()) {
            val node = nodes.removeFirst()
            val cls = node.className?.toString().orEmpty()
            val label = if (node.isPassword) "" else
                (node.text ?: node.contentDescription)?.toString().orEmpty()
            val id = node.viewIdResourceName.orEmpty()
            if (node.isPassword || cls.endsWith("EditText") || cls.endsWith("PasswordTextView") ||
                id.endsWith("/pinEntry") || id.endsWith("/lockPassword") ||
                label.contains("enter", true) && label.contains("PIN", true)) pinView = true
            if (label.equals("Use PIN", true) || label.equals("Use screen lock", true) ||
                label.equals("Use device credential", true)) {
                if (click(node)) return@await false
            }
            for (index in 0 until node.childCount) node.getChild(index)?.let(nodes::addLast)
        }
        pinView
    }
    for (digit in pin) {
        check(ui.rootInActiveWindow?.packageName?.toString() in credentialPackages)
        key(ui, KeyEvent.KEYCODE_0 + digit.toInt() - 48)
    }
    if (ui.rootInActiveWindow?.packageName?.toString() in credentialPackages) {
        key(ui, KeyEvent.KEYCODE_ENTER)
    }
}
