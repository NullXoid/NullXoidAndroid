package com.nullxoid.android.edge

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
    val pending=upNext(agenda.items,week.priorities,now)
    val next=pending.firstOrNull()
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        FilledTonalButton({ui.showNext=true},Modifier.weight(1f),enabled=enabled){Text("Review day")}
        OutlinedButton({ui.showSun=true},Modifier.weight(1f),enabled=enabled){Text("Daylight")}
    }
    if(agenda.items.isNotEmpty()) Text("${pending.size} open · ${agenda.items.size-pending.size} done"+
        (next?.let { "  ·  Up next · "+it.title } ?: ""),maxLines=2,
        overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis,style=MaterialTheme.typography.bodyMedium)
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

@OptIn(ExperimentalLayoutApi::class)
@Composable internal fun PrioritySheet(ui: CalendarState,agenda: Agenda,week: CalendarWeek,now: LocalDateTime,enabled: Boolean) {
    val pending=upNext(agenda.items,week.priorities,now)
    val done=agenda.items.filter { it.done }
    CalendarDialog("Review day",{ui.showNext=false}) {
        LazyColumn(Modifier.fillMaxSize(),state=ui.reviewList,contentPadding=PaddingValues(vertical=12.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            item {
                Text(ui.day.calendarLabel(),style=MaterialTheme.typography.titleLarge)
                Text("${pending.size} open · ${done.size} completed",color=MaterialTheme.colorScheme.primary)
                if(agenda.overnight.isNotEmpty()) Text("Overnight activities count on their start date.",
                    style=MaterialTheme.typography.bodySmall)
                if(pending.isEmpty()) Text("No open plans on this date.")
            }
            items(pending,key={it.id}) { item ->
                val pinned=item.id in week.priorities
                val reason=item.moveLimit(week.timer)
                Surface(color=MaterialTheme.colorScheme.surfaceContainer,shape=MaterialTheme.shapes.large) {
                    Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text((if(pinned)"Priority · " else "")+(if(item.overdue(now))"Overdue · " else "")+
                            (if(item.task)"Task · " else "Activity · ")+item.clockLabel(),
                            style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                        Text(item.title,style=MaterialTheme.typography.titleMedium)
                        if(reason!=null) Text(reason,style=MaterialTheme.typography.bodySmall)
                        FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            if(reason==null) FilledTonalButton({ui.controller.move(item)},enabled=enabled) { Text("Move") }
                            TextButton({
                                ui.showNext=false
                                if(item.task) ui.openTask(item.taskRef()) else ui.editing=PlanEdit(item)
                            },enabled=enabled){Text("Open")}
                            TextButton({
                                ui.controller.calendarWrite("Order updated."){it.prioritize(item,!pinned)}
                            },enabled=enabled){Text(if(pinned)"Remove priority" else "Prioritize")}
                        }
                    }
                }
            }
            if(done.isNotEmpty()) item { Text("Completed",style=MaterialTheme.typography.titleMedium) }
            items(done,key={it.id}) { item ->
                Text(item.title+" · "+item.clockLabel(),color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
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
