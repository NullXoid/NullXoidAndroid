package com.nullxoid.android.edge

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.PrivateField
import com.nullxoid.android.edge.vault.VaultController
import com.nullxoid.android.edge.vault.VaultStore

@Composable
internal fun PrivateChatPanel(chat: PrivateChat, vault: VaultController, model: InferenceSession.Phase) {
    val open by vault.unlocked.collectAsState()
    val protection by vault.state.collectAsState()
    if (!open || !protection.allowsChat()) return
    val s by chat.state.collectAsState()
    val needsLoad = s.page == null && s.phase == ChatPhase.IDLE && s.notice.isEmpty()
    LaunchedEffect(open, chat, needsLoad) { if (needsLoad) chat.show() }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Private chat", style = MaterialTheme.typography.titleLarge)
        val page = s.page
        if (page == null) {
            if (s.notice.isNotEmpty()) {
                Text(s.notice)
                OutlinedButton(onClick = chat::show) { Text("Retry opening chat") }
            }
            return@Column
        }
        val idle = s.phase == ChatPhase.IDLE
        val navigate = idle && s.draftSaved
        Text("Chat ${page.number}", style = MaterialTheme.typography.titleMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            page.previous?.let { prev -> OutlinedButton(onClick = { chat.select(prev) }, enabled = navigate) { Text("Previous chat") } }
            page.next?.let { next -> OutlinedButton(onClick = { chat.select(next) }, enabled = navigate) { Text("Next chat") } }
        }
        OutlinedButton(onClick = chat::newChat, enabled = navigate) { Text("New chat") }
        for (msg in page.messages) {
            Text(if (msg.role == "user") "You" else "Edge", style = MaterialTheme.typography.labelMedium)
            Text(msg.body)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if ((page.page + 1) * VaultStore.CHAT_PAGE_SIZE < page.total) {
                OutlinedButton(onClick = { chat.page(page.page + 1) }, enabled = navigate) { Text("Earlier messages") }
            }
            if (page.page > 0) {
                OutlinedButton(onClick = { chat.page(page.page - 1) }, enabled = navigate) { Text("Later messages") }
            }
        }
        if (s.stream.isNotEmpty()) { Text("Edge", style = MaterialTheme.typography.labelMedium); Text(s.stream) }
        val full = page.total > VaultStore.CHAT_MAX_MESSAGES - 2
        PrivateField("Message (up to 280 UTF-8 bytes)", s.draft, false, idle && !full,
            maxUtf8Bytes = VaultStore.CHAT_INPUT_BYTES, changed = chat::edit)
        if (s.notice.isNotEmpty()) Text(s.notice)
        if (!s.draftSaved && idle && s.notice.isNotEmpty()) {
            OutlinedButton(onClick = chat::saveLatest) { Text("Retry saving draft") }
        }
        if (full) Text("This chat is full. Start a new chat to continue.")
        else if (idle && model != InferenceSession.Phase.READY) Text("Load an installed model to send.")
        if (s.phase in listOf(ChatPhase.SENDING, ChatPhase.GENERATING, ChatPhase.SAVING)) {
            Button(onClick = chat::cancelTurn) { Text("Stop reply") }
        } else {
            Button(onClick = chat::send, enabled = navigate && !full && s.draft.isNotBlank() &&
                model == InferenceSession.Phase.READY) { Text("Send privately") }
        }
    }
}
