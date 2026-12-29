package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.Destination
import com.nullxoid.android.edge.vault.SearchHit
import com.nullxoid.android.edge.memory.MemoryUse
import com.nullxoid.android.edge.vault.JournalData
import com.nullxoid.android.edge.vault.Passage
import org.json.JSONArray
import org.json.JSONObject
import android.os.Handler
import android.os.Looper
import com.nullxoid.android.edge.vault.BackupStep
import com.nullxoid.android.edge.vault.ChatPage
import com.nullxoid.android.edge.vault.VaultController
import com.nullxoid.android.edge.vault.VaultPhase
import com.nullxoid.android.edge.vault.VaultStore
import com.nullxoid.android.edge.vault.VaultView
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

internal enum class ChatPhase { IDLE, LOADING, SENDING, GENERATING, SAVING }

internal fun VaultView.allowsChat() =
    phase == VaultPhase.OPEN && step == BackupStep.NONE && !needsRecoveryChoice && offer==null

internal data class ChatView(
    val page: ChatPage? = null,
    val draft: String = "",
    val draftSaved: Boolean = false,
    val phase: ChatPhase = ChatPhase.IDLE,
    val stream: String = "",
    val notice: String = "",
    val focused: Long? = null,
)

/** Only an unlocked, visible vault can read the chat or authorize a transaction or native result. */
internal class PrivateChat(private val vault: VaultController, private val session: InferenceSession) {
    private var recallSignal: android.os.CancellationSignal? = null // main thread only
    private val main = Handler(Looper.getMainLooper())
    private val states = MutableStateFlow(ChatView())
    val state = states.asStateFlow()
    private val gate = Any()
    @Volatile private var screen = 0L
    @Volatile private var turn = 0L

    private fun canEnter(): Boolean = vault.unlocked.value && vault.state.value.allowsChat()

    private fun live(ticket: Long, generation: Long? = null) =
        vault.unlocked.value && screen == ticket && (generation == null || turn == generation)

    private fun fence(ticket: Long, generation: Long? = null): (() -> Unit) -> Unit = { commit ->
        synchronized(gate) {
            check(live(ticket, generation)) { "Chat operation cancelled" }
            commit()
        }
    }

    fun hide() {
        recallSignal?.cancel(); recallSignal = null
        synchronized(gate) {
            screen++
            turn++
            states.value = ChatView()
        }
        session.stopPrivate()
    }

    fun cancelTurn() {
        if (states.value.phase !in listOf(ChatPhase.SENDING, ChatPhase.GENERATING, ChatPhase.SAVING)) return
        recallSignal?.cancel(); recallSignal = null
        synchronized(gate) { turn++; states.value = states.value.copy(stream = "", phase = ChatPhase.IDLE) }
        session.stopPrivate()
        if (vault.unlocked.value) load(0, "Turn stopped.")
    }

    fun show() {
        if (canEnter() && states.value.page == null && states.value.phase == ChatPhase.IDLE) load(0)
    }

    fun expireMemories(deadline: Long) {
        if (states.value.page?.expires != deadline || System.currentTimeMillis() < deadline) return
        hide()
        show()
    }

    fun useEntry(entry: String?) {
        hide()
        if (canEnter()) load(0, refreshJournal=true, change = { db ->
            val id = db.chatPage().id
            db.journalWrite { it.grant(id, entry) }
        })
    }

    fun newChat() = navigate { it.newChat() }
    fun select(number: Long) = navigate { it.selectChat(number) }

    fun deleteChat(id: String) {
        val s = states.value
        if (!canEnter() || vault.state.value.busy || s.page?.id != id ||
            s.phase != ChatPhase.IDLE || !s.draftSaved) return
        val ticket = synchronized(gate) { turn++; ++screen }
        // Drop the old transcript even if reopening the next chat fails.
        states.value = ChatView(phase = ChatPhase.LOADING)
        load(0, "Conversation deleted.", refreshJournal = true) { db ->
            db.deleteChat(id, fence(ticket))
        }
    }

    private fun navigate(change: (VaultStore) -> Unit) {
        val s = states.value
        if (!canEnter() || s.phase != ChatPhase.IDLE || !s.draftSaved) return
        synchronized(gate) { screen++; turn++ }
        load(0, change = change)
    }

    fun openResult(hit: SearchHit, target: Destination.Conversation, done: (Boolean)->Unit) {
        val current = states.value
        if (!canEnter() || current.phase != ChatPhase.IDLE || current.page != null && !current.draftSaved) {
            done(false)
            return
        }
        synchronized(gate) { screen++; turn++ }
        val ticket = screen
        states.value = current.copy(phase=ChatPhase.LOADING)
        var selected: ChatPage? = null
        vault.withUnlockedStore({ db -> selected = db.openChatHit(hit,fence(ticket)) }) { ok ->
            if (!live(ticket)) return@withUnlockedStore
            val page = selected
            states.value = if (ok && page != null) ChatView(page,page.draft,true,focused=target.sequence) else current
            done(ok && page != null)
        }
    }

    fun page(index: Int) {
        val s = states.value
        if (s.phase == ChatPhase.IDLE && s.draftSaved) load(index)
    }

    private fun load(index: Int, notice: String = "", refreshJournal:Boolean=false, change: (VaultStore) -> Unit = {}) {
        if (!vault.unlocked.value) return
        val ticket = screen
        states.value = states.value.copy(phase = ChatPhase.LOADING, stream = "")
        var result: ChatPage? = null
        vault.withUnlockedStore({ db ->
            check(live(ticket))
            change(db)
            result = db.chatPage(index)
        }) { ok ->
            if (!live(ticket)) return@withUnlockedStore
            val page = result
            states.value = if (ok && page != null) {
                if(refreshJournal) vault.refreshJournal("")
                ChatView(page, page.draft, true, notice = notice)
            } else states.value.copy(phase = ChatPhase.IDLE, notice = "Could not open the protected chat. Retry.")
        }
    }

    fun edit(value: String) {
        val s = states.value
        if (!canEnter() || s.page == null || s.phase != ChatPhase.IDLE || s.draft == value) return
        if (value.length > VaultStore.CHAT_INPUT_BYTES || PrivatePrompt.bytes(value) > VaultStore.CHAT_INPUT_BYTES) {
            states.value = s.copy(notice = "This message is too long. Save longer writing as a journal entry.")
            return
        }
        states.value = s.copy(draft = value, draftSaved = false, notice = "")
        saveLatest()
    }

    fun saveLatest() {
        val s=states.value
        val page=s.page ?: return
        if (!canEnter() || s.draftSaved || s.phase!=ChatPhase.IDLE) return
        val ticket=screen
        val text=s.draft
        vault.persistChatDraft(page.id,text) { ok ->
            if(live(ticket) && states.value.draft==text) states.value=states.value.copy(draftSaved=ok,
                notice=if(ok) "" else "Draft could not be saved. Retry before sending.")
        }
    }

    fun send() {
        val s = states.value
        val page = s.page ?: return
        val selected = session.view()
        if (!canEnter() || s.phase != ChatPhase.IDLE || !s.draftSaved || s.draft.isBlank() ||
            page.total > VaultStore.CHAT_MAX_MESSAGES - 2 || selected.phase != InferenceSession.Phase.READY) return
        val ticket = screen
        val generation = synchronized(gate) { ++turn }
        states.value = s.copy(phase = ChatPhase.SENDING, stream = "", notice = "")
        var sent: ChatPage? = null
        var sequence = -1L
        var refs = emptyList<Passage>()
        var direct: DiscussRecall.Answer? = null
        var memory: MemoryUse? = null
        var prepared: PrivatePrompt? = null
        val signal = android.os.CancellationSignal()
        recallSignal = signal
        vault.withUnlockedStore({ db ->
            sequence = db.sendChatDraft(page.id, s.draft, fence(ticket, generation))
            sent = db.chatPage()
            val eligible = db.modelHistory(page.id)
            val recalled = if (page.memoryEnabled && !DiscussRecall.chatOnly(s.draft) &&
                !JournalData.changesTopic(s.draft)) db.memoryForTurn(page.id,s.draft) else null
            if (recalled != null) {
                val result = MemoryTurn.resolve(recalled.first,recalled.second,eligible,s.draft)
                direct = result.answer
                prepared = result.prompt
                memory = result.use
                return@withUnlockedStore
            }
            if (!DiscussRecall.chatOnly(s.draft)) {
                refs = db.readJournal(signal) { it.recallForTurn(page.id, s.draft) }
            }
            signal.throwIfCanceled()
            // Keep the transcript on the unlocked worker during selection.
            val current = checkNotNull(sent)
            direct = DiscussRecall.lookup(s.draft, current.messages, eligible, refs)
            if (direct == null) {
                prepared = try {
                    val context = PrivatePrompt.build(eligible.map { it.role }, eligible.map { it.body }, current.total)
                    val clean = ChatPrompts.currentHistory(context)
                    if (refs.isEmpty()) ChatPrompts.prepare(clean) else {
                        val quotes = JSONArray()
                        for (p in refs) quotes.put(JSONObject().put("title", p.title).put("quotation", p.text))
                        ChatPrompts.journal(clean, quotes.toString())
                    }
                } catch (_: IllegalArgumentException) { null }
            }
        }) { ok ->
            if (recallSignal === signal) recallSignal = null
            if (!live(ticket, generation)) return@withUnlockedStore
            val saved = sent
            if (!ok || saved == null) {
                load(0, "Could not start this turn. Check the transcript and draft before retrying.")
                return@withUnlockedStore
            }
            direct?.let { answer ->
                states.value = ChatView(saved, "", true, phase = ChatPhase.SAVING)
                saveAnswer(saved.id, ticket, generation, refs, answer.text, answer.notice,memory)
                return@withUnlockedStore
            }
            val prompt = prepared
            if (prompt == null) {
                load(0, "Message saved. Its text could not be used as a model prompt.")
                return@withUnlockedStore
            }
            states.value = ChatView(saved, "", true, phase = ChatPhase.GENERATING,
                notice = if (memory != null) "Using one approved memory." else if (refs.isEmpty()) "No journal passage used." else "Using ${refs.size} journal source(s).")
            val started = session.view().selected == selected.selected &&
                session.runPrivate(prompt, listener(saved.id, sequence, ticket, generation, refs,memory))
            if (!started) load(0, "Message saved. The model was unavailable for a reply.")
        }
    }

    private fun saveAnswer(id: String, ticket: Long, generation: Long, refs: List<Passage>, answer: String, notice: String, memory: MemoryUse?) {
        vault.withUnlockedStore({
            it.saveChatAnswer(id, answer, refs, notice.contains("omitted"), notice.contains("limit"), memory, fence(ticket, generation))
        }) { ok ->
            if (live(ticket, generation)) load(0, if (ok) notice else "The reply could not be saved.")
        }
    }

    private fun listener(id: String, sequence: Long, ticket: Long, generation: Long, refs: List<Passage>, memory: MemoryUse?) = object : InferenceSession.PrivateOutput {
        @Volatile private var empty = false
        @Volatile private var pending = ""
        override fun changed(response: String) {
            synchronized(gate) {
                if (live(ticket, generation)) {
                    // Display memory-derived text only after transactional revalidation.
                    if (memory == null) states.value = states.value.copy(stream = response)
                    else pending = response
                }
            }
        }

        override fun notice(message: String) {
            synchronized(gate) { if (live(ticket,generation)) states.value=states.value.copy(notice=listOf(states.value.notice,message).filter { it.isNotBlank() }.joinToString(" ")) }
        }

        override fun emptyReply(retrying: Boolean) {
            empty = !retrying
            changed("")
            notice(if (retrying) "One local retry."
                else "No visible reply. Try rephrasing or switching models.")
        }

        override fun finished(completed: Boolean) {
            // Queue only the turn identity. hide() can drop all accessible response text immediately.
            main.post {
                if (!live(ticket, generation)) return@post
                val answer = if (memory == null) states.value.stream else pending.also { pending = "" }
                if (!completed || answer.isBlank()) {
                    val message = listOf(states.value.notice, "No completed reply was saved.").filter { it.isNotBlank() }.joinToString(" ")
                    if (empty && refs.isEmpty() && memory == null) {
                        states.value = states.value.copy(phase = ChatPhase.SAVING, stream = "")
                        vault.withUnlockedStore({ it.markEmptyTurn(id, sequence, fence(ticket, generation)) }) { ok ->
                            if (live(ticket, generation)) load(0, message + if (ok)
                                " Your message is available for recall in this chat." else " Could not retain this message for recall.")
                        }
                    } else load(0, message)
                    return@post
                }
                val notice=states.value.notice
                states.value = states.value.copy(phase = ChatPhase.SAVING)
                saveAnswer(id, ticket, generation, refs, answer, notice,memory)
            }
        }
    }
}
