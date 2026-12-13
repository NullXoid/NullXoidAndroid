package com.nullxoid.android.edge

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import android.provider.Settings
import androidx.compose.ui.draw.scale
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.platform.LocalView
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
    MaterialTheme(colorScheme=if(dark) darkColorScheme(primary=Color(0xffd2b7ff),onPrimary=Color(0xff37185c),
        secondary=Color(0xffc6bfd1),background=Color(0xff141218),surface=Color(0xff19161e),onSurface=Color(0xfff4eef7),
        surfaceVariant=Color(0xff342e3c),primaryContainer=Color(0xff47305f)) else lightColorScheme(
        primary=Color(0xff634489),onPrimary=Color.White,background=Color(0xfffcf9ff),surface=Color(0xfffcf9ff),
        onSurface=Color(0xff221d28),surfaceVariant=Color(0xffede7f1),primaryContainer=Color(0xffebd9ff)),content=content)
}
private fun date(ms: Long) = Instant.ofEpochMilli(ms).atZone(ZoneId.systemDefault()).toLocalDate()
private fun dateLabel(ms: Long) = date(ms).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG))
@Composable private fun Heading(text: String) = Text(text,Modifier.semantics { heading() },style=MaterialTheme.typography.headlineLarge.copy(fontFamily=FontFamily.Serif))

@Composable
internal fun JournalPage(edge: EdgeApplication,v: VaultView,editor: Boolean,editing:(Boolean)->Unit,
    open:(VaultEntry?)->Unit,discuss:(String)->Unit,notice:String) {
    if(editor) {
        JournalEditor(edge,v,{editing(false)},discuss)
        return
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical=12.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Heading("Journal")
        if(notice.isNotBlank() && v.dirty) Text(notice)
        if(v.message.isNotBlank()) Text(v.message,color=MaterialTheme.colorScheme.primary)
        Button(onClick={ if(v.dirty) editing(true) else open(null) },enabled=!v.busy) {
            Text(if(v.dirty) "Resume draft" else "New entry")
        }
        if(v.entries.isEmpty()) Text("Your first entry begins with your own words.")
        var previous: LocalDate?=null
        for(entry in v.entries) {
            val day=date(entry.date)
            if(day!=previous) {
                Text(if(day==LocalDate.now()) "Today" else dateLabel(entry.date),
                    Modifier.padding(top=12.dp),style=MaterialTheme.typography.titleMedium)
                previous=day
            }
            EntryPreview(entry) { open(entry) }
        }
    }
}

@Composable private fun EntryPreview(entry: VaultEntry, open:()->Unit) {
    Column(Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=open).heightIn(min=48.dp)
        .padding(horizontal=2.dp,vertical=10.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
        entry.star?.let { Text("★  "+it.title,style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary) }
        if(entry.title.isNotBlank()) Text(entry.title,style=MaterialTheme.typography.titleMedium,color=MaterialTheme.colorScheme.onSurface)
        Text(entry.body.take(180),maxLines=2,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodyLarge,color=MaterialTheme.colorScheme.onSurface)
    }
    HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant)
}

@Composable
internal fun SearchEntries(v: VaultView, open:(VaultEntry?)->Unit) {
    var query by remember(v.epoch) { mutableStateOf("") }
    var stars by remember(v.epoch) { mutableStateOf(false) }
    var shared by remember(v.epoch) { mutableStateOf(false) }
    PrivateField("Search your journal",query,false,true,minLines=1) { query=it }
    Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        FilterChip(selected=stars,onClick={ stars=!stars },label={Text("Milestones")},modifier=Modifier.heightIn(min=48.dp))
        FilterChip(selected=shared,onClick={ shared=!shared },label={Text("Shared with AI")},modifier=Modifier.heightIn(min=48.dp))
    }
    val hits=remember(query,stars,shared,v.entries) { v.entries.filter { e ->
        (!stars || e.star!=null) && (!shared || e.recall || e.conversations.isNotEmpty()) && listOf(e.title,e.body,e.star?.title.orEmpty(),e.star?.description.orEmpty()).any { it.contains(query.trim(),true) }
    } }
    Text("${hits.size} entries",style=MaterialTheme.typography.labelLarge)
    for(e in hits) EntryPreview(e) { open(e) }
}

@Composable
private fun JournalEditor(edge: EdgeApplication,v: VaultView,back:()->Unit,discuss:(String)->Unit) {
    val d=v.draft
    val e=v.entries.firstOrNull { it.id==d.id }
    var awaitingSave by remember { mutableStateOf(false) }
    var dialog by remember(d.id) { mutableStateOf("") }
    val org by edge.organizer.state.collectAsState()
    val runtime by edge.state.collectAsState()
    val view=LocalView.current
    var acknowledgeStar by remember { mutableStateOf(false) }
    val pulse=remember { Animatable(1f) }
    LaunchedEffect(v.busy,v.message) {
        if(!v.busy && awaitingSave) {
            awaitingSave=false
            if(v.message=="✓ Saved locally" || v.message=="Entry deleted.") back()
        }
        if(!v.busy && acknowledgeStar && v.message=="★ Milestone saved") {
            acknowledgeStar=false
            if(v.preferences.celebration!="Quiet") view.performHapticFeedback(
                if(v.preferences.celebration=="Celebratory") HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.CLOCK_TICK)
            if(v.preferences.motion && v.preferences.celebration!="Quiet" &&
                Settings.Global.getFloat(view.context.contentResolver,Settings.Global.ANIMATOR_DURATION_SCALE,1f)>0f) {
                pulse.snapTo(if(v.preferences.celebration=="Celebratory") 1.12f else 1.04f)
                pulse.animateTo(1f,tween(200))
            }
        }
    }
    BackHandler { back() }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical=8.dp),
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            TextButton(onClick=back) { Text("Journal home") }
            Spacer(Modifier.weight(1f))
            Button(enabled=!v.busy && d.body.isNotBlank(),onClick={edge.invalidateJournalWork(); awaitingSave=true; edge.vault.commitEntry()}) { Text("Save entry") }
        }
        Text(if(e==null) dateLabel(System.currentTimeMillis()) else dateLabel(e.date),style=MaterialTheme.typography.labelLarge)
        PrivateField("Title (optional)",d.title,false,!v.busy,512,1) { edge.vault.draft(d.id,d.body,it) }
        var limitHit by remember { mutableStateOf(false) }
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
            Text(if(e.recall) "Allowed for future recall" else if(e.conversations.isEmpty()) "Private · excluded from recall" else "Shared in specific conversations")
            if(e.conversations.isNotEmpty()) Text("Shared with "+e.conversations.joinToString { "Chat "+it })

            TextButton(enabled=usable,onClick={edge.invalidateJournalWork(); edge.vault.journalChange("Entry kept private.") { it.policy(e.id,false) }}) { Text("Keep private") }
            TextButton(enabled=usable,onClick={discuss(e.id)}) { Text("Discuss this · Use in this conversation") }
            if(!e.recall) TextButton(enabled=usable,onClick={dialog="recall"}) { Text("Allow future recall") }
            HorizontalDivider()
            if(org.active && org.entry==e.id) {
                Text("Organizing passage ${minOf(org.done+1,org.total)} of ${org.total}")
                OutlinedButton(onClick=edge.organizer::cancel) { Text("Stop organizing") }
            } else {
                if(org.entry==e.id && org.notice.isNotBlank()) Text(org.notice)
                OutlinedButton(enabled=usable && runtime?.phase==InferenceSession.Phase.READY && !org.active,
                    onClick={edge.organizer.start(e)}) { Text(if(e.outline==null) "Organize" else "Regenerate organized draft") }
                if(runtime?.phase!=InferenceSession.Phase.READY && !org.active) Text("Load a model in Settings to organize this entry.")
            }
            e.outline?.let { draft ->
                Text(if(draft.accepted) "Accepted organized draft" else "Organized draft",style=MaterialTheme.typography.titleLarge)
                Text("${draft.covered} of ${draft.total} passages processed")
                var edited by remember(e.id,draft) { mutableStateOf(draft.text) }
                PrivateField("Organized words",edited,false,usable,VaultStore.MAX_OUTLINE_BYTES,5) { edited=it }
                Button(enabled=usable && edited.isNotBlank(),onClick={edge.organizer.cancel()
                    edge.vault.journalChange("Organized draft accepted.") { it.outline(e.id,e.revision,draft.copy(text=edited,accepted=true)) }
                }) { Text("Accept organized draft") }
                TextButton(enabled=usable,onClick={edge.organizer.cancel();edge.vault.journalChange("Organized draft dismissed.") { it.outline(e.id,e.revision,null) }}) { Text("Dismiss organized draft") }
            }
            HorizontalDivider()
            e.star?.let { Text("★  "+it.title,Modifier.scale(pulse.value),style=MaterialTheme.typography.titleLarge); Text(dateLabel(it.day)) }
            OutlinedButton(enabled=usable,onClick={dialog="star"}) { Text(if(e.star==null) "Mark as a milestone" else "Edit milestone") }
            if(e.star!=null) TextButton(enabled=usable,onClick={edge.vault.journalChange("Milestone removed.") { it.removeStar(e.id) }}) { Text("Undo milestone") }
            TextButton(enabled=!v.busy,onClick={dialog="delete"}) { Text("Delete entry") }
        }
    }
    if(e!=null) when(dialog) {
        "star" -> StarDialog(e,{dialog=""}) { title,day,desc ->
            dialog=""; acknowledgeStar=true
            edge.vault.journalChange("★ Milestone saved") { it.star(e.id,title,day,desc) }
        }
        "delete","recall" -> {
            val deleting=dialog=="delete"
            AlertDialog(onDismissRequest={dialog=""},title={Text(if(deleting) "Delete this entry?" else "Allow future recall?")},
                text={Text(if(deleting) "Its organized draft, milestone and linked responses will also be removed."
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
    PreferenceChoices(listOf("System","Light","Dark"),p.theme) { save(p.copy(theme=it)) }
    Text("Milestone feedback",style=MaterialTheme.typography.titleMedium)
    PreferenceChoices(listOf("Quiet","Gentle","Celebratory"),p.celebration) { save(p.copy(celebration=it)) }
    Row(verticalAlignment=Alignment.CenterVertically) {
        Text("Reduce motion",Modifier.weight(1f)); Switch(checked=!p.motion,onCheckedChange={save(p.copy(motion=!it))})
    }
    var advanced by remember { mutableStateOf(false) }
    TextButton(onClick={advanced=!advanced}) { Text("Advanced diagnostics") }
    if(advanced) {
        var profile by remember { mutableStateOf(edge.contextProfile) }
        val status by edge.state.collectAsState()
        val metrics by edge.turnMetrics.collectAsState()
        Text("CPU context trials",style=MaterialTheme.typography.titleMedium)
        Text("Unload the model to change the next load. Run the same sample for each size.")
        for(item in ContextProfile.entries) {
            TextButton(enabled=status?.phase==InferenceSession.Phase.EMPTY,onClick={edge.setContext(item);profile=item}) {
                Text((if(item==profile) "✓ " else "")+item.title+" · ${item.context} context / ${item.output} output")
            }
        }
        val trial by edge.trial.state.collectAsState()
        if(trial.running) TextButton(onClick=edge.trial::reset) {Text("Stop synthetic trial")}
        else Button(enabled=status?.phase==InferenceSession.Phase.READY,onClick=edge.trial::start) {Text("Run synthetic conversation trial")}
        if(trial.notice.isNotBlank()) Text(trial.notice)
        for(row in trial.results) {
            Text(row.question,style=MaterialTheme.typography.titleSmall)
            Text(journalMarkdown(row.response))
            if(row.notice.isNotEmpty()) Text(row.notice)
            row.metrics?.let { Text("${it.profile.title} · ${it.input} in / ${it.output} out · first ${it.firstMs ?: "—"} ms · total ${it.elapsedMs} ms · end PSS ${it.endPssKiB} KiB",
                style=MaterialTheme.typography.labelMedium) }
        }
        metrics?.let { m -> Text("Last turn · ${m.profile.title}\n${m.input} input tokens · ${m.output} output tokens\n"+
            "Runtime context ${m.actualContext} · first text ${m.firstMs ?: "—"} ms · elapsed ${m.elapsedMs} ms\n"+
            "Process PSS at completion ${m.endPssKiB} KiB") }
    }
}
@Composable private fun PreferenceChoices(options:List<String>,value:String,change:(String)->Unit) {
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) { for(option in options)
        TextButton(onClick={change(option)}) { Text((if(value==option) "✓ " else "")+option) }
    }
}
