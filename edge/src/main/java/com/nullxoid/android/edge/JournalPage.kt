package com.nullxoid.android.edge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
internal fun JournalTheme(p: JournalPrefs, content: @Composable () -> Unit) {
    val dark=when(p.theme) { "Dark"->true; "Light"->false; else->isSystemInDarkTheme() }
    MaterialTheme(colorScheme = if (p.theme=="AMOLED") darkColorScheme(
        primary=Color(0xffdabdff), onPrimary=Color(0xff2d074e),
        primaryContainer=Color(0xff42265d), onPrimaryContainer=Color(0xfff8efff),
        secondary=Color(0xffccb7e1), secondaryContainer=Color(0xff2a193c), onSecondaryContainer=Color(0xfff3e5ff),
        background=Color.Black, surface=Color.Black, surfaceDim=Color.Black, surfaceBright=Color(0xff282332),
        surfaceContainerLowest=Color.Black, surfaceContainerLow=Color(0xff0c0a10),
        surfaceContainer=Color(0xff15111d), surfaceContainerHigh=Color(0xff20182d),
        surfaceContainerHighest=Color(0xff2c223c), surfaceTint=Color.Transparent,
        onBackground=Color(0xfff9f4ff), onSurface=Color(0xfff9f4ff), onSurfaceVariant=Color(0xffd2c5e3),
        surfaceVariant=Color(0xff231831), outline=Color(0xff998aaa), outlineVariant=Color(0xff473959)
    ) else if (dark) darkColorScheme(
        primary = Color(0xffd3bbff), onPrimary = Color(0xff30194f), onPrimaryContainer = Color(0xfff3eaff),
        primaryContainer = Color(0xff4a3469), secondary = Color(0xffc9c5d5),
        background = Color(0xff111016), surface = Color(0xff17161e), surfaceContainer = Color(0xff24212e),
        onBackground = Color(0xfff8f6ff), onSurface = Color(0xfff8f6ff), onSurfaceVariant = Color(0xffcfcbdb),
        surfaceVariant = Color(0xff34303f), outlineVariant = Color(0xff585465)
    ) else lightColorScheme(
        primary = Color(0xff624397), onPrimary = Color.White, onPrimaryContainer = Color(0xff3b2061),
        primaryContainer = Color(0xffe9ddff), background = Color(0xfffaf9fe), surface = Color.White,
        surfaceContainer = Color(0xfff1eff8), onBackground = Color(0xff201d29), onSurface = Color(0xff201d29),
        onSurfaceVariant = Color(0xff534f60), surfaceVariant = Color(0xffedeaf4), outlineVariant = Color(0xffcac5d6)
    ), content = content)
}
private fun date(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
private fun dateLabel(ms: Long) = date(ms).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
@Composable private fun Heading(text: String) = Text(text,Modifier.semantics { heading() },style=MaterialTheme.typography.headlineLarge.copy(fontFamily=FontFamily.Serif))

@Composable
internal fun JournalEditor(edge: EdgeApplication,v: VaultView,backLabel: String,back:()->Unit,discuss:(String)->Unit, organize:(String,Long)->Unit) {
    val d=v.draft
    val e=v.original
    var awaitingSave by remember { mutableStateOf(false) }
    var dialog by remember(d.id) { mutableStateOf("") }
    val milestoneSaved = LocalMilestoneSaved.current
    LaunchedEffect(v.busy,v.message) {
        if(!v.busy && awaitingSave) {
            awaitingSave=false
            if(v.message=="✓ Saved locally" || v.message=="Entry deleted.") back()
        }
    }
    BackHandler { back() }
    // Keep Save above the scrolling writing surface even with an enlarged keyboard.
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        ToolButton(Glyph.BACK,backLabel,action=back)
        Spacer(Modifier.weight(1f))
        VoiceAction(edge.vault,v)
        Spacer(Modifier.width(8.dp))
        Button(enabled=!v.busy && d.body.isNotBlank(),onClick={edge.invalidateJournalWork(); awaitingSave=true; edge.vault.commitEntry()}) { Text("Save entry") }
    }
    if (e!=null && v.dirty) Text("Saving these edits clears organized views for this entry.",
        style=MaterialTheme.typography.bodySmall)
    Column(Modifier.fillMaxWidth().arrive().verticalScroll(rememberScrollState()).padding(vertical=8.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        val goDate=LocalDateLink.current
        val stamp=e?.date ?: System.currentTimeMillis()
        val clock=java.time.Instant.ofEpochMilli(stamp).atZone(ZoneId.systemDefault()).toLocalTime()
        TextButton({goDate(date(stamp))}) {
            Text(dateLabel(stamp)+" · "+displayMinute(clock.hour*60+clock.minute,LocalFullClock.current)+"  ›")
        }
        PrivateField("Title (optional)",d.title,false,!v.busy,512,1) { edge.vault.draft(d.id,d.body,it) }
        var limitHit by remember { mutableStateOf(false) }
        e?.let { VoicePlayback(edge.vault,it.id) }
        PrivateField("Your words",d.body,false,!v.busy,VaultStore.MAX_ENTRY_BYTES,8,{limitHit=true}) { limitHit=false;edge.vault.draft(d.id,it,d.title) }
        if(limitHit) Text("This entry can hold 64 KiB of writing. The last edit exceeded that space and was left out.")

        Text(if(v.dirty) (if(v.draftSaved) "✓ Draft saved locally" else "Saving draft…") else "Stored on this device",
            style=MaterialTheme.typography.labelLarge)
        if(v.message.isNotBlank()) Text(v.message,color=MaterialTheme.colorScheme.primary)
        if(e!=null) {
            HorizontalDivider()
            val usable=!v.busy && !v.dirty
            if(v.dirty) Text("Save your edits to use this version with NullXoid.")
            Text("Recall permission",style=MaterialTheme.typography.titleMedium)
            if (e.recall) Text("Allowed for future recall")
            else if (e.conversations.isEmpty()) Text("Private · excluded from recall")
            if(e.conversations.isNotEmpty()) Text("Shared with "+e.conversations.joinToString { "Chat "+it })

            TextButton(enabled=usable,onClick={edge.invalidateJournalWork(); edge.vault.journalChange("Entry kept private.") { it.policy(e.id,false) }}) { Text("Keep private") }
            TextButton(enabled=usable,onClick={discuss(e.id)}) { Text("Discuss this · Use in this conversation") }
            if(!e.recall) TextButton(enabled=usable,onClick={dialog="recall"}) { Text("Allow future recall") }
            HorizontalDivider()
            val showCards=LocalCards.current
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp),verticalAlignment=Alignment.CenterVertically) {
                OutlinedButton(enabled=usable,onClick={organize(e.id,e.revision)},modifier=Modifier.weight(1f)) { Text("Organize") }
                TextButton(enabled=usable,onClick={edge.vault.planFrom(PlanSource.entry(e))},modifier=Modifier.weight(1f)) {
                    Text("Plan entry")
                }
                ToolButton(Glyph.LINK,"Entry connections",enabled=usable) { showCards(CardAnchor.Entry(e.id)) }
            }
            Text("Saving changes to this entry or changing recall permission clears its organized views, drafts and plan links. Saved plans stay in Calendar.",
                style=MaterialTheme.typography.bodySmall)
            e.outline?.let { draft ->
                Text(if(draft.accepted) "Earlier outline · accepted" else "Earlier outline",style=MaterialTheme.typography.titleLarge)
                Text("${draft.covered} of ${draft.total} passages processed")
                var edited by remember(e.id,draft) { mutableStateOf(draft.text) }
                PrivateField("Organized words",edited,false,usable,VaultStore.MAX_OUTLINE_BYTES,5) { edited=it }
                Button(enabled=usable && edited.isNotBlank(),onClick={edge.organizer.cancel()
                    edge.vault.journalChange("Organized draft accepted.") { it.outline(e.id,e.revision,draft.copy(text=edited,accepted=true)) }
                }) { Text("Accept earlier outline") }
                TextButton(enabled=usable,onClick={edge.organizer.cancel();edge.vault.journalChange("Organized draft dismissed.") { it.outline(e.id,e.revision,null) }}) { Text("Dismiss earlier outline") }
            }
            HorizontalDivider()
            e.star?.let { Text("★  "+it.title,style=MaterialTheme.typography.titleLarge); Text(dateLabel(it.day)) }
            OutlinedButton(enabled=usable,onClick={dialog="star"}) { Text(if(e.star==null) "Mark as a milestone" else "Edit milestone") }
            if(e.star!=null) TextButton(enabled=usable,onClick={edge.vault.journalChange("Milestone removed.") { it.removeStar(e.id) }}) { Text("Undo milestone") }
            TextButton(enabled=!v.busy,onClick={dialog="delete"}) { Text("Delete entry") }
        }
    }
    if(e!=null) when(dialog) {
        "star" -> StarDialog(e,{dialog=""}) { title,day,desc ->
            dialog=""
            edge.vault.journalChange("★ Milestone saved", after = { if (e.star == null) milestoneSaved() }) { it.star(e.id,title,day,desc) }
        }
        "delete","recall" -> {
            val deleting=dialog=="delete"
            AlertDialog(onDismissRequest={dialog=""},title={Text(if(deleting) "Delete this entry?" else "Allow future recall?")},
                text={Text(if(deleting) "Its organized views, drafts, milestone and linked responses will also be removed."
                    else "Future conversations may use matching passages. You can revoke this in the editor.")},
                confirmButton={TextButton(onClick={dialog="";edge.invalidateJournalWork()
                    if(deleting) {awaitingSave=true;edge.vault.deleteEntry(e.id)}
                    else edge.vault.journalChange("Future recall allowed.") { it.policy(e.id,true) }}) {
                        Text(if(deleting) "Delete" else "Allow") }},dismissButton={TextButton(onClick={dialog=""}) { Text("Cancel") }})
        }
    }
}

@Composable private fun StarDialog(e: VaultEntry,close:()->Unit,save:(String,Long,String)->Unit) {
    var title by remember { mutableStateOf(e.star?.title ?: e.title) }
    var day by remember { mutableStateOf(date(e.star?.day ?: System.currentTimeMillis()).toString()) }
    var description by remember { mutableStateOf(e.star?.description.orEmpty()) }
    val parsed=runCatching { LocalDate.parse(day).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
    AlertDialog(onDismissRequest=close,title={Text("Milestone")},text={
        Column(Modifier.verticalScroll(rememberScrollState())) {
            PrivateField("What did you accomplish?",title,false,true,512,1) { title=it }
            PrivateField("Date (YYYY-MM-DD)",day,false,true,10,1) { day=it }
            PrivateField("Description (optional)",description,false,true,4096,2) { description=it }
        }},confirmButton={TextButton(enabled=title.isNotBlank() && parsed!=null,onClick={parsed?.let { save(title,it,description) }}) {Text("Confirm milestone")}},
        dismissButton={TextButton(onClick=close) {Text("Cancel")}})
}

@Composable internal fun JournalSettings(edge:EdgeApplication,v:VaultView) {
    val p=v.preferences
    fun save(value:JournalPrefs) = edge.vault.journalChange("Preferences saved locally.") { it.preferences(value) }
    Text("Appearance",style=MaterialTheme.typography.titleLarge)
    PreferenceChoices(listOf("System","Light","Dark","AMOLED"),p.theme) { save(p.copy(theme=it)) }
    Text("Milestone feedback",style=MaterialTheme.typography.titleMedium)
    PreferenceChoices(listOf("Quiet","Gentle","Celebratory"),p.celebration) { save(p.copy(celebration=it)) }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("Reduce motion",Modifier.weight(1f)); Switch(checked=!p.motion,onCheckedChange={save(p.copy(motion=!it))})
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(p.scrollHaptics, enabled = !v.busy, role = Role.Switch) {
        save(p.copy(scrollHaptics = it))
    }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Scroll feedback")
            Text("A light tap when the month or letter changes. Quiet and reduced motion silence taps.",
                style = MaterialTheme.typography.bodySmall)
        }
        Switch(checked = p.scrollHaptics, onCheckedChange = null)
    }
    Text("To switch screens, tap Screens or hold and swipe up on the Journal list or bottom dock.",
        style = MaterialTheme.typography.bodyMedium)
    var advanced by remember { mutableStateOf(false) }
    TextButton(onClick={advanced=!advanced}) { Text("Advanced diagnostics") }
    if(advanced) {
        var profile by remember { mutableStateOf(edge.contextProfile) }
        val status by edge.state.collectAsState()
        val metrics by edge.turnMetrics.collectAsState()
        Text("CPU context trials",style=MaterialTheme.typography.titleMedium)
        Text("Unload the model to change the next load. Run the same sample for each size.")
        val selected = ModelStore.CATALOG.find { edge.store.file(it) == status?.selected }
        val effective = selected?.effectiveProfile(profile) ?: profile
        if (effective != profile) Text("Using ${effective.title} for this model. Your preferred profile stays ${profile.title}.")
        for(item in ContextProfile.entries) {
            TextButton(enabled=status?.phase==InferenceSession.Phase.EMPTY,onClick={edge.setContext(item);profile=item}) {
                Text((if(item==effective) "✓ " else "")+item.title+" · ${item.context} context / ${item.output} output")
            }
        }
        val trial by edge.trial.state.collectAsState()
        if (trial.running) {
            if (trial.extended) Text("Long trial · ${trial.results.size} of ${LongTrial.count} turns complete")
            TextButton(onClick=edge.trial::reset) {Text("Stop synthetic trial")}
        } else {
            Button(enabled=status?.phase==InferenceSession.Phase.READY,onClick={edge.trial.start()}) {Text("Run synthetic conversation trial")}
            OutlinedButton(enabled=status?.phase==InferenceSession.Phase.READY,onClick={edge.trial.start(true)}) {
                Text("Run 100 fictional turns")
            }
            Text("Uses made-up chat and journal text. Keep Edge open for several minutes. You can stop at any time.",
                style = MaterialTheme.typography.bodySmall)
        }
        if(trial.notice.isNotBlank()) Text(trial.notice)
        for ((index, row) in trial.results.withIndex()) {
            val expected = if (trial.extended) LongTrial.expected(index + 1) else null
            if (trial.extended && expected == null && row.response.isNotBlank() && row.firstEmpty == null) continue
            val result = when {
                row.response.isBlank() -> "No text"
                trial.extended -> if (LongTrial.matches(index + 1, row.response)) "Value found" else "Review"
                TrialChecks.matches(index, row.response) -> "Match"
                else -> "Review"
            }
            val goal = if (trial.extended) "Turn ${index+1}" + (expected?.let { " · expect $it" } ?: "") else TrialChecks.goals[index]
            Text("$goal · $result", color = MaterialTheme.colorScheme.primary)
            Text(row.question,style=MaterialTheme.typography.titleSmall)
            if (row.response.isNotBlank()) Text(journalMarkdown(row.response))
            row.firstEmpty?.let {
                Text("First attempt · ${it.mode} · ${it.input} in / ${it.output} out · ${it.elapsedMs} ms · ${it.channelEvents} channel events · no visible text",
                    style = MaterialTheme.typography.labelMedium)
            }
            if(row.notice.isNotEmpty()) Text(row.notice)
            row.metrics?.let {
                val rendered = when (it.rendered) { true -> "in order"; false -> "check template or omissions"; null -> "unavailable" }
                Text("Prompt $rendered · ${it.mode} · ${it.pairs} prior pairs · ${it.prefill} generation prefill tokens",
                    style = MaterialTheme.typography.labelMedium)
                Text("${it.profile.title} · ${it.input} in / ${it.output} out · first ${it.firstMs ?: "—"} ms · total ${it.elapsedMs} ms · end PSS ${it.endPssKiB} KiB",
                style=MaterialTheme.typography.labelMedium) }
        }
        metrics?.let { m -> Text("Last turn · ${m.profile.title}\n${m.input} input tokens · ${m.output} output tokens\n"+
            "Runtime context ${m.actualContext} · first text ${m.firstMs ?: "—"} ms · elapsed ${m.elapsedMs} ms\n"+
            "Process PSS at completion ${m.endPssKiB} KiB · ${m.channelEvents} channel events") }
    }
}
@OptIn(ExperimentalLayoutApi::class)
@Composable private fun PreferenceChoices(options:List<String>,value:String,change:(String)->Unit) {
    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { for(option in options)
        TextButton(onClick={change(option)}) { Text((if(value==option) "✓ " else "")+option) }
    }
}
