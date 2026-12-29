package com.nullxoid.android.edge

import com.nullxoid.android.edge.memory.MemoryTopics
import com.nullxoid.android.edge.memory.WriterRef
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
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
    source:(String)->Unit,settings:()->Unit, rememberWriter:(PlanSource)->Unit, organize:((String)->Unit)?=null, visits: EdgeVisits?=null) {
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
    val origin=remember(protection.epoch,page.id,page.page,s.focused) {
        visits?.chat?.takeIf { it.chat==page.id && it.page==page.page && it.focus==s.focused &&
            it.sequence in page.sequences }
    }
    val list=remember(protection.epoch,page.id,page.page,s.focused) {
        if(origin==null) LazyListState() else LazyListState(page.sequences.indexOf(origin.sequence)+1,origin.offset)
    }
    var expanded by remember(protection.epoch,page.id,page.page,s.focused) { mutableStateOf<Long?>(null) }
    Returnable(com.nullxoid.android.edge.vault.ReturnArea.DISCUSS,
        controls && !choose && !confirmDelete && expanded==null && s.draft.isEmpty())
    androidx.activity.compose.BackHandler(enabled=expanded!=null) { expanded=null }
    val showCards=LocalCards.current
    LaunchedEffect(idle) { if (!idle) expanded=null }
    var follow by remember(page.id,page.page,s.focused) { mutableStateOf(s.focused == null && origin==null) }
    LaunchedEffect(page.id,page.page,s.focused) {
        if(origin!=null) return@LaunchedEffect
        val focus = s.focused ?: return@LaunchedEffect
        val position = page.sequences.indexOf(focus)
        if (position >= 0) list.scrollToItem(position+1)
    }
    // Only a stable sequence and pixel offset survive a side trip to another screen.
    val livePage by rememberUpdatedState(page)
    val liveFollow by rememberUpdatedState(follow)
    DisposableEffect(list) {
        onDispose {
            val seq=livePage.sequences.getOrNull(list.firstVisibleItemIndex-1)
            visits?.chat=if(seq==null || liveFollow) null else
                ChatPosition(page.id,page.page,seq,list.firstVisibleItemScrollOffset,s.focused)
        }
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
            PageHeading("Discuss",Modifier.weight(1f))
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
        if(page.scope!=null && !compact) Surface(shape=RoundedCornerShape(16.dp),
            color=MaterialTheme.colorScheme.surfaceContainer) {
            Row(Modifier.padding(start=14.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically) {
                Text("Using this entry only.",Modifier.weight(1f),style=MaterialTheme.typography.labelLarge)
                TextButton(enabled=controls,onClick={chat.useEntry(null)}) {Text("End sharing")}
            }
        } else if (!compact) Text("Offline · This chat and matching entries you allow for recall.",style=MaterialTheme.typography.labelMedium)
        LazyColumn(state=list,modifier=Modifier.weight(1f).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            item {
                if (compact && !keyboard) TextButton(enabled=controls,onClick={choose=true}) { Text("Chat ${page.number} ▾") }
                if((page.page+1)*VaultStore.CHAT_PAGE_SIZE<page.total) TextButton(enabled=controls,onClick={chat.page(page.page+1)}) {Text("Earlier messages")}
            }
            for((indexInPage,msg) in page.messages.withIndex()) item {
                val mine=msg.role=="user"
                Column(Modifier.fillMaxWidth().padding(top=6.dp),horizontalAlignment=if(mine) Alignment.End else Alignment.Start) {
                    if (page.sequences[indexInPage]==s.focused)
                        Text("Search match",style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
                    val sequence=page.sequences[indexInPage]
                    val actions=expanded==sequence
                    val who=if(mine) "You" else "NullXoid"
                    if (!keyboard && (mine || msg.memoryTopic==null)) Row(verticalAlignment=Alignment.CenterVertically) {
                        if(!mine) Text(who,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                        ToolButton(if(actions) Glyph.CLOSE else Glyph.MORE,
                            if(actions) "Close actions" else if(mine) "Message actions" else "Reply actions",
                            enabled=idle && !protection.busy) { expanded=if(actions) null else sequence }
                        if(mine) Text(who,style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
                    } else Text(who,Modifier.padding(bottom=5.dp),style=MaterialTheme.typography.labelMedium,
                        color=MaterialTheme.colorScheme.onSurfaceVariant)
                    Surface(shape=RoundedCornerShape(18.dp,18.dp,if(mine) 5.dp else 18.dp,if(mine) 18.dp else 5.dp),
                        color=if(mine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer) {
                        if(mine) Text(msg.body,Modifier.padding(12.dp)) else Text(journalMarkdown(msg.body),Modifier.padding(12.dp))
                    }
                    if(msg.omitted) Text("Earlier messages omitted",style=MaterialTheme.typography.labelSmall)
                    if(msg.limited) Text("Reply reached its limit",style=MaterialTheme.typography.labelSmall)
                    for((index, id) in msg.sources.withIndex()) {
                        TextButton(onClick={source(id)}) { Text("Journal source · " + (labels[id] ?: "Entry ${index+1}")) }
                    }
                    if (mine && actions && !keyboard) {
                        val ref = WriterRef(page.id,sequence)
                        val allowed=controls && !protection.busy
                        MessageTray {
                            TrayAction("Plan this",EdgePage.CALENDAR,allowed) {
                                expanded=null
                                vault.planFrom(PlanSource.message(ref,msg.body))
                            }
                            TrayAction("Remember",EdgePage.MEMORY,allowed) {
                                expanded=null
                                rememberWriter(PlanSource.message(ref,msg.body))
                            }
                            TrayAction("Connections",null,allowed) {
                                expanded=null
                                showCards(CardAnchor.Writer(ref))
                            }
                        }
                    } else if (msg.memoryTopic != null) {
                        Text("Saved memory · " + MemoryTopics.label(msg.memoryTopic),
                            style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.primary)
                    } else if(!mine && actions && !keyboard) {
                        FilledTonalButton(modifier=Modifier.arrive().padding(top=4.dp),enabled=!protection.busy,onClick={
                            expanded=null
                            var full = false
                            vault.withUnlockedStore({
                                try { it.saveAnswerAsEntry(page.id,msg) }
                                catch (capacity: com.nullxoid.android.edge.vault.JournalFullException) { full=true; throw capacity }
                            }) { ok ->
                                vault.refreshJournal(if(ok) "✓ Saved locally" else if(full)
                                    "Journal capacity reached. This reply is still in Discuss." else "The source changed. Reopen the reply.")
                            }
                        }) {
                            DestinationSymbol(EdgePage.JOURNAL,LocalContentColor.current)
                            Spacer(Modifier.width(8.dp))
                            Text("Save to journal")
                        }
                    }
                }
            }
            item {
                if(s.stream.isNotEmpty()) {Text("NullXoid",style=MaterialTheme.typography.labelLarge);Text(journalMarkdown(s.stream))}
                if (compact && s.notice.isNotBlank()) Text(s.notice, style=MaterialTheme.typography.labelMedium)
                if (compact && protection.message=="✓ Saved locally") Text(protection.message,style=MaterialTheme.typography.labelMedium)
                if(page.page>0) TextButton(enabled=controls,onClick={chat.page(page.page-1)}) {Text("Later messages")}
            }
        }
        if(!compact && !follow && page.page==0 && list.canScrollForward) TextButton(onClick={follow=true},modifier=Modifier.align(Alignment.End)) {Text("Latest messages")}
        if(!compact && s.notice.isNotBlank()) Text(s.notice,style=MaterialTheme.typography.labelMedium)
        if(!compact && protection.message=="✓ Saved locally") Text(protection.message,style=MaterialTheme.typography.labelMedium)
        val full=page.total>VaultStore.CHAT_MAX_MESSAGES-2
        var longMessage by remember { mutableStateOf(false) }
        if(longMessage) Text("This message is too long. Keep longer writing in Journal.")
        if (compact && page.scope != null && idle) {
            TextButton(enabled=controls,onClick={chat.useEntry(null)}) {
                Text("Using one entry · End sharing",style=MaterialTheme.typography.labelMedium)
            }
        } else if(model!=InferenceSession.Phase.READY && idle) {
            TextButton(onClick=settings) { Text("Load a model") }
        } else if (full) Text("Conversation full",style=MaterialTheme.typography.labelMedium)
        Surface(shape=RoundedCornerShape(26.dp),color=MaterialTheme.colorScheme.surfaceContainerHigh) {
            Row(Modifier.fillMaxWidth().padding(start=16.dp,end=4.dp,top=4.dp,bottom=4.dp),
                verticalAlignment=Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) {
                    PrivateField("Message",s.draft,false,idle && !full,VaultStore.CHAT_INPUT_BYTES,1,
                        {longMessage=true},showLabel=false) { longMessage=false; chat.edit(it) }
                }
                if(s.phase in listOf(ChatPhase.SENDING,ChatPhase.GENERATING,ChatPhase.SAVING))
                    ToolButton(Glyph.STOP,"Stop",filled=true,action=chat::cancelTurn)
                else ToolButton(Glyph.SEND,"Send",filled=true,
                    enabled=controls && !full && s.draft.isNotBlank() && model==InferenceSession.Phase.READY,
                    action=chat::send)
            }
        }
        if(!s.draftSaved && idle && s.notice.isNotBlank()) TextButton(onClick=chat::saveLatest){Text("Retry saving draft")}
    }
}

@Composable
private fun MessageTray(content: @Composable RowScope.()->Unit) {
    Surface(Modifier.padding(top=6.dp).arrive(),shape=RoundedCornerShape(20.dp),
        color=MaterialTheme.colorScheme.surfaceContainerHigh) {
        Row(Modifier.fillMaxWidth().padding(4.dp),verticalAlignment=Alignment.CenterVertically,content=content)
    }
}

@Composable
private fun RowScope.TrayAction(label: String, page: EdgePage?, enabled: Boolean, action: ()->Unit) {
    TextButton(action,Modifier.weight(1f),enabled=enabled,contentPadding=PaddingValues(horizontal=2.dp,vertical=7.dp)) {
        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(4.dp)) {
            if(page==null) LineIcon(Glyph.LINK) else DestinationSymbol(page,LocalContentColor.current)
            Text(label,style=MaterialTheme.typography.labelMedium,textAlign=androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}
