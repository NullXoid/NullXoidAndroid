package com.nullxoid.android.edge

import com.nullxoid.android.edge.memory.MemoryTopics
import com.nullxoid.android.edge.memory.WriterRef
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*

/** Text styling only. Generated links, HTML, images and code have no execution or network handlers. */
internal fun journalMarkdown(markdown: String) = buildAnnotatedString {
    val spans=Regex("""(\*\*[^*\n]+\*\*|__[^_\n]+__|\x60[^\x60\n]+\x60|\*[^*\n]+\*)""")
    var code=false
    for((i,raw) in markdown.lines().withIndex()) {
        val line=raw.trimStart()
        if(line.startsWith("```")) { code=!code; continue }
        if(length>0 && i>0) append("\n")
        if(code) { withStyle(SpanStyle(fontFamily=FontFamily.Monospace)){append(raw)}; continue }
        val heading=Regex("^#{1,6}\\s+").find(line)
        val clean=(if(heading!=null) line.substring(heading.range.last+1) else line)
            .replace(Regex("^[-*] "), "• ").replace(Regex("""!?\[([^\]]*)\]\([^)]*\)"""),"$1")
        withStyle(SpanStyle(fontWeight=if(heading!=null) FontWeight.SemiBold else FontWeight.Normal)) {
            var last=0
            for(hit in spans.findAll(clean)) {
                append(clean.substring(last,hit.range.first))
                val t=hit.value
                val bold=t.startsWith("**") || t.startsWith("__")
                val width=if(bold)2 else 1
                val style=when { bold->SpanStyle(fontWeight=FontWeight.Bold); t.startsWith("`")->SpanStyle(fontFamily=FontFamily.Monospace)
                    else->SpanStyle(fontStyle=FontStyle.Italic) }
                withStyle(style){append(t.substring(width,t.length-width))}
                last=hit.range.last+1
            }
            append(clean.substring(last))
        }
    }
}

@Composable
internal fun PrivateChatPanel(chat: PrivateChat,vault: VaultController,model:InferenceSession.Phase,
    source:(String)->Unit,settings:()->Unit, rememberWriter:(PlanSource)->Unit, organize:((String)->Unit)?=null) {
    val protection by vault.state.collectAsState()
    val s by chat.state.collectAsState()
    val page=s.page
    LaunchedEffect(chat,protection.epoch,s.page==null,s.phase) {
        if(protection.allowsChat() && s.page==null && s.phase==ChatPhase.IDLE && s.notice.isEmpty()) chat.show()
    }
    if(!protection.allowsChat()) return
    if(page==null) {
        Text(s.notice.ifBlank { "Opening conversation…" })
        if(s.notice.isNotBlank()) TextButton(onClick=chat::show) { Text("Retry") }
        return
    }
    LaunchedEffect(page.expires) {
        page.expires?.let { deadline ->
            awaitMemoryExpiry(deadline)
            chat.expireMemories(deadline)
        }
    }
    val sourceIds = remember(page) { page.messages.flatMap { it.sources }.distinct() }
    var labels by remember(protection.epoch, protection.journalVersion, sourceIds) { mutableStateOf(emptyMap<String, String>()) }
    LaunchedEffect(protection.epoch, protection.journalVersion, sourceIds) {
        if (sourceIds.isNotEmpty()) {
            try { labels = vault.queryJournal { sourceIds.mapNotNull { id ->
                summary(id)?.let { row -> id to row.title.ifBlank { row.preview.take(40) } }
            }.toMap() } }
            catch (stop: kotlinx.coroutines.CancellationException) { throw stop }
            catch (_: Exception) { /* The stable source can still be opened and checked by ID. */ }
        }
    }
    var choose by remember(protection.epoch, page.id) { mutableStateOf(false) }
    var confirmDelete by remember(protection.epoch, page.id) { mutableStateOf(false) }
    val idle=s.phase==ChatPhase.IDLE
    val controls=idle && s.draftSaved
    val list=rememberLazyListState()
    var follow by remember(page.id,page.page,s.focused) { mutableStateOf(s.focused == null) }
    LaunchedEffect(page.id,page.page,s.focused) {
        val focus = s.focused ?: return@LaunchedEffect
        val position = page.sequences.indexOf(focus)
        if (position >= 0) list.scrollToItem(position+1)
    }
    LaunchedEffect(list) {
        snapshotFlow { list.isScrollInProgress to list.canScrollForward }.collect { (moving,hasLater) ->
            if(moving) follow=!hasLater
        }
    }
    LaunchedEffect(page.id,page.page,page.messages.size,s.stream,follow) {
        if(follow && !list.isScrollInProgress && page.page==0) {
            withFrameNanos { }
            if(follow && !list.isScrollInProgress) {
                val last=page.messages.size+1
                val height=list.layoutInfo.visibleItemsInfo.lastOrNull { it.index==last }?.size ?: 0
                list.scrollToItem(last,height)
            }
        }
    }
    val keyboard = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val compact = keyboard || LocalConfiguration.current.screenHeightDp < 490
    Column(Modifier.fillMaxSize().padding(vertical=4.dp)) {
        if (!compact) Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Text("Discuss",Modifier.weight(1f),style=MaterialTheme.typography.headlineMedium)
            TextButton(enabled=controls,onClick={choose=true}) {Text("Chat ${page.number} ▾")}
        }
        if(choose) AlertDialog(onDismissRequest={choose=false},title={Text("Conversations")},text={
            Column(Modifier.verticalScroll(rememberScrollState())) {
                page.previous?.let { TextButton(onClick={choose=false;chat.select(it)}) {Text("Previous chat")} }
                page.next?.let { TextButton(onClick={choose=false;chat.select(it)}) {Text("Next chat")} }
                if (organize!=null) TextButton(enabled=controls && !protection.busy && page.total>0,
                    onClick={choose=false;organize(page.id)}) { Text("Organize my messages") }
                TextButton(onClick={choose=false;chat.newChat()}) {Text("New conversation")}
                TextButton(enabled=controls && !protection.busy, onClick={choose=false;confirmDelete=true}) {
                    Text("Delete conversation", color=MaterialTheme.colorScheme.error)
                }
            }},confirmButton={TextButton(onClick={choose=false}){Text("Close")}})
        if (confirmDelete) AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete Chat ${page.number}?") },
            text = { Text("This removes the conversation, its draft, organized views, grants and memories tied to this chat. Replies using those memories are removed across chats. Existing backups and journal entries stay intact.",
                Modifier.verticalScroll(rememberScrollState())) },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Keep chat") } },
            confirmButton = {
                TextButton(enabled = controls && !protection.busy, onClick = {
                    confirmDelete = false
                    chat.deleteChat(page.id)
                }) { Text("Delete chat", color = MaterialTheme.colorScheme.error) }
            })
        if(page.scope!=null && !compact) Row(verticalAlignment=Alignment.CenterVertically) {
            Text("Using this entry only.",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
            TextButton(enabled=controls,onClick={chat.useEntry(null)}) {Text("End sharing")}
        } else if (!compact) Text("Offline · This chat and matching entries you allow for recall.",style=MaterialTheme.typography.labelMedium)
        LazyColumn(state=list,modifier=Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            item {
                if (compact && !keyboard) TextButton(enabled=controls,onClick={choose=true}) { Text("Chat ${page.number} ▾") }
                if((page.page+1)*VaultStore.CHAT_PAGE_SIZE<page.total) TextButton(enabled=controls,onClick={chat.page(page.page+1)}) {Text("Earlier messages")}
            }
            for((indexInPage,msg) in page.messages.withIndex()) item {
                val mine=msg.role=="user"
                Column(Modifier.fillMaxWidth(),horizontalAlignment=if(mine) Alignment.End else Alignment.Start) {
                    if (page.sequences[indexInPage]==s.focused)
                        Text("Search match",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                    Text(if(mine)"You" else "NullXoid",style=MaterialTheme.typography.labelLarge)
                    Surface(shape=MaterialTheme.shapes.medium,color=if(mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface) {
                        if(mine) Text(msg.body,Modifier.padding(12.dp)) else Text(journalMarkdown(msg.body),Modifier.padding(8.dp))
                    }
                    if(msg.omitted) Text("Earlier messages omitted",style=MaterialTheme.typography.labelSmall)
                    if(msg.limited) Text("Reply reached its limit",style=MaterialTheme.typography.labelSmall)
                    for((index, id) in msg.sources.withIndex()) {
                        TextButton(onClick={source(id)}) { Text("Journal source · " + (labels[id] ?: "Entry ${index+1}")) }
                    }
                    if (mine) {
                        Row {
                            val ref = WriterRef(page.id,page.sequences[indexInPage])
                            TextButton(enabled=controls && !protection.busy, onClick={
                                vault.planFrom(PlanSource.message(ref,msg.body))
                            }) { Text("Plan this") }
                            TextButton(enabled=controls && !protection.busy, onClick={
                                rememberWriter(PlanSource.message(ref,msg.body))
                            }) { Text("Remember") }
                        }
                    } else if (msg.memoryTopic != null) {
                        Text("Saved memory · " + MemoryTopics.label(msg.memoryTopic),
                            style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                    } else TextButton(enabled=!protection.busy,onClick={
                        var full = false
                        vault.withUnlockedStore({ try { it.saveAnswerAsEntry(page.id,msg) }
                            catch (capacity: com.nullxoid.android.edge.vault.JournalFullException) { full = true; throw capacity } }) { ok ->
                            vault.refreshJournal(if (ok) "✓ Saved locally" else if (full) "Journal capacity reached. This reply is still in Discuss." else "The source changed. Reopen the reply.")
                        }
                    }) {Text("Save to journal")}
                }
            }
            item {
                if(s.stream.isNotEmpty()) {Text("NullXoid",style=MaterialTheme.typography.labelLarge);Text(journalMarkdown(s.stream))}
                if (compact && s.notice.isNotBlank()) Text(s.notice, style=MaterialTheme.typography.labelMedium)
                if (compact && protection.message=="✓ Saved locally") Text(protection.message,style=MaterialTheme.typography.labelMedium)
                if(page.page>0) TextButton(enabled=controls,onClick={chat.page(page.page-1)}) {Text("Later messages")}
            }
        }
        if(!compact && !follow && page.page==0) TextButton(onClick={follow=true},modifier=Modifier.align(Alignment.End)) {Text("Latest messages")}
        HorizontalDivider()
        if(!compact && s.notice.isNotBlank()) Text(s.notice,style=MaterialTheme.typography.labelMedium)
        if(!compact && protection.message=="✓ Saved locally") Text(protection.message,style=MaterialTheme.typography.labelMedium)
        val full=page.total>VaultStore.CHAT_MAX_MESSAGES-2
        var longMessage by remember { mutableStateOf(false) }
        if(longMessage) Text("This message is too long. Keep longer writing in Journal.")
        PrivateField("Message",s.draft,false,idle && !full,VaultStore.CHAT_INPUT_BYTES,1,{longMessage=true}) { longMessage=false; chat.edit(it) }
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
            if (compact && page.scope != null && idle) {
                TextButton(modifier = Modifier.weight(1f), enabled=controls, onClick={chat.useEntry(null)}) {
                    Text("Using one entry · End sharing", style=MaterialTheme.typography.labelMedium)
                }
            } else if(model!=InferenceSession.Phase.READY && idle) TextButton(onClick=settings) {Text("Load a model")}
            else Text(if(full)"Conversation full" else if(idle)"Ready · local CPU" else "Working locally",style=MaterialTheme.typography.labelMedium)
            if(s.phase in listOf(ChatPhase.SENDING,ChatPhase.GENERATING,ChatPhase.SAVING)) Button(onClick=chat::cancelTurn){Text("Stop")}
            else Button(onClick=chat::send,enabled=controls && !full && s.draft.isNotBlank() && model==InferenceSession.Phase.READY){Text("Send")}
        }
        if(!s.draftSaved && idle && s.notice.isNotBlank()) TextButton(onClick=chat::saveLatest){Text("Retry saving draft")}
    }
}
