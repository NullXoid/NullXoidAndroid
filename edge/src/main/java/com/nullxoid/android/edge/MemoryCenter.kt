package com.nullxoid.android.edge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.memory.*
import com.nullxoid.android.edge.vault.PlanSource
import com.nullxoid.android.edge.vault.WorkBlock
import com.nullxoid.android.edge.vault.PrivateField
import com.nullxoid.android.edge.vault.VaultController
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

internal suspend fun awaitMemoryExpiry(deadline: Long) {
    while (true) {
        val left = deadline - System.currentTimeMillis()
        if (left <= 0) return
        delay(minOf(left, 10_000L))
    }
}

private fun dateText(t: Long) = DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM,FormatStyle.SHORT)
    .format(Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()))
private fun expiry(t: Long?) = t?.let { "Expires " + dateText(it) } ?: "No expiry"
private fun MemoryItem.scopeText() = chatNumber?.let { "Chat $it only" } ?: "All chats"
private fun MemoryItem.sourceText() = sourceNumber?.let { "Your message in Chat $it" } ?: "Entered manually"
private fun MemoryItem.title() = MemoryTopics.label(revision.fact.topic).replaceFirstChar { it.uppercase() }

@Composable
private fun Heading(text: String) = Text(text,Modifier.semantics { heading() },
    style=MaterialTheme.typography.headlineMedium,fontWeight=FontWeight.SemiBold)

@Composable
private fun Hint(text: String) = Text(text,style=MaterialTheme.typography.bodyMedium,
    color=MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Chips(options: List<String>, current: Int, choose: (Int) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, label ->
            FilterChip(selected=current==i,onClick={ choose(i) },label={Text(label)})
        }
    }
}

@Composable
private fun FactCard(item: MemoryItem, status: String, open: (() -> Unit)? = null) {
    val r = item.revision
    Card(Modifier.fillMaxWidth(), colors=CardDefaults.cardColors(
        containerColor=MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
            Text("$status · " + item.category.label,style=MaterialTheme.typography.labelLarge,
                color=MaterialTheme.colorScheme.primary)
            Text(item.title(), style=MaterialTheme.typography.titleMedium, fontWeight=FontWeight.Bold)
            Text(r.fact.value)
            Hint(item.scopeText()+" · "+expiry(r.fact.expiresAt))
            Hint(item.sourceText()+"\n"+dateText(r.confirmedAt))
            if (open != null) OutlinedButton(onClick=open) { Text("Review memory") }
        }
    }
}

@Composable
internal fun MemoryCenter(vault: VaultController, original: PlanSource?, match: String?, clearSource: () -> Unit) {
    val from = original?.writer
    var generation by remember { mutableIntStateOf(0) }
    var view by remember { mutableStateOf<MemorySnapshot?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var failed by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<MemoryItem?>(null) }
    var editing by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf<MemoryChange?>(null) }
    var filter by remember { mutableIntStateOf(0) }
    var search by remember { mutableStateOf("") }

    Returnable(com.nullxoid.android.edge.vault.ReturnArea.MEMORY,
        view!=null && from==null && match==null && selected==null && !editing && !busy &&
            confirm==null && search.isEmpty() && !failed)
    fun reload() {
        view=null
        selected=null
        editing=false
        confirm=null
        failed=false
        generation++
    }
    LaunchedEffect(generation,from) {
        try {
            val snapshot = vault.readForScreen { db,signal ->
                original?.let { source -> db.readPlanning(signal) { it.open(source) } }
                db.memorySnapshot(from) }
            view=snapshot
            if (generation == 0 && match != null) {
                selected = snapshot.heads.firstOrNull { it.revision.id == match }
                if (selected == null) message="That memory is no longer available."
            }
            if (from != null && snapshot.enabled) editing=true
            snapshot.nextExpiry?.let {
                awaitMemoryExpiry(it)
                message="An expiry was reached. Review the updated list."
                reload()
            }
        } catch (cancel: CancellationException) { throw cancel }
        catch (_: Exception) { failed=true }
    }
    val current=view
    if (current==null) {
        Heading("Memory")
        if (failed) {
            Text("Could not open these memories. Return to the list or try again.")
            OutlinedButton(onClick={ clearSource(); reload() }) { Text("Reload") }
        } else LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    fun submit(change: MemoryChange) {
        if (busy) return
        busy=true
        vault.changeMemory(current,change,original) { ok ->
            busy=false
            if (!ok) {
                message="The vault changed or the save failed. Review the current facts and try again."
            } else {
                message=when(change) {
                    is MemoryChange.Switch -> if(change.enabled) "Memory is on." else "Memory is off."
                    is MemoryChange.Forget -> "Memory and linked replies removed."
                    is MemoryChange.Save -> "Saved in the encrypted vault."
                }
                if (change !is MemoryChange.Switch) {
                    filter=0
                    search=""
                }
            }
            if (!ok || change !is MemoryChange.Switch) clearSource()
            reload()
        }
    }
    fun cancelEdit() {
        editing=false
        if (from!=null) { clearSource(); reload() }
    }
    BackHandler(enabled=editing || selected!=null || busy) {
        if(!busy) { if(editing) cancelEdit() else selected=null }
    }

    val pending=confirm
    if(pending!=null) {
        val forget=pending is MemoryChange.Forget
        val on=(pending as? MemoryChange.Switch)?.enabled==true
        AlertDialog(onDismissRequest={ if(!busy) confirm=null },
            title={ Text(if(forget) "Forget this memory?" else if(on) "Turn on memory?" else "Turn off memory?") },
            text={ Column(Modifier.verticalScroll(rememberScrollState())) {
                if (pending is MemoryChange.Forget) {
                    Text(MemoryTopics.label(pending.expected.fact.topic),fontWeight=FontWeight.Bold)
                    Text(pending.expected.fact.value)
                    Text("All versions and linked replies will be deleted. Your original messages and existing backups will remain.")
                } else if (on) Text("Discuss can use the approved memories listed here, including any restored from backup. Nothing is saved automatically. You choose the scope of every new fact.")
                else Text("Discuss will stop using saved memories. Linked replies will be removed from all chats. Your saved facts and original messages stay in the vault.")
            } },
            confirmButton={ Button(enabled=!busy,onClick={submit(pending)}) {
                Text(if(forget) "Forget memory" else if(on) "Turn on" else "Turn off")
            } },dismissButton={TextButton(enabled=!busy,onClick={confirm=null}) { Text("Cancel") }})
    }
    val item = selected
    if (editing) {
        MemoryEditor(current,from,item,busy,::cancelEdit,::submit)
        return
    }
    if (item!=null) {
        MemoryDetail(vault,current,item,{ selected=null },{editing=true},
            {confirm=MemoryChange.Forget(item.revision)})
        return
    }
    val shown = current.heads.filter {
        (filter==0 || it.category.ordinal==filter-1) &&
            (it.title().contains(search.trim(),true)||it.revision.fact.value.contains(search.trim(),true))
    }.sortedByDescending { it.revision.confirmedAt }
    LazyColumn(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp),
        contentPadding=PaddingValues(bottom=24.dp)) {
        item { PageHeading("Memory") }
        item {
            Surface(shape=MaterialTheme.shapes.large, color=MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.fillMaxWidth().padding(16.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                        DestinationSymbol(EdgePage.MEMORY,MaterialTheme.colorScheme.primary)
                        Text(if(current.enabled) "Memory is on" else "Memory is off",style=MaterialTheme.typography.titleMedium)
                    }
                    Text(if(current.enabled) "Discuss can recall approved facts by topic. Nothing is saved automatically."
                        else "You can review saved facts here. Turn on Memory to use them in Discuss.",
                        style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    if(from!=null) Text("Turn on memory to review your message before saving.")
                    OutlinedButton(onClick={confirm=MemoryChange.Switch(!current.enabled)}) {
                        Text(if(current.enabled) "Turn off memory" else "Turn on memory")
                    }
                }
            }
        }
        if(message.isNotEmpty()) item { Text(message,color=MaterialTheme.colorScheme.primary) }
        if(current.enabled) item {
            Button(onClick={ editing=true },modifier=Modifier.fillMaxWidth()) { Text("Add memory") }
        }
        if (current.heads.isEmpty()) item {
            Text("No saved memories",style=MaterialTheme.typography.titleMedium)
            Hint("Try “Preferred name” or “Favorite color”. You can also tap Remember on your own messages in Discuss.")
        } else {
            item { PrivateField("Search memories",search,false,true,256,1,singleLineSearch=true) { search=it } }
            item { Chips(listOf("All")+Category.entries.map { it.label },filter) { filter=it } }
            item { Hint("Showing "+shown.size+" of "+current.heads.size+" · Selected chat "+current.number) }
            items(shown,key={it.revision.id}) { row ->
                FactCard(row,if(current.enabled) "Current" else "Paused") { selected=row }
            }
        }
    }
}

@Composable
private fun MemoryDetail(vault: VaultController, view: MemorySnapshot, item: MemoryItem,
                         back: () -> Unit, edit: () -> Unit, forget: () -> Unit) {
    val showCards=LocalCards.current
    val origin=item.revision.fact.origin
    var expanded by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf<String?>(null) }
    val history = view.items.filter { it.revision.id==item.revision.id }.drop(1)
    if(expanded && origin is MemorySource.Writer) LaunchedEffect(origin) {
        text = try { vault.readForScreen { db,_ -> db.memorySource(WriterRef(origin.conversation,origin.sequence)) } }
        catch(cancel: CancellationException) { throw cancel }
        catch(_: Exception) { "Original message unavailable." }
    }
    LazyColumn(Modifier.fillMaxSize(),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        item { TextButton(onClick=back) { Text("All memories") } }
        item { FactCard(item,if(view.enabled) "Current" else "Paused") }
        item {
            Hint("Ask Discuss “What is my "+MemoryTopics.label(item.revision.fact.topic)+"?”")
            if (origin is MemorySource.Writer) {
                TextButton(onClick={expanded=!expanded}) { Text(if(expanded) "Hide original" else "View original message") }
                if (expanded) Text(text ?: "Opening message…")
                TextButton(onClick={showCards(com.nullxoid.android.edge.vault.CardAnchor.Writer(
                    WriterRef(origin.conversation,origin.sequence)))}) { Text("Connections") }
            }
        }
        if(view.enabled) item { Button(onClick=edit,modifier=Modifier.fillMaxWidth()) { Text("Edit memory") } }
        item { OutlinedButton(onClick=forget,modifier=Modifier.fillMaxWidth()) {
            Text("Forget memory",color=MaterialTheme.colorScheme.error)
        } }
        item { Text("Version history",style=MaterialTheme.typography.titleLarge) }
        if(history.isEmpty()) item { Hint("No earlier versions.") }
        items(history,key={it.revision.number}) { FactCard(it,"Historical") }
    }
}

@Composable
private fun MemoryEditor(view: MemorySnapshot, from: WriterRef?, item: MemoryItem?, busy: Boolean,
                         cancel: () -> Unit, submit: (MemoryChange) -> Unit) {
    val old=item?.revision
    val origin = remember(item,from) {
        old?.fact?.origin ?: from?.let { MemorySource.Writer(it.chat,it.sequence) } ?: MemorySource.Manual
    }
    val suggestion=remember(view) {
        view.sourceText?.let { text ->
            MemoryTopics.suggestion(text) ?: Regex("""I prefer ([1-9][0-9]{0,2})-minute work blocks[.]?""",
                RegexOption.IGNORE_CASE).matchEntire(text.trim())?.let {
                val duration = it.groupValues[1]+" minutes"
                if (WorkBlock.parse(duration) != null) "work_block" to duration else null
            }
        }
    }
    var topic by remember { mutableStateOf(MemoryTopics.label(old?.fact?.topic ?: suggestion?.first.orEmpty())) }
    var value by remember { mutableStateOf(old?.fact?.value ?: suggestion?.second ?:
        view.sourceText?.takeIf { it.length <= 256 && it.none(Char::isISOControl) }.orEmpty()) }
    var category by remember { mutableStateOf(item?.category ?: if (suggestion?.first == "work_block") Category.PREFERENCES else Category.IDENTITY) }
    val local=(origin as? MemorySource.Writer)?.conversation ?: old?.fact?.scope?.key() ?: view.chat
    val number = if (local==view.chat) view.number else item?.chatNumber ?: item?.sourceNumber
    var across by remember { mutableStateOf(old?.fact?.scope == MemoryScope.AllChats) }
    val keep = old?.fact?.expiresAt
    val periods = listOf(0,1,7,30,90)
    var duration by remember { mutableIntStateOf(if(keep!=null) -1 else 0) }
    var review by remember { mutableStateOf<Proposal?>(null) }
    var limit by remember { mutableStateOf(false) }
    val key = MemoryTopics.key(topic)
    val valid = key!=null && value.isNotBlank() && value.length <= 256 && value.none { it.isISOControl() }
    val approved=review
    val source = item?.sourceText() ?: if (from!=null) "Your message in Chat "+view.number else "Entered manually"
    BackHandler(enabled=approved!=null || busy) { if(!busy) review=null }
    key(approved) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            if (approved!=null) {
                val global=approved.scope==MemoryScope.AllChats
                val collides=view.collision(approved,old)
                Heading("Review memory")
                Hint(category.label+" · "+source)
                Text(MemoryTopics.label(approved.topic).replaceFirstChar { it.uppercase() },
                    style=MaterialTheme.typography.titleLarge)
                Text(approved.value)
                if(old!=null) {
                    HorizontalDivider()
                    Hint("Replaces")
                    Text(old.fact.value)
                    Hint("This creates a revision and removes replies linked to the old value.")
                }
                HorizontalDivider()
                Text(if(global) "Available across all chats" else "Only in Chat $number",
                    color=MaterialTheme.colorScheme.primary, fontWeight=FontWeight.Bold)
                Text(expiry(approved.expiresAt))
                if (origin is MemorySource.Writer) Hint("Deleting the source chat also deletes this memory and its linked replies.")
                if (collides) Text("That topic already exists in this scope. Edit its current memory instead.",
                    color=MaterialTheme.colorScheme.error)
                Button(enabled=!busy && !collides, modifier=Modifier.fillMaxWidth(),onClick={
                    val action=if(global) Approval.SAVE_ACROSS_CHATS else Approval.SAVE_IN_THIS_CHAT
                    submit(MemoryChange.Save(approved,category,action,old))
                }) { Text(if(global) "Save across all chats" else "Save in Chat $number") }
                OutlinedButton(enabled=!busy,onClick={review=null}) { Text("Back to editing") }
            } else {
                Heading(if(old==null) "Add memory" else "Edit memory")
                Hint(source)
                view.sourceText?.let {
                    Surface(shape=MaterialTheme.shapes.medium,color=MaterialTheme.colorScheme.surfaceContainer) {
                        Text(it,Modifier.fillMaxWidth().heightIn(max=148.dp).verticalScroll(rememberScrollState()).padding(12.dp))
                    }
                }
                if(old==null) {
                    PrivateField("Topic",topic,false,true,64,1,{limit=true},true) { topic=it;limit=false }
                    Hint(if(key==null) "Use a short English topic such as “Preferred name”. Start with a letter."
                        else "Ask “What is my "+MemoryTopics.label(key)+"?”")
                } else Text(item.title(),style=MaterialTheme.typography.titleMedium)
                PrivateField("Fact",value,false,true,1024,2,{limit=true}) {value=it;limit=false}
                if (limit || value.length>256 || value.any { it.isISOControl() })
                    Text("Use one line, up to 64 bytes for a topic and 256 characters for a fact.",
                        color=MaterialTheme.colorScheme.error)
                else Hint(value.length.toString()+" / 256 characters · One line")
                if (key == "work_block") Hint("For planning, choose Preferences and a duration like “45 minutes” (5–240). Applying it to a plan is optional.")
                Text("Category",fontWeight=FontWeight.Medium)
                Chips(Category.entries.map { it.label },category.ordinal) { category=Category.entries[it] }
                Text("Where can Discuss use it?",fontWeight=FontWeight.Medium)
                Chips(listOf("Chat $number only","All chats"),if(across) 1 else 0) { across=it==1 }
                Text("Expiry",fontWeight=FontWeight.Medium)
                if(keep!=null) FilterChip(selected=duration==-1,onClick={duration=-1},label={Text("Keep "+dateText(keep))})
                Chips(listOf("Never","1 day","7 days","30 days","90 days"),periods.indexOf(duration)) { duration=periods[it] }
                Hint("Expiry removes the memory and linked replies. Existing backups and original messages remain.")
                Button(modifier=Modifier.fillMaxWidth(),enabled=valid && !busy && !limit,onClick={
                    val until = when(duration) {
                        -1 -> keep
                        0 -> null
                        else -> System.currentTimeMillis()+duration*86_400_000L
                    }
                    review=Proposal(checkNotNull(key),value.trim(),origin,
                        if(across) MemoryScope.AllChats else MemoryScope.Chat(local),until)
                }) {Text("Review before saving")}
            }
            TextButton(enabled=!busy,onClick=cancel) { Text("Cancel") }
            Spacer(Modifier.height(12.dp))
        }
    }
}
