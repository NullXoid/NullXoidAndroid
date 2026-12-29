package com.nullxoid.android.edge

import android.app.TimePickerDialog
import android.content.Context
import android.text.format.DateFormat
import android.view.WindowManager
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

internal fun VaultController.bootNumber() = runCatching {
    android.provider.Settings.Global.getInt(app.contentResolver,android.provider.Settings.Global.BOOT_COUNT,-1)
}.getOrDefault(-1)

internal enum class ClockMode(val label: String) { AUTO("Automatic · System"), TWELVE("12-hour AM/PM"), FULL("24-hour") }
internal val LocalFullClock = staticCompositionLocalOf { true }
internal val LocalDateLink = staticCompositionLocalOf<(LocalDate) -> Unit> { {} }
private val LocalMode = staticCompositionLocalOf { mutableStateOf(ClockMode.AUTO) }
internal val LocalTimer = staticCompositionLocalOf<SessionTimer?> { null }
internal val LocalTimerLink = staticCompositionLocalOf<() -> Unit> { {} }

@Composable
internal fun FieldShell(controller: VaultController, view: VaultView, date: (LocalDate) -> Unit,
                        showTimer: () -> Unit, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val mode = remember { mutableStateOf(ClockMode.entries.getOrNull(
        context.getSharedPreferences("appearance", Context.MODE_PRIVATE).getInt("clock",0)) ?: ClockMode.AUTO) }
    val full = when(mode.value) {
        ClockMode.AUTO -> DateFormat.is24HourFormat(context)
        ClockMode.TWELVE -> false
        ClockMode.FULL -> true
    }
    val appearance=remember(context) { context.getSharedPreferences("appearance",Context.MODE_PRIVATE) }
    var covered by remember(appearance) { mutableStateOf(appearance.getBoolean("coverCalendar",false)) }
    DisposableEffect(appearance) {
        val listener=android.content.SharedPreferences.OnSharedPreferenceChangeListener { prefs,key ->
            if(key=="coverCalendar" || key==null)covered=prefs.getBoolean("coverCalendar",false)
        }
        appearance.registerOnSharedPreferenceChangeListener(listener)
        onDispose { appearance.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var timer by remember(view.epoch, view.phase, covered) { mutableStateOf<SessionTimer?>(null) }
    LaunchedEffect(view.epoch, view.phase, view.journalVersion, covered) {
        if (!covered && view.allowsChat()) try {
            timer = controller.readForScreen { store, _ -> store.currentTimer()?.checkedBoot(controller.bootNumber()) }
        } catch (stop: CancellationException) { throw stop } catch (_: Exception) { timer=null }
    }
    CompositionLocalProvider(LocalFullClock provides full, LocalMode provides mode, LocalDateLink provides date,
        LocalTimer provides timer.takeIf { !covered && view.allowsChat() }, LocalTimerLink provides showTimer, content=content)
}

@Composable
internal fun ClockSettings() {
    val mode = LocalMode.current
    val context = LocalContext.current
    val privacy=remember { context.getSharedPreferences("appearance",Context.MODE_PRIVATE) }
    var cover by remember { mutableStateOf(privacy.getBoolean("coverCalendar",false)) }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text("Hide calendar details until I reveal them",Modifier.weight(1f))
        Switch(cover,{cover=it;privacy.edit().putBoolean("coverCalendar",it).apply()},
            Modifier.semantics {contentDescription="Hide calendar details"})
    }
    Text("Time format", style=MaterialTheme.typography.titleMedium)
    ClockMode.entries.forEach { option ->
        Row(Modifier.fillMaxWidth().heightIn(min=48.dp).selectable(mode.value==option, role=Role.RadioButton) {
            mode.value=option
            context.getSharedPreferences("appearance",Context.MODE_PRIVATE).edit().putInt("clock",option.ordinal).apply()
        },verticalAlignment=Alignment.CenterVertically) {
            RadioButton(selected=mode.value==option, onClick=null)
            Text(option.label, Modifier.padding(start=12.dp))
        }
    }
}

internal fun displayMinute(minute: Int, full: Boolean): String {
    if (minute < 0) return ""
    if (full) return PlanTime.clock(minute)
    return LocalTime.of(minute/60,minute%60).format(DateTimeFormatter.ofPattern("h:mm a",Locale.US))
}

@Composable internal fun PlanItem.clockLabel(): String = time.clockLabel(day,task)
@Composable internal fun PlanTime.clockLabel(day: LocalDate, task: Boolean=false): String {
    val full = LocalFullClock.current
    val label = if (task) taskLabel() else activityLabel(day)
    return if (full) label else Regex("[0-9]{2}:[0-9]{2}").replace(label) {
        displayMinute(checkNotNull(PlanTime.minute(it.value)),false)
    }
}

@Composable
internal fun TimeEntry(label: String, value: String, enabled: Boolean, change: (String) -> Unit) {
    val context = LocalContext.current
    val full = LocalFullClock.current
    var picking by remember { mutableStateOf(false) }
    val minute = PlanTime.minute(value) ?: -1
    OutlinedButton({picking=true},Modifier.fillMaxWidth(),enabled=enabled) {
        Text(label+" · "+if(minute<0) "Set time" else displayMinute(minute,full))
    }
    if (picking && enabled) DisposableEffect(context,full) {
        val start = if(minute<0) 540 else minute
        val dialog = TimePickerDialog(context, { _,hour,min ->
            change(PlanTime.clock(hour*60+min)); picking=false
        },start/60,start%60,full)
        dialog.setTitle(label)
        dialog.setButton(android.content.DialogInterface.BUTTON_NEUTRAL,"Clear") { _,_ -> change(""); picking=false }
        dialog.setOnDismissListener { picking=false }
        dialog.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        dialog.show()
        onDispose { dialog.dismiss() }
    }
}

@Composable
internal fun TimerShortcut() {
    val timer=LocalTimer.current ?: return
    val open=LocalTimerLink.current
    var tick by remember(timer){mutableLongStateOf(android.os.SystemClock.elapsedRealtime())}
    LaunchedEffect(timer) { while(timer.running){ tick=android.os.SystemClock.elapsedRealtime(); delay(1000) } }
    val now=System.currentTimeMillis()
    TextButton(open, Modifier.fillMaxWidth().heightIn(min=48.dp)) {
        Text(if(timer.uncertain || timer.interrupted(tick,now)) "Interrupted timer · Review" else
            (if(timer.running)"Timer running" else "Timer paused")+" · "+timerText(timer.elapsed(tick,now))+"  ›")
    }
}

internal fun timerText(ms: Long) = String.format(Locale.ROOT,"%02d:%02d:%02d",ms/3600000,ms/60000%60,ms/1000%60)
