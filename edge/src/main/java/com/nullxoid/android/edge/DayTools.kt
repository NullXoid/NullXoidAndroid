package com.nullxoid.android.edge

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*
import java.time.*

internal fun PlanItem.orderMinute() = (if(task) end else start).takeIf { it>=0 } ?: 1440
internal fun upNext(items: List<PlanItem>, pins: Set<String>, now: LocalDateTime) =
    items.filterNot { it.done }.sortedWith(compareByDescending<PlanItem>{it.id in pins}
        .thenByDescending { it.overdue(now) }.thenBy { it.day }.thenBy { it.orderMinute() }
        .thenByDescending { it.task }.thenBy { it.id })

@Composable internal fun DayTools(ui: CalendarState,week: CalendarWeek,agenda: Agenda,now: LocalDateTime,enabled: Boolean) {
    val next=upNext(agenda.items,week.priorities,now).firstOrNull()
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        OutlinedButton({ui.showNext=true},Modifier.weight(1f),enabled=enabled){Text("Up next")}
        OutlinedButton({ui.showSun=true},Modifier.weight(1f),enabled=enabled){Text("Daylight")}
    }
    if(next!=null) Text("Up next · "+next.title+" · "+next.clockLabel(),style=MaterialTheme.typography.bodyMedium)
    week.place?.let { place ->
        val events=remember(ui.day,place) { Solar.times(ui.day,place) }
        Text("Approximate · "+place.zone,style=MaterialTheme.typography.labelSmall)
        val full=LocalFullClock.current
        for(pair in SunEvent.entries.chunked(2)) {
            Text(pair.joinToString("     ") { event ->
                event.label+" "+(events[event]?.let{displayMinute(it.hour*60+it.minute,full)} ?: "—")
            },style=MaterialTheme.typography.bodyMedium)
        }
        if(events.size<4) Text("— No crossing found on this date.",style=MaterialTheme.typography.bodySmall)
    }
}

@Composable internal fun PrioritySheet(ui: CalendarState,agenda: Agenda,week: CalendarWeek,now: LocalDateTime,enabled: Boolean) {
    CalendarSheet("Up next · "+ui.day.calendarLabel(),{ui.showNext=false}) {
        Text("For this day, your priorities come first, then overdue tasks, then due and start times. Unscheduled items follow.")
        val sorted=upNext(agenda.items,week.priorities,now)
        if(sorted.isEmpty()) Text("No open tasks or activities on this date.")
        for(item in sorted) {
            val pinned=item.id in week.priorities
            Text(item.title,style=MaterialTheme.typography.titleMedium)
            Text((if(pinned)"Priority · " else "")+(if(item.overdue(now))"Overdue · " else "")+
                (if(item.task)"Task · " else "Activity · ")+item.clockLabel())
            Row {
                TextButton({
                    ui.showNext=false
                    if(item.task) ui.openTask(item.taskRef()) else ui.editing=PlanEdit(item)
                },enabled=enabled){Text("Open")}
                TextButton({
                    ui.controller.calendarWrite("Order updated."){it.prioritize(item,!pinned)}
                },enabled=enabled){Text(if(pinned)"Remove priority" else "Prioritize")}
            }
            HorizontalDivider()
        }
    }
}

@Composable internal fun SunPreview(day: LocalDate, rule: SunRule, place: SolarPlace?) {
    val time=remember(day,rule,place){ rule.resolve(day,place) }
    Text(rule.label+" · "+if(time==null) "Unavailable · Choose a time manually" else
        time.toLocalDate().calendarLabel()+" · "+displayMinute(time.hour*60+time.minute,LocalFullClock.current)+" · "+time.zone.id)
}

@Composable internal fun PlaceEditor(ui: CalendarState, initial: SolarPlace?, vault: VaultView) {
    var lat by remember { mutableStateOf(initial?.lat?.toString().orEmpty()) }
    var lon by remember { mutableStateOf(initial?.lon?.toString().orEmpty()) }
    var zone by remember { mutableStateOf(initial?.zone ?: ZoneId.systemDefault().id) }
    var twilight by remember { mutableIntStateOf(initial?.twilight ?: 6) }
    val valid=remember(lat,lon,zone,twilight) { runCatching {
        SolarPlace(lat.trim().toDouble(),lon.trim().toDouble(),zone.trim(),twilight)
    }.getOrNull() }
    val enabled=!vault.busy
    CalendarSheet("Local daylight",{ui.showSun=false}) {
        Text("Enter coordinates manually. They stay in the vault. Times are approximate and assume a level horizon.")
        PrivateField("Latitude · −90 to 90",lat,false,enabled,24,1){lat=it}
        PrivateField("Longitude · West is negative",lon,false,enabled,24,1){lon=it}
        PrivateField("Time zone · e.g. America/New_York",zone,false,enabled,128,1){zone=it}
        TextButton({zone=ZoneId.systemDefault().id},enabled=enabled){Text("Use device time zone")}
        val names=mapOf(6 to "Civil",12 to "Nautical",18 to "Astronomical")
        CalendarChoice("Dawn and dusk",names.getValue(twilight),enabled){ close ->
            for((degrees,name) in names) TextButton({twilight=degrees;close()}){Text(name+" · −"+degrees+"°")}
        }
        Text("Sunrise and sunset use −0.833°. Calendar stores the reviewed local clock time. Existing plans stay unchanged.")
        if(valid==null) Text("Enter decimal coordinates and a recognized time zone.")
        Button({ui.controller.calendarWrite("Daylight saved.",{ui.showSun=false}){it.savePlace(valid)}},
            enabled=enabled && valid!=null){Text("Save location")}
        if(initial!=null) TextButton({ui.controller.calendarWrite("Location removed.",{ui.showSun=false}){it.savePlace(null)}},
            enabled=enabled){Text("Remove location and stop resolving solar times")}
    }
}
