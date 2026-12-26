package com.nullxoid.android.edge

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.nullxoid.android.edge.organize.*
import com.nullxoid.android.edge.vault.PlanSource
import com.nullxoid.android.edge.vault.PrivateField
import com.nullxoid.android.edge.vault.VaultController
import com.nullxoid.android.edge.vault.WriterPage
import kotlinx.coroutines.CancellationException

internal sealed interface OrganizeTarget {
    class Entry(val id: String, val revision: Long) : OrganizeTarget
    class Chat(val id: String) : OrganizeTarget
}

private val secure = DialogProperties(usePlatformDefaultWidth=false,securePolicy=SecureFlagPolicy.SecureOn)
private val spacing = Arrangement.spacedBy(10.dp)

// A dialog has its own window. Only real input may extend the vault's inactivity timeout.
private fun Modifier.trackInput(interact: () -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed=false)
        interact()
    }
}

@Composable
internal fun ThoughtDialog(edge: EdgeApplication, target: OrganizeTarget, phase: InferenceSession.Phase,
                           rememberOriginal: (PlanSource)->Unit, close: () -> Unit) {
    val engine = edge.organizer
    val status by engine.state.collectAsState()
    var source by remember(target) {
        mutableStateOf<Source?>((target as? OrganizeTarget.Entry)?.let { Source.Entry(it.id,it.revision) })
    }
    fun leave() { engine.cancel(); close() }
    DisposableEffect(target) { onDispose { engine.cancel() } }
    Dialog(onDismissRequest=::leave,properties=secure) {
        Surface(Modifier.fillMaxSize().trackInput(edge.vault::interacted)) {
            Column(Modifier.systemBarsPadding().imePadding().padding(horizontal=16.dp),verticalArrangement=spacing) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Organize",Modifier.weight(1f),style=MaterialTheme.typography.titleLarge)
                    TextButton(onClick=edge.vault::lock) { Text("Lock") }
                    TextButton(onClick=::leave) { Text("Close") }
                }
                val selected = source
                if (selected==null) {
                    WriterPicker(edge.vault,(target as OrganizeTarget.Chat).id) { source=it }
                } else key(selected) {
                    if (selected is Source.Chat) TextButton(enabled=!status.active,onClick={engine.cancel(); source=null}) {
                        Text("‹ Choose messages  ·  ${selected.messages.size} selected")
                    }
                    ReviewScreen(edge,selected,phase==InferenceSession.Phase.READY,status,rememberOriginal)
                }
            }
        }
    }
}

@Composable
private fun WriterPicker(vault: VaultController, id: String, choose: (Source.Chat) -> Unit) {
    var page by remember { mutableIntStateOf(0) }
    var picked by remember { mutableStateOf(mapOf<Long,Int>()) }
    var rows by remember(page) { mutableStateOf<WriterPage?>(null) }
    var failed by remember(page) { mutableStateOf(false) }
    LaunchedEffect(page) {
        try { rows = vault.readForScreen { db,signal -> db.writerPage(id,page,signal) } }
        catch (stop: CancellationException) { throw stop }
        catch (_: Exception) { failed=true }
    }
    Text("Choose your messages",style=MaterialTheme.typography.titleMedium)
    Text("Only the messages you choose from this chat are used. Replies, memories and journal entries stay out.",
        style=MaterialTheme.typography.bodySmall)
    val current = rows
    if (current==null) {
        Text(if (failed) "This conversation is unavailable." else "Opening messages…")
        return
    }
    val bytes = picked.values.sum()
    Button(enabled=picked.isNotEmpty(),onClick={choose(Source.Chat(id,picked.keys.sorted()))}) {
        Text("Continue  ·  ${picked.size} of 12  ·  ${(bytes+1023)/1024} of 64 KiB")
    }
    LazyColumn(verticalArrangement=spacing,contentPadding=PaddingValues(bottom=24.dp)) {
        if (current.selections.isNotEmpty()) item {
            Text("Previous selections",style=MaterialTheme.typography.labelLarge)
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=spacing) {
                current.selections.forEach { saved ->
                    OutlinedButton(onClick={choose(saved)}) { Text("Open #"+saved.messages.joinToString(", #")) }
                }
            }
        }
        item {
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                TextButton(enabled=page>0,onClick={page--}) { Text("Newer") }
                TextButton(enabled=current.older,onClick={page++}) { Text("Older") }
            }
            if (current.rows.isEmpty()) Text("No messages from you in this chat.")
        }
        items(current.rows,key={it.id}) { row ->
            val size = remember(row) { row.body.toByteArray().size }
            val checked = row.id in picked
            val fits = picked.size<12 && bytes+size<=65536 && size<=16384 && row.body.isNotBlank()
            OutlinedCard(enabled=checked || fits,onClick={
                picked=if (checked) picked-row.id else picked+(row.id to size)
            }) {
                Row(Modifier.fillMaxWidth().padding(10.dp)) {
                    Checkbox(checked,null,Modifier.padding(end=12.dp))
                    Column {
                        Text("Message #${row.id}",style=MaterialTheme.typography.labelMedium)
                        Text(row.body)
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewScreen(edge: EdgeApplication, source: Source, modelReady: Boolean, status: Organizing,
                         rememberOriginal: (PlanSource)->Unit) {
    val engine = edge.organizer
    var mode by remember { mutableStateOf(OutputMode.GROUP) }
    var slot by remember(mode) { mutableStateOf(Slot.DRAFT) }
    var refresh by remember { mutableIntStateOf(0) }
    var result by remember(mode) { mutableStateOf<Review?>(null) }
    var waiting by remember(mode) { mutableStateOf(true) }
    var confirmation by remember { mutableStateOf<Confirmation?>(null) }
    LaunchedEffect(mode,refresh) {
        waiting = true
        try {
            val view = edge.vault.readForScreen { db,signal -> db.readOrganization(source,mode,signal) }
            result=view
            if (view.draft==null) slot=Slot.SAVED
            if (view.saved==null) slot=Slot.DRAFT
        } catch (stop: CancellationException) { throw stop }
        catch (_: Exception) { result=null }
        finally { waiting=false }
    }
    fun update(next: Slot) { slot=next; waiting=true; refresh++ }
    fun save(action: Change) {
        val current = result ?: return
        if (!waiting && !status.active) engine.save(current,action) {
            update(if (action==Change.Accept) Slot.SAVED else Slot.DRAFT)
        }
    }
    val enabled = !waiting && !status.active
    val view = result
    val draft = view?.draft
    val saved = view?.saved
    val sheet = if (slot==Slot.SAVED) saved else draft
    val readable = slot==Slot.SAVED
    fun confirm(title: String, description: String, apply: () -> Unit) {
        confirmation=Confirmation(title,description,apply)
    }
    fun start(model: Boolean) {
        if (view==null || !enabled) return
        val generate = { engine.start(view,model) { update(Slot.DRAFT) } }
        if (draft==null) generate() else confirm("Replace review draft?",
            "Your decisions and edits in this draft will be replaced only if the new review finishes. Any saved view stays available.",generate)
    }
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=spacing) {
        OutputMode.entries.forEach { option ->
            FilterChip(mode==option,{ engine.cancel(); mode=option },{ Text(option.title) },enabled=enabled)
        }
    }
    if (status.active && status.total>0) {
        LinearProgressIndicator(progress={status.done.toFloat()/status.total},modifier=Modifier.fillMaxWidth())
        Text("Organizing  ·  ${status.done} of ${status.total} passages")
        OutlinedButton(onClick={engine.cancel();update(slot)}) { Text("Stop organizing") }
        return
    }
    if (status.notice.isNotEmpty()) Text(status.notice,color=MaterialTheme.colorScheme.error)
    if (view==null) {
        Text(if (waiting) "Opening source…" else "This source changed or exceeds the size limit. Reopen it or choose fewer messages.")
        return
    }
    val modeHint = when (mode) {
        OutputMode.GROUP -> "Review passages by category. Change a label or add your own wording."
        OutputMode.SUMMARY -> "The first passage from up to five categories is shown first. Keep the excerpts you want in your summary."
        OutputMode.PLAN -> "Possible steps appear first in source order. No tasks or reminders are created."
        OutputMode.REWRITE -> "Write your own revision beside each original passage. Automatic rewriting is off."
    }
    if (sheet!=null) {
        Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=spacing) {
            if (draft!=null) FilterChip(!readable,{slot=Slot.DRAFT},{Text("Review draft")},enabled=enabled)
            if (saved!=null) FilterChip(readable,{slot=Slot.SAVED},{Text("Saved view")},enabled=enabled)
            if (!readable) Button(enabled=enabled && sheet.ready,onClick={
                if (saved==null) save(Change.Accept) else confirm("Replace saved view?",
                    "Only the ${sheet.kept} kept passages will remain in this view. Skipped wording will be removed.") { save(Change.Accept) }
            }) { Text(if (saved==null) "Save view" else "Replace saved view") }
        }
        Text(if (readable) "Saved  ·  ${sheet.kept} of ${sheet.total} passages kept"
            else if (!enabled) "Saving review…" else "Draft saved  ·  ${sheet.kept} kept  ·  ${sheet.remaining} to review",
            style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
    }
    confirmation?.let { prompt ->
        AlertDialog(onDismissRequest={confirmation=null},title={Text(prompt.title)},text={Text(prompt.description)},
            confirmButton={ TextButton(onClick={confirmation=null;prompt.apply()}) { Text("Confirm") } },
            dismissButton={ TextButton(onClick={confirmation=null}) { Text("Cancel") } })
    }
    key(mode,slot,sheet?.stamp?.id) {
        PassageList(view,sheet,enabled,readable,edge.vault::interacted,::save,edge.vault::planFrom,rememberOriginal) {
            Text(modeHint)
            if (sheet!=null) {
                if (!readable) Text("${sheet.total} processed  ·  ${sheet.cards.count { it.tag==unclassified }} in Your words",
                    style=MaterialTheme.typography.bodySmall)
                if (!readable && sheet.remaining>0 && sheet.kept>0) {
                    TextButton(enabled=enabled,onClick={confirm("Skip all remaining passages?",
                        "This skips all ${sheet.remaining} unreviewed passages, including hidden categories.") {
                        save(Change.Decide(sheet.cards.filter { it.choice==Choice.REVIEW }.map { it.number }.toSet(),Choice.SKIP))
                    }}) { Text("Skip all remaining") }
                }
                if (readable) OutlinedButton(enabled=enabled,onClick={
                    if (draft==null) save(Change.Reopen) else confirm("Replace review draft?",
                        "This starts a draft from the saved view and original. Current draft edits will be lost.") { save(Change.Reopen) }
                }) { Text("Edit a copy") }
            }
            if (draft==null || !readable) {
                Text("Uses only the chosen text on this device. Your original, memory and recall settings stay unchanged.",
                    style=MaterialTheme.typography.bodySmall)
                Button(enabled=enabled && modelReady,onClick={start(true)}) {
                    Text(if (draft==null) "Suggest English labels on device" else "Regenerate labels")
                }
                if (!modelReady) Text("Load a model in Settings for label suggestions.",style=MaterialTheme.typography.bodySmall)
                else Text("Uncertain or unprocessed passages stay in Your words. You can label them yourself.",
                    style=MaterialTheme.typography.bodySmall)
                OutlinedButton(enabled=enabled,onClick={start(false)}) {
                    Text(if (draft==null) "Review excerpts only" else "Restart with excerpts only")
                }
            }
            if (sheet!=null) TextButton(enabled=enabled,onClick={
                confirm(if (readable) "Delete saved view?" else "Discard draft?",
                    "This removes this view and its edits. The original stays intact.") { save(Change.Remove(slot)) }
            }) { Text(if (readable) "Delete saved view" else "Discard draft",color=MaterialTheme.colorScheme.error) }
        }
    }
}

private class Confirmation(val title:String,val description:String,val apply:()->Unit)

@Composable
private fun PassageList(view: Review, sheet: Sheet?, enabled: Boolean, readable: Boolean,
                        interact: ()->Unit, save: (Change)->Unit,
                        plan: (PlanSource)->Unit, rememberOriginal: (PlanSource)->Unit,
                        actions: @Composable ColumnScope.() -> Unit) {
    var filter by remember { mutableStateOf<Label?>(null) }
    var showSource by remember { mutableStateOf(false) }
    var manage by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Card?>(null) }
    var unresolved by remember { mutableStateOf(false) }
    val cards = sheet?.cards.orEmpty()
    val ordered = remember(cards,view.mode) { ReviewPlan.display(cards,view.mode) }
    val labels = remember(cards) { cards.map { it.tag.label }.distinct().sorted() }
    val visible = ordered.filter { (filter==null || it.tag.label==filter) && (!unresolved || it.choice==Choice.REVIEW) }
    val chat = view.input.source as? Source.Chat
    val sourceName = if (chat==null) "Saved journal entry" else "Your messages  ·  #"+chat.messages.joinToString(", #")
    editing?.let { c ->
        EditThought(view.input,c,interact,{editing=null}) { editing=null; save(it) }
    }
    LazyColumn(verticalArrangement=spacing,contentPadding=PaddingValues(bottom=36.dp)) {
        item {
            Text(sourceName,style=MaterialTheme.typography.titleSmall)
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=spacing) {
                TextButton(onClick={showSource=!showSource}) { Text(if (showSource) "Hide original" else "Show original") }
                if (sheet!=null) TextButton(onClick={manage=!manage}) { Text(if (manage) "Hide options" else "Review options") }
            }
        }
        if (showSource) itemsIndexed(view.input.bodies) { i,body ->
            Column(verticalArrangement=spacing) {
                if (chat!=null) Text("Message #${chat.messages[i]}",style=MaterialTheme.typography.labelLarge)
                Text(body)
                HorizontalDivider()
            }
        }
        if (sheet==null || manage) item { Column(verticalArrangement=spacing,content=actions) }
        if (sheet!=null) {
            item {
                if (!readable) {
                    Text("${sheet.total} passages  ·  ${sheet.fallback} originally left in Your words",
                        style=MaterialTheme.typography.bodySmall)
                    if (sheet.remaining==0 && sheet.kept==0) Text("Keep at least one passage to save a view.")
                }
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=spacing) {
                    FilterChip(filter==null && !unresolved,{filter=null;unresolved=false},{Text("All (${cards.size})")})
                    if (!readable) FilterChip(unresolved,{unresolved=!unresolved;filter=null},{Text("Needs review")})
                    labels.forEach { label ->
                        FilterChip(filter==label,{filter=label;unresolved=false},{Text(label.title)})
                    }
                }
                if (visible.isEmpty()) Text("No passages in this filter. Choose All to continue.")
            }
            items(visible,key={it.number}) { c ->
                val quote = view.input.quote(c.span)
                val source = if (chat==null) "Passage ${c.number}" else "Message #${chat.messages[c.span.body]} · Passage ${c.number}"
                val heading = when {
                    view.mode==OutputMode.PLAN && c.tag.label==Label.STEP -> "Possible step ${ordered.indexOf(c)+1}"
                    view.mode==OutputMode.SUMMARY && !readable &&
                        cards.distinctBy { it.tag.label }.take(5).contains(c) -> "Suggested excerpt · ${c.tag.label.title}"
                    else -> c.tag.label.title
                }
                OutlinedCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp),verticalArrangement=spacing) {
                        Text("$heading  ·  ${c.tag.stance.title}",style=MaterialTheme.typography.titleMedium)
                        Text("$source  ·  ${c.span.start}–${c.span.end}",style=MaterialTheme.typography.labelMedium,
                            color=MaterialTheme.colorScheme.primary)
                        Text(if (quote.isBlank()) "Spacing in original" else quote)
                        c.wording?.let {
                            HorizontalDivider()
                            Text(if (c.origin==Origin.EDIT) "Your wording" else "Suggested wording",
                                style=MaterialTheme.typography.labelLarge)
                            Text(it)
                        }
                        if (readable && c.choice == Choice.KEEP) {
                            OutlinedButton(enabled=enabled,onClick={plan(PlanSource.kept(view,c))}) { Text("Plan this") }
                            if (chat != null) TextButton(enabled=enabled,onClick={
                                rememberOriginal(PlanSource.kept(view,c))
                            }) { Text("Remember original message") }
                        }
                        if (!readable) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=spacing) {
                            fun decide(choice: Choice) {
                                save(Change.Decide(setOf(c.number),if (choice==c.choice) Choice.REVIEW else choice))
                            }
                            FilterChip(c.choice==Choice.KEEP,{decide(Choice.KEEP)},{Text("Keep")},enabled=enabled)
                            FilterChip(c.choice==Choice.SKIP,{decide(Choice.SKIP)},{Text("Skip")},enabled=enabled)
                            TextButton(enabled=enabled,onClick={editing=c}) { Text("Edit") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EditThought(input: Reading, card: Card, interact: ()->Unit, cancel: ()->Unit, apply: (Change.Edit)->Unit) {
    val quote = input.quote(card.span)
    var tag by remember { mutableStateOf(card.tag) }
    var wording by remember { mutableStateOf(card.wording.orEmpty()) }
    var limit by remember { mutableStateOf(false) }
    val allowed = remember(card) {
        Label.entries.flatMap { label -> Stance.entries.map { Tag(label,it) } }.filter { ThoughtRules.allowed(input,card.span,it) }
    }
    Dialog(onDismissRequest=cancel,properties=secure) {
        Surface(Modifier.fillMaxSize().trackInput(interact)) {
            Column(Modifier.systemBarsPadding().imePadding().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement=spacing) {
                Text("Edit passage ${card.number}",style=MaterialTheme.typography.titleLarge)
                Text("Original",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                Text(quote)
                HorizontalDivider()
                Text("Category",style=MaterialTheme.typography.titleSmall)
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=spacing) {
                    allowed.distinctBy { it.label }.forEach { value ->
                        FilterChip(tag.label==value.label,{
                            tag=allowed.firstOrNull { it.label==value.label && it.stance==tag.stance } ?: value
                        },{Text(value.label.title)})
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=spacing) {
                    allowed.filter { it.label==tag.label }.forEach { value ->
                        FilterChip(tag==value,{tag=value},{Text(value.stance.title)})
                    }
                }
                PrivateField("Your wording (optional)",wording,false,true,4096,3,{limit=true}) {
                    interact(); wording=it; limit=false
                }
                if (limit) Text("Wording can use up to 4 KiB.")
                Text("Applying an edit returns this passage to review. The original stays unchanged.",
                    style=MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement=spacing) {
                    TextButton(onClick=cancel) { Text("Cancel") }
                    Button(enabled=tag!=card.tag || wording!=card.wording.orEmpty(),onClick={
                        apply(Change.Edit(card.number,tag,wording.takeUnless { it.isBlank() }))
                    }) { Text("Apply edit") }
                }
            }
        }
    }
}
