package com.nullxoid.android.edge.vault

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.os.SystemClock
import android.view.WindowInsets
import android.view.WindowManager
import android.view.accessibility.AccessibilityWindowInfo
import android.view.inspector.WindowInspector
import androidx.test.platform.app.InstrumentationRegistry
import com.nullxoid.android.edge.EdgeActivity
import java.io.File
import java.util.concurrent.atomic.AtomicReference

/** Only the disposable test APK has this code. No window flags are changed. */
internal fun captureSyntheticScreen(activity: EdgeActivity, name: String) {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    val context = instrumentation.targetContext
    check(context.packageName == "com.nullxoid.android.edge.testbuild")
    val themed = setOf("tray", "reply", "memory", "memory-review", "memory-detail", "journal", "menu", "discuss", "calendar", "week", "editor", "editor-ime", "composer-ime", "fast-scroll")
    check(name in setOf("return-habits","return-settings","return-journal","ask-missing","ask-found","unlock","climb","recovery","reflection","day-review","move-preview","move-review","universe","universe-detail","moved","timeline", "timeline-open", "timeline-now", "conflict", "connections", "amoled", "amoled-menu", "amoled-tray", "journal-links", "linked-review", "locked", "history", "titles", "agenda", "review", "match", "search", "milestone-day", "confirmed") ||
        name.removePrefix("alternate-") in themed)
    val result = AtomicReference<Bitmap>()
    val keyboard = Rect()
    val origin = IntArray(2)
    instrumentation.runOnMainSync {
        check(activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE != 0)
        val view = activity.window.decorView
        view.getLocationOnScreen(origin)
        val picture = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(picture)
        view.draw(canvas)
        for (overlay in WindowInspector.getGlobalWindowViews()) {
            if (overlay === view || !overlay.isShown || overlay.context.packageName != activity.packageName) continue
            val at = IntArray(2).also(overlay::getLocationOnScreen)
            canvas.save()
            canvas.translate((at[0] - origin[0]).toFloat(), (at[1] - origin[1]).toFloat())
            overlay.draw(canvas)
            canvas.restore()
        }
        if (name.endsWith("-ime")) {
            val insets = checkNotNull(view.rootWindowInsets)
            check(insets.isVisible(WindowInsets.Type.ime()))
            val height = insets.getInsets(WindowInsets.Type.ime()).bottom
            check(height > 0)
            keyboard.set(0, view.height - height, view.width, view.height)
            keyboard.offset(origin[0], origin[1])
        }
        result.set(picture)
    }
    val image = result.get()
    try {
        if (!keyboard.isEmpty) {
            // The soft keyboard belongs to Android. Add only the visible IME intersection
            // during synthetic writing, never a credential prompt, system bar or raw screenshot.
            val ui = instrumentation.uiAutomation
            // Insets can precede publication of the IME accessibility window on a busy emulator.
            // Require a visible, overlapping IME before capture, even after a delayed transition.
            val deadline = SystemClock.elapsedRealtime() + 5000
            while (true) {
                val match = ui.windows.firstOrNull { window ->
                    window.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD &&
                        Rect.intersects(keyboard, Rect().also(window::getBoundsInScreen))
                }
                if (match != null) {
                    check(keyboard.intersect(Rect().also(match::getBoundsInScreen)))
                    break
                }
                check(SystemClock.elapsedRealtime() < deadline) { "No visible keyboard window for synthetic capture" }
                SystemClock.sleep(80)
            }
            val display = checkNotNull(ui.takeScreenshot())
            try {
                check(keyboard.intersect(0, 0, display.width, display.height))
                val dest = Rect(keyboard).apply { offset(-origin[0], -origin[1]) }
                val pixels = if (display.config == Bitmap.Config.HARDWARE)
                    checkNotNull(display.copy(Bitmap.Config.ARGB_8888, false)) else display
                try { Canvas(image).drawBitmap(pixels, keyboard, dest, null) }
                finally { if (pixels !== display) pixels.recycle() }
            } finally { display.recycle() }
        }
        val directory = File(context.filesDir, "screens").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    } finally { image.recycle() }
}
