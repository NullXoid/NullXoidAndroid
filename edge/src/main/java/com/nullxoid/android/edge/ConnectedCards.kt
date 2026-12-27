package com.nullxoid.android.edge

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*
import kotlinx.coroutines.CancellationException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal val LocalCards = staticCompositionLocalOf<(CardAnchor)->Unit> { {} }

@Composable
private fun ConnectionCard(area: EdgePage?, label: String, value: String, open: (() -> Unit)? = null) {
    var expanded by remember(label,value) { mutableStateOf(false) }
    val colors=MaterialTheme.colorScheme
    Surface(shape=RoundedCornerShape(20.dp),color=colors.surfaceContainer) {
        Row(Modifier.fillMaxWidth().clickable(role=Role.Button,
            onClickLabel=if(open!=null) "Open" else if(expanded) "Collapse" else "Read full text") {
                if(open!=null) open() else expanded=!expanded
            }.padding(16.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            if(area==null) LineIcon(Glyph.LINK,colors.primary)
            else DestinationSymbol(area,colors.primary)
            Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(label,style=MaterialTheme.typography.labelLarge,color=colors.primary)
                Text(value,style=MaterialTheme.typography.bodyLarge,maxLines=if(expanded) Int.MAX_VALUE else 3,
                    overflow=TextOverflow.Ellipsis)
            }
            LineIcon(if(open!=null) Glyph.RIGHT else if(expanded) Glyph.UP else Glyph.DOWN,colors.onSurfaceVariant)
        }
    }
}

@Composable
internal fun ConnectedCards(anchor: CardAnchor, controller: VaultController, state: VaultView, close: ()->Unit,
                            journal: (String)->Unit, calendar: (LocalDate)->Unit, memory: (String)->Unit) {
    val version by controller.searchVersion.collectAsState()
    var showPlans by remember(anchor) { mutableStateOf(anchor is CardAnchor.Plan ||
        !controller.app.getSharedPreferences("appearance",0).getBoolean("coverCalendar",false)) }
    var remove by remember { mutableStateOf<RelatedPlan?>(null) }
    var group by remember(anchor,version,showPlans) { mutableStateOf<CardGroup?>(null) }
    var unavailable by remember(anchor,version,showPlans) { mutableStateOf(false) }
    LaunchedEffect(anchor,version,showPlans) {
        try {
            val result=controller.readForScreen { db,signal -> db.connected(anchor,showPlans,signal) }
            group=result
            result.memories.mapNotNull { it.expiry }.minOrNull()?.let {
                awaitMemoryExpiry(it)
                close()
            }
        } catch(cancel: CancellationException) { throw cancel }
        catch(_: Exception) { unavailable=true }
    }
    CalendarSheet("Connections",close) {
        val data=group
        if(unavailable) Text("This source is no longer available.")
        else if(data==null) LinearProgressIndicator(Modifier.fillMaxWidth())
        else {
            val isJournal=data.entry!=null
            ConnectionCard(if(isJournal) EdgePage.JOURNAL else EdgePage.DISCUSS,data.title,data.body,
                if(isJournal && anchor is CardAnchor.Plan) ({ journal(checkNotNull(data.entry)) }) else null)
            for (thought in data.thoughts) ConnectionCard(null,
                (if(thought.used) "Plan source" else "Kept thought")+" · "+thought.label,thought.body)
            for (fact in data.memories) ConnectionCard(EdgePage.MEMORY,"Memory · "+fact.label,fact.value) { memory(fact.id) }
            if (!showPlans) OutlinedButton({showPlans=true}) { Text("Reveal linked plans") }
            for (plan in data.plans) {
                ConnectionCard(EdgePage.CALENDAR,plan.label+" · "+
                    plan.day.format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM)),plan.title) { calendar(plan.day) }
                if(anchor is CardAnchor.Plan && anchor.id==plan.id) TextButton({remove=plan},enabled=!state.busy) {
                    Text("Unlink this plan")
                }
            }
            if(data.thoughts.isEmpty() && data.memories.isEmpty() && data.plans.isEmpty() && showPlans)
                Text("No connections yet. Keep a thought or choose Link to original when you plan from these words.")
            if(data.more) Text("Showing up to eight cards per section.",style=MaterialTheme.typography.bodySmall)
            Text("Private to your vault. Opening a card does not grant recall or send anything to a model.",
                style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    remove?.let { plan ->
        AlertDialog(onDismissRequest={remove=null},title={Text("Unlink this plan?")},
            text={Text("Both the calendar item and the original stay in the vault.")},
            confirmButton={TextButton({remove=null; controller.calendarWrite("Plan unlinked.",close){ it.unlink(plan.id) }},
                enabled=!state.busy){ Text("Unlink") }},
            dismissButton={TextButton({remove=null}){Text("Cancel")}})
    }
}
