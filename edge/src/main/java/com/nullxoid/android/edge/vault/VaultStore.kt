package com.nullxoid.android.edge.vault

import com.nullxoid.android.edge.memory.*
import com.nullxoid.android.edge.organize.*
import android.system.Os
import android.system.OsConstants
import android.os.CancellationSignal
import android.database.sqlite.SQLiteFullException
import net.zetetic.database.DatabaseErrorHandler
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicLong

internal class JournalFullException(cause: Throwable? = null) :
    IllegalStateException("Journal capacity reached", cause)

data class VaultMessage @JvmOverloads constructor(val role: String, val body: String, val sources: List<String> = emptyList(), val omitted: Boolean = false, val limited: Boolean = false, val memoryTopic: String? = null)
internal data class ChatPage(
    val number: Long, val id: String, val draft: String, val messages: List<VaultMessage>,
    val total: Int, val page: Int, val previous: Long?, val next: Long?, val scope: String? = null,
    val sequences: List<Long> = emptyList(), val memoryEnabled: Boolean = false, val expires: Long? = null,
)

/** One worker-side store per app-private vault directory. All record data lives inside SQLCipher. */
class VaultStore(val root: File) {
    private class OpenVault(val directory: File, val key: ByteArray, val db: SQLiteDatabase) {
        val climbs = ClimbCheckpoints()
        fun close() {
            climbs.clear()
            try { db.close() } finally { key.fill(0) }
        }
    }

    private val pointer = File(root, "current")
    private val inUse = mutableSetOf<File>()
    private var active: OpenVault? = null
    private val epoch = AtomicLong()
    private val validations = CopyOnWriteArraySet<CancellationSignal>()
    private val changes = MutableStateFlow(0L)
    internal val searchVersion = changes.asStateFlow()
    private var revision: Long
        get() = changes.value
        set(value) { changes.value=value }

    @Synchronized fun exists(): Boolean = pointer.exists()

    @Synchronized fun wrappedKey(): ByteArray {
        val wrapper = File(currentDirectory(), WRAPPER)
        check(wrapper.isFile && wrapper.length() in 1L..MAX_WRAPPER_BYTES)
        return wrapper.readBytes()
    }

    /** An interrupted directory sync can leave two recoverable generations. Keep both device keys. */
    @Synchronized internal fun retainsWrapper(wrapped: ByteArray): Boolean {
        if (!root.exists()) return false
        val keys = DeviceKeyring()
        val candidate = keys.alias(wrapped)
        Files.newDirectoryStream(root.toPath()).use { paths ->
            var examined = 0
            for (path in paths) {
                if (++examined > 256) return true
                if (!GENERATION.matches(path.fileName.toString())) continue
                val file = File(path.toFile(), WRAPPER)
                if (!file.isFile || file.length() !in 1L..MAX_WRAPPER_BYTES) return true
                val saved = file.readBytes()
                try {
                    if (keys.alias(saved) == candidate) return true
                } finally { saved.fill(0) }
            }
        }
        return false
    }

    @Synchronized fun create(master: ByteArray, wrapped: ByteArray) {
        check(!exists()) { "A vault already exists" }
        val dir = newGeneration()
        var candidate: OpenVault? = null
        try {
            val prepared = connect(dir, master, fresh = true)
            candidate = prepared
            saveWrapper(dir, wrapped)
            val previous = publish(prepared, prepareSelection(dir))
            finishPublication(previous)
        } finally {
            inUse.remove(dir)
            if (active?.directory != dir) discard(candidate, dir)
        }
    }

    @Synchronized fun open(master: ByteArray) {
        check(active == null) { "Vault already open" }
        val prepared = connect(currentDirectory(), master, fresh = false)
        active = prepared
        epoch.incrementAndGet()
        runCatching { syncDirectory(root); prune(prepared.directory) }
    }

    /** Revoke long operations immediately when the UI locks, even if its DB worker is occupied. */
    fun cancelPendingIO() {
        epoch.incrementAndGet()
        validations.forEach { it.cancel() }
    }

    @Synchronized fun close() {
        cancelPendingIO()
        val previous = active
        active = null
        previous?.close()
    }

    fun entry(id: String): VaultEntry? = readJournal { it.entry(id) }
    fun entryExists(id: String): Boolean = readJournal { it.exists(id) }

    @Synchronized internal fun beginSearch(signal: CancellationSignal) = cancellableRead(signal) {
        val now = System.currentTimeMillis()
        val expiry = database().rawQuery("SELECT min(expiry) FROM memories WHERE expiry>?",
            arrayOf(now.toString()),signal).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getLong(0) else null
        }
        SearchSnapshot(epoch.get(),revision,now,expiry)
    }

    @Synchronized internal fun <T> search(snapshot: SearchSnapshot, signal: CancellationSignal,
                                         read: (VaultSearch) -> T): T = cancellableRead(signal) {
        if (snapshot.epoch != epoch.get() || snapshot.version != revision || !snapshot.current())
            throw SearchChanged()
        read(VaultSearch(database(),signal,snapshot)).also { if (!snapshot.current()) throw SearchChanged() }
    }

    /** Only the explicit Open in Discuss gesture changes selection. Resolve the exact page first. */
    @Synchronized internal fun openChatHit(hit: SearchHit, commit: (() -> Unit) -> Unit): ChatPage {
        val destination = search(hit.snapshot,CancellationSignal()) { it.read(hit).target } as Destination.Conversation
        val db = database()
        val index = destination.sequence?.let { sequence ->
            db.rawQuery("SELECT count(*) FROM messages WHERE conversation_id=? AND sequence>?",
                arrayOf(destination.id,sequence.toString())).use { c ->
                check(c.moveToFirst())
                c.getInt(0)/CHAT_PAGE_SIZE
            }
        } ?: 0
        fencedChatWrite(db,commit) {
            db.execSQL("UPDATE chats SET selected=0 WHERE selected=1")
            db.compileStatement("UPDATE chats SET selected=1 WHERE number=? AND conversation_id=?").use {
                it.bindLong(1,destination.number)
                it.bindString(2,destination.id)
                check(it.executeUpdateDelete()==1 && hit.snapshot.current())
            }
        }
        return chatPage(index).also {
            check(it.id == destination.id && (destination.sequence == null || destination.sequence in it.sequences))
        }
    }

    @Synchronized internal fun <T> browse(signal: CancellationSignal, read: (JournalBrowse) -> T): T =
        cancellableRead(signal) { read(JournalBrowse(database(), signal)) }

    @Synchronized internal fun <T> readJournal(signal: CancellationSignal = CancellationSignal(),
                                                read: (JournalData) -> T): T =
        cancellableRead(signal) { read(JournalData(database(), signal)) }

    private inline fun <T> cancellableRead(signal: CancellationSignal, read: () -> T): T {
        val ticket = epoch.get()
        validations.add(signal)
        try {
            signal.throwIfCanceled()
            checkEpoch(ticket)
            val value = read()
            signal.throwIfCanceled()
            checkEpoch(ticket)
            return value
        } finally { validations.remove(signal) }
    }
    @Synchronized internal fun agenda(day: java.time.LocalDate, signal: CancellationSignal) =
        cancellableRead(signal) { Planner(database()).read(day, signal) }

    @Synchronized internal fun taskChoices(search: String, offset: Int, signal: CancellationSignal) =
        cancellableRead(signal) { Planner(database()).tasks(search, offset, signal) }

    @Synchronized internal fun taskActivities(taskId: String, offset: Int, signal: CancellationSignal) =
        cancellableRead(signal) { Planner(database()).activities(taskId, offset, signal) }


    @Synchronized internal fun <T> climb(signal:CancellationSignal, read:ClimbData.()->T) =
        cancellableRead(signal) { ClimbData(database(),signal,revision,active?.climbs).read() }

    @Synchronized internal fun currentTimer() = Connections(database()).timer()

    @Synchronized internal fun calendarWeek(day: java.time.LocalDate, signal: CancellationSignal) =
        cancellableRead(signal) { Connections(database()).week(day, signal) }

    @Synchronized internal fun updateCalendar(operation: (Connections) -> Unit, commit: (() -> Unit) -> Unit) {
        val db = database()
        fencedChatWrite(db,commit) { operation(Connections(db,revision,active?.climbs)) }
    }

    @Synchronized internal fun <T> readPlanning(signal: CancellationSignal, read: (PlanningData) -> T) =
        cancellableRead(signal) { read(PlanningData(database(),signal)) }

    @Synchronized internal fun connected(anchor: CardAnchor, showPlans: Boolean, signal: CancellationSignal) =
        cancellableRead(signal) { CardData(database(),signal).read(anchor,showPlans) }

    @Synchronized internal fun confirmPlan(session: Planning, review: PlanPreview, overlap: Boolean,
                                           signal: CancellationSignal, commit: (() -> Unit) -> Unit) {
        session.submit(review,overlap)
        val db = database()
        val ticket = epoch.get()
        signal.throwIfCanceled()
        sweepMemory(db)
        fencedChatWrite(db,{ mark ->
            commit {
                checkEpoch(ticket)
                signal.throwIfCanceled()
                check(session.active() && review.fresh())
                mark()
            }
        }) {
            val data = PlanningData(db,signal)
            data.verify(session.source,review.block)
            check(review.conflicts.unchanged(data.conflicts(review.item,session.zone)))
            Connections(db,revision,active?.climbs).save(review.item,SessionChoice())
            if (review.link) CardData(db,signal).attach(review.item.id,session.source,review.block)
        }
    }

    @Synchronized internal fun confirmMove(session: Moving, review: MoveReview, overlap: Boolean,
                                            signal: CancellationSignal, commit: (() -> Unit) -> Unit) {
        session.submit(review,overlap)
        val db=database()
        val ticket=epoch.get()
        signal.throwIfCanceled()
        fencedChatWrite(db,{ mark ->
            commit {
                checkEpoch(ticket)
                signal.throwIfCanceled()
                check(session.active())
                mark()
            }
        }) { Connections(db,revision,active?.climbs).move(session,review,signal) }
    }

    @Synchronized internal fun answerOnce(session: Asking, review: Disclosure, signal: CancellationSignal) =
        readPlanning(signal) { data ->
            session.submit(review)
            data.verify(session.item,review.fields)
            val answer = review.fields.answer(review.question,session.zone)
            data.verify(session.item,review.fields)
            check(session.active())
            answer
        }

    @Synchronized internal fun writeReflection(title: String, body: String, commit: (() -> Unit) -> Unit) {
        require(body.isNotBlank() && fits(body, MAX_ENTRY_BYTES) && fits(title,512))
        val db = database()
        fencedChatWrite(db,commit) {
            insertPrivateEntry(db, UUID.randomUUID().toString(), title, body, System.currentTimeMillis())
        }
    }

    @Synchronized internal fun writePlan(item: PlanItem, delete: Boolean, commit: (() -> Unit) -> Unit) {
        val db = database()
        fencedChatWrite(db, commit) { Planner(db,active?.climbs).write(item, delete) }
    }

    private fun sweepMemory(db: SQLiteDatabase) {
        val data = MemoryData(db)
        if ((data.nextExpiry() ?: return) <= System.currentTimeMillis()) {
            tx(db) { if (MemoryData(db).expire()) revision++ }
        }
    }

    @Synchronized internal fun memorySnapshot(ref: WriterRef? = null): MemorySnapshot {
        val db = database()
        if (number(db, "SELECT count(*) FROM chats") == 0L) newChat()
        sweepMemory(db)
        return MemoryData(db).snapshot(ref)
    }

    @Synchronized internal fun memorySource(ref: WriterRef): String = MemoryData(database()).source(ref)

    @Synchronized internal fun readOrganization(source: Source, mode: OutputMode, signal: CancellationSignal = CancellationSignal()) =
        OrganizationData(database(),signal).read(source,mode)

    @Synchronized internal fun checkOrganizationSource(expected: Reading, signal: CancellationSignal) =
        OrganizationData(database(),signal).checkSource(expected)

    @Synchronized internal fun writerPage(id: String, page: Int, signal: CancellationSignal) =
        OrganizationData(database(),signal).writerPage(id,page)

    @Synchronized internal fun changeOrganization(view: Review, change: Change, commit: (() -> Unit) -> Unit) {
        val db = database()
        val ticket = epoch.get()
        fencedChatWrite(db,commit) {
            OrganizationData(db).applyChange(view,change)
            checkEpoch(ticket)
        }
    }

    @Synchronized internal fun changeMemory(view: MemorySnapshot, change: MemoryChange, original: PlanSource? = null, commit: (() -> Unit) -> Unit) {
        val db = database()
        val ticket = epoch.get()
        sweepMemory(db)
        fencedChatWrite(db, commit) {
            if (original != null && change is MemoryChange.Save) {
                original.verify(OrganizationData(db))
                val writer = checkNotNull(original.writer)
                val from = change.reviewed.origin as MemorySource.Writer
                check(from.conversation == writer.chat && from.sequence == writer.sequence)
            }
            MemoryData(db).apply(view, change)
            checkEpoch(ticket)
        }
    }

    @Synchronized internal fun memoryForTurn(chat: String, question: String): Pair<MemoryMatch,MemoryUse>? {
        val db = database()
        sweepMemory(db)
        return MemoryData(db).lookup(chat, question)
    }

    @Synchronized internal fun journalWrite(operation: (JournalData) -> Unit) {
        val db = database()
        tx(db) { operation(JournalData(db)) }
        revision++
    }

    @Synchronized fun saveEntry(id: String?, body: String) = writeEntry(id, body, null, false)
    @Synchronized fun commitEntry(id: String?, body: String, title: String? = null) = writeEntry(id, body, title, true)

    private fun insertPrivateEntry(db: SQLiteDatabase, record: String, title: String, body: String, now: Long) {
        if (number(db,"SELECT count(*) FROM entries") >= MAX_ENTRIES) throw JournalFullException()
        db.execSQL("INSERT INTO entries VALUES(?,?,?)",arrayOf<Any>(record,body,now))
        db.execSQL("INSERT INTO journal VALUES(?,?,?,1,0)",arrayOf<Any>(record,title,now))
        JournalIndex.writeEntry(db,record,title,body)
    }

    private fun writeEntry(id: String?, body: String, title: String?, clearDraft: Boolean): String {
        require(body.isNotBlank() && fits(body, MAX_ENTRY_BYTES) && fits(title.orEmpty(),512))
        val db = database()
        val record = id ?: UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        tx(db) {
            if (id == null) {
                insertPrivateEntry(db, record, title.orEmpty(), body, now)
            } else {
                val oldTitle = db.rawQuery("SELECT e.body,j.title FROM entries e JOIN journal j ON j.entry=e.id WHERE e.id=?",
                    arrayOf(id)).use { c ->
                    check(c.moveToFirst()) { "Entry no longer exists" }
                    val existing = c.getString(1)
                    if (c.getString(0) == body && (title == null || existing == title)) null else existing
                }
                if (oldTitle != null) {
                    JournalData(db).invalidate(id)
                    // Explicit edits create the writer's independent version of a saved reply.
                    db.delete("saved_sources","copy=?",arrayOf(id))
                    db.compileStatement("UPDATE entries SET body=?,modified=? WHERE id=?").use {
                        it.bindString(1,body); it.bindLong(2,now); it.bindString(3,id)
                        check(it.executeUpdateDelete()==1)
                    }
                    if (title != null) db.execSQL("UPDATE journal SET title=? WHERE entry=?",arrayOf(title,id))
                    JournalIndex.writeEntry(db, id, title ?: oldTitle, body)
                }
            }
            if (clearDraft) db.execSQL("DELETE FROM drafts")
        }
        revision++
        return record
    }

    @Synchronized fun deleteEntry(id: String) = delete(id,false)
    @Synchronized fun deleteEditedEntry(id: String) = delete(id,true)
    private fun delete(id: String, clearDraft: Boolean) {
        val db=database()
        tx(db) {
            JournalData(db).invalidate(id)
            db.delete("entries","id=?",arrayOf(id))
            if(clearDraft) db.execSQL("DELETE FROM drafts")
        }
        revision++
    }

    @Synchronized fun readDraft(): String =
        database().rawQuery("SELECT body FROM drafts WHERE slot=1", emptyArray<String>()).use { c ->
            if (c.moveToFirst()) c.getString(0) else ""
        }

    @Synchronized fun saveDraft(text: String) {
        require(fits(text, MAX_DRAFT_BYTES))
        val db = database()
        if (text.isEmpty()) db.execSQL("DELETE FROM drafts")
        else db.execSQL("INSERT OR REPLACE INTO drafts(slot,body) VALUES(1,?)", arrayOf(text))
        revision++
    }

    @Synchronized fun recoveryAcknowledged(): Boolean =
        number(database(), "SELECT count(*) FROM settings WHERE name='recovery_ack'") == 1L

    @Synchronized fun acknowledgeRecovery() {
        database().execSQL("INSERT OR IGNORE INTO settings(name) VALUES('recovery_ack')")
        revision++
    }

    /** Audio never enters the text index or a model prompt. Keep the existing draft intact. */
    @Synchronized internal fun writeVoice(body: String, audio: ByteArray?, commit: (() -> Unit) -> Unit) {
        require(body.isNotBlank() && fits(body,MAX_ENTRY_BYTES) && '\u0000' !in body)
        require(audio==null || (audio.size in 2..VOICE_BYTES && audio.size%2==0))
        val db=database()
        val entry=UUID.randomUUID().toString()
        fencedChatWrite(db,commit) {
            insertPrivateEntry(db,entry,"Voice note",body,System.currentTimeMillis())
            if(audio!=null) db.execSQL("INSERT INTO attachments(id,entry_id,name,payload) VALUES(?,?,?,?)",
                arrayOf<Any>(UUID.randomUUID().toString(),entry,VOICE_NAME,audio))
        }
    }

    @Synchronized internal fun voiceId(entry: String) = database().rawQuery(
        """SELECT id FROM attachments WHERE entry_id=? AND name=? AND length(payload) BETWEEN 2 AND ?
        AND length(payload)%2=0 LIMIT 1""",arrayOf(entry,VOICE_NAME,VOICE_BYTES.toString())).use {
            if(it.moveToFirst()) it.getString(0) else null
        }

    @Synchronized fun addAttachment(entryId: String, name: String, bytes: ByteArray): String {
        require(fits(name, 1024) && bytes.size <= MAX_ATTACHMENT_BYTES)
        val id = UUID.randomUUID().toString()
        database().execSQL("INSERT INTO attachments(id,entry_id,name,payload) VALUES(?,?,?,?)",
            arrayOf(id, entryId, name, bytes))
        revision++
        return id
    }

    @Synchronized fun attachment(id: String): ByteArray {
        val db = database()
        val length = db.rawQuery("SELECT length(payload) FROM attachments WHERE id=?", arrayOf(id)).use { c ->
            check(c.moveToFirst()) { "Attachment no longer exists" }
            c.getLong(0)
        }
        check(length in 0L..MAX_ATTACHMENT_BYTES.toLong())
        val bytes = ByteArray(length.toInt())
        // A complete photo can exceed the platform CursorWindow size. Read small BLOB slices.
        var offset = 0
        while (offset < bytes.size) {
            val count = minOf(64 * 1024, bytes.size - offset)
            val chunk = db.rawQuery("SELECT substr(payload,?,?) FROM attachments WHERE id=?",
                arrayOf((offset + 1).toString(), count.toString(), id)).use { c ->
                check(c.moveToFirst())
                c.getBlob(0)
            }
            check(chunk.size == count)
            chunk.copyInto(bytes, offset)
            chunk.fill(0)
            offset += count
        }
        return bytes
    }

    @Synchronized fun appendMessage(conversationId: String, role: String, body: String) {
        require(conversationId.isNotBlank() && fits(conversationId, 256))
        require(role == "user" || role == "assistant")
        require(fits(body, MAX_ENTRY_BYTES))
        val db = database()
        tx(db) {
            val count = db.rawQuery("SELECT count(*) FROM messages WHERE conversation_id=?",
                arrayOf(conversationId)).use { c -> check(c.moveToFirst()); c.getInt(0) }
            check(count < 256) { "Conversation limit reached" }
            db.execSQL("INSERT INTO messages(conversation_id,role,body) VALUES(?,?,?)",
                arrayOf(conversationId, role, body))
        }
        revision++
    }

    @Synchronized fun conversationTurns(conversationId: String): List<VaultMessage> {
        val rows = mutableListOf<VaultMessage>()
        database().rawQuery("SELECT role,body FROM messages WHERE conversation_id=? ORDER BY sequence",
            arrayOf(conversationId)).use { c ->
            while (c.moveToNext()) rows += VaultMessage(c.getString(0), c.getString(1))
        }
        return rows
    }

    @Synchronized fun messages(conversationId: String): List<String> =
        conversationTurns(conversationId).map { it.body }

    /** Page zero shows the most recent messages. Chat numbers are stable across model changes. */
    @Synchronized internal fun chatPage(page: Int = 0): ChatPage {
        val db = database()
        if (number(db, "SELECT count(*) FROM chats") == 0L) newChat()
        sweepMemory(db)
        val memory = MemoryData(db)
        db.rawQuery("SELECT number,conversation_id,draft FROM chats ORDER BY selected DESC,number DESC LIMIT 1",
            emptyArray<String>()).use { chat ->
            check(chat.moveToFirst())
            val number = chat.getLong(0)
            val id = chat.getString(1)
            val total = messageCount(db, id)
            val p = page.coerceIn(0, (maxOf(1, total) - 1) / CHAT_PAGE_SIZE)
            val rows = ArrayList<VaultMessage>()
            val sequences = ArrayList<Long>()
            db.rawQuery("SELECT m.role,m.body,m.sequence,COALESCE(s.omitted,0),COALESCE(s.limited,0),mem.topic FROM messages m LEFT JOIN memory_links ml ON ml.message=m.sequence LEFT JOIN memories mem ON mem.id=ml.id AND mem.rev=ml.rev LEFT JOIN reply_status s ON s.message=m.sequence WHERE m.conversation_id=? ORDER BY m.sequence DESC LIMIT ? OFFSET ?",
                arrayOf(id, CHAT_PAGE_SIZE.toString(), (p * CHAT_PAGE_SIZE).toString())).use { c ->
                while (c.moveToNext()) {
                    sequences += c.getLong(2)
                    rows += VaultMessage(c.getString(0),c.getString(1),JournalData(db).sources(c.getLong(2)),
                        c.getInt(3)==1,c.getInt(4)==1,c.getString(5))
                }
            }
            db.rawQuery("SELECT max(CASE WHEN number<? THEN number END),min(CASE WHEN number>? THEN number END) FROM chats",
                arrayOf(number.toString(), number.toString())).use { neighbors ->
                check(neighbors.moveToFirst())
                return ChatPage(number, id, chat.getString(2), rows.asReversed(), total, p,
                    if (neighbors.isNull(0)) null else neighbors.getLong(0),
                    if (neighbors.isNull(1)) null else neighbors.getLong(1), JournalData(db).scope(id),
                    sequences.asReversed(),memory.enabled,memory.nextExpiry())
            }
        }
    }

    /** Pair adjacent rows before filtering. Never replay a cited answer, or pair across a gap. */
    @Synchronized internal fun modelHistory(chat: String): List<VaultMessage> {
        val rows = mutableListOf<VaultMessage>()
        database().rawQuery("""SELECT m.role,CASE WHEN EXISTS(
            SELECT 1 FROM sources s WHERE s.message=m.sequence) OR EXISTS(
            SELECT 1 FROM memory_links ml WHERE ml.message=m.sequence) THEN NULL ELSE m.body END,
            EXISTS(SELECT 1 FROM empty_turns e WHERE e.message=m.sequence)
            FROM messages m WHERE m.conversation_id=? ORDER BY m.sequence DESC LIMIT $CHAT_MAX_MESSAGES""",
            arrayOf(chat)).use { c ->
            if (!c.moveToFirst() || c.getString(0) != "user" || c.isNull(1)) return emptyList()
            rows += VaultMessage("user", c.getString(1))
            // Scan the bounded transcript for facts before budgeting role pairs for generation.
            var answer: String? = null
            while (c.moveToNext()) {
                if (c.getString(0) == "assistant") {
                    answer = if (c.isNull(1)) null else c.getString(1)
                    continue
                }
                val reply = answer
                answer = null
                // Only a clean, unsourced empty completion can stand alone. Unmarked
                // user rows include cancellations, old gaps and invalidated sources.
                if (reply == null && c.getInt(2) == 0) continue
                val question = c.getString(1)
                if (reply != null) rows += VaultMessage("assistant", reply)
                rows += VaultMessage("user", question)
            }
        }
        return rows.asReversed()
    }

    /** Delete exactly the confirmed, still-selected chat. Messages predate the chats
     * table and have no foreign key to it. Their dependent records cascade. */
    @Synchronized internal fun deleteChat(id: String, commit: (() -> Unit) -> Unit) {
        val db = database()
        fencedChatWrite(db, commit) {
            val number = db.rawQuery("SELECT number FROM chats WHERE conversation_id=? AND selected=1",
                arrayOf(id)).use { check(it.moveToFirst()); it.getLong(0) }
            db.delete("org_sets","chat=?",arrayOf(id))
            MemoryData(db).deleteChat(id)
            db.delete("messages", "conversation_id=?", arrayOf(id))
            check(db.delete("chats", "conversation_id=? AND selected=1", arrayOf(id)) == 1)
            // Keep existing numbers stable. Prefer the previous conversation, then the next.
            db.execSQL("""UPDATE chats SET selected=1 WHERE number=COALESCE(
                (SELECT max(number) FROM chats WHERE number<?), (SELECT min(number) FROM chats))""",
                arrayOf(number))
            db.execSQL("""INSERT INTO chats(conversation_id,draft,selected)
                SELECT ?,'',1 WHERE NOT EXISTS(SELECT 1 FROM chats)""", arrayOf(UUID.randomUUID().toString()))
        }
    }

    @Synchronized internal fun newChat() {
        val db = database()
        tx(db) {
            db.execSQL("UPDATE chats SET selected=0 WHERE selected=1")
            db.execSQL("INSERT INTO chats(conversation_id,draft,selected) VALUES(?,'',1)",
                arrayOf(UUID.randomUUID().toString()))
        }
        revision++
    }

    @Synchronized internal fun selectChat(number: Long) {
        val db = database()
        tx(db) {
            db.execSQL("UPDATE chats SET selected=0 WHERE selected=1")
            db.compileStatement("UPDATE chats SET selected=1 WHERE number=?").use {
                it.bindLong(1, number)
                check(it.executeUpdateDelete() == 1)
            }
        }
        revision++
    }

    @Synchronized internal fun chatDraft(id: String, body: String, commit: (() -> Unit) -> Unit) {
        require(fits(body, CHAT_INPUT_BYTES))
        val db = database()
        fencedChatWrite(db, commit) {
            db.compileStatement("UPDATE chats SET draft=? WHERE conversation_id=? AND selected=1").use {
                it.bindString(1, body); it.bindString(2, id)
                check(it.executeUpdateDelete() == 1)
            }
        }
    }

    /** Reserve space for the assistant too. A crash after commit preserves the sent message exactly once. */
    @Synchronized internal fun sendChatDraft(id: String, expected: String, commit: (() -> Unit) -> Unit): Long {
        require(expected.isNotBlank() && fits(expected, CHAT_INPUT_BYTES))
        val db = database()
        var sequence = -1L
        fencedChatWrite(db, commit) {
            check(messageCount(db, id) <= CHAT_MAX_MESSAGES - 2)
            db.compileStatement("UPDATE chats SET draft='' WHERE conversation_id=? AND selected=1 AND draft=?").use {
                it.bindString(1, id); it.bindString(2, expected)
                check(it.executeUpdateDelete() == 1)
            }
            db.compileStatement("INSERT INTO messages(conversation_id,role,body) VALUES(?,'user',?)").use {
                it.bindString(1, id); it.bindString(2, expected)
                sequence = it.executeInsert()
                check(sequence != -1L)
            }
        }
        return sequence
    }

    @Synchronized internal fun markEmptyTurn(id: String, sequence: Long, commit: (() -> Unit) -> Unit) {
        val db = database()
        fencedChatWrite(db, commit) {
            db.compileStatement("""INSERT INTO empty_turns(message)
                SELECT m.sequence FROM messages m JOIN chats c ON c.conversation_id=m.conversation_id
                WHERE c.selected=1 AND c.conversation_id=? AND m.sequence=? AND m.role='user'
                AND m.sequence=(SELECT max(sequence) FROM messages WHERE conversation_id=c.conversation_id)""").use {
                it.bindString(1, id); it.bindLong(2, sequence)
                check(it.executeInsert() == sequence)
            }
        }
    }

    @Synchronized internal fun saveChatAnswer(id: String, body: String, refs: List<Passage> = emptyList(), omitted: Boolean = false, limited: Boolean = false, memory: MemoryUse? = null, commit: (() -> Unit) -> Unit) {
        require(body.isNotBlank() && body.length <= 16384)
        val db = database()
        fencedChatWrite(db, commit) {
            check(messageCount(db, id) < CHAT_MAX_MESSAGES)
            db.compileStatement("INSERT INTO messages(conversation_id,role,body) SELECT conversation_id,'assistant',? FROM chats WHERE conversation_id=? AND selected=1").use {
                it.bindString(1, body); it.bindString(2, id)
                val seq = it.executeInsert()
                check(seq != -1L)
                if (memory != null) {
                    check(refs.isEmpty())
                    MemoryData(db).link(id,seq,memory)
                }
                if(omitted || limited) db.execSQL("INSERT INTO reply_status VALUES(?,?,?)",arrayOf<Any>(seq,if(omitted)1 else 0,if(limited)1 else 0))
                val journal = JournalData(db)
                journal.requireSources(id,refs)
                for (p in refs) {
                    db.execSQL("INSERT INTO sources VALUES(?,?,?)", arrayOf<Any>(seq, p.id, p.revision))
                    if (p.part >= 0) db.execSQL("INSERT INTO source_parts VALUES(?,?,?)", arrayOf<Any>(seq, p.id, p.part))
                }
            }
        }
    }

    @Synchronized internal fun saveAnswerAsEntry(chat: String, message: VaultMessage) {
        require(message.role=="assistant" && message.memoryTopic==null)
        val db=database()
        tx(db) {
            val journal=JournalData(db)
            val sourceIds=message.sources.toSet()
            val found=db.rawQuery("SELECT sequence FROM messages WHERE conversation_id=? AND role='assistant' AND body=? AND NOT EXISTS (SELECT 1 FROM memory_links WHERE message=messages.sequence)",
                arrayOf(chat,message.body)).use { c ->
                var match=false
                while(!match && c.moveToNext()) match=journal.sources(c.getLong(0)).toSet()==sourceIds
                match
            }
            check(found) { "Source answer changed" }
            val copy=saveEntry(null,message.body)
            for(source in sourceIds) db.execSQL("INSERT INTO saved_sources VALUES(?,?)",arrayOf(copy,source))
        }
    }

    private fun messageCount(db: SQLiteDatabase, id: String): Int =
        db.rawQuery("SELECT count(*) FROM messages WHERE conversation_id=?", arrayOf(id)).use {
            check(it.moveToFirst()); it.getInt(0)
        }

    private fun fencedChatWrite(db: SQLiteDatabase, commit: (() -> Unit) -> Unit, write: () -> Unit) {
        db.beginTransaction()
        try {
            write()
            // The UI revocation gate only covers the in-memory success decision, never disk I/O.
            var approved = false
            commit { db.setTransactionSuccessful(); approved = true }
            check(approved) { "Chat operation cancelled" }
        } finally { db.endTransaction() }
        revision++
    }

    /** Copy a quiescent SQLCipher file under the store lock. Provider I/O happens outside it. */
    fun backup(out: OutputStream, secret: ByteArray) {
        val snapshot: File
        val master: ByteArray
        val ticket: Long
        synchronized(this) {
            val vault = checkNotNull(active) { "Vault locked" }
            ticket = epoch.get()
            sweepMemory(vault.db)
            val source = File(vault.directory, DATABASE)
            check(source.length() in 1L..MAX_DB_BYTES)
            check(listOf("-wal", "-journal").none { File(source.path + it).length() > 0 })
            snapshot = File.createTempFile("snapshot-", ".cipher", root)
            try {
                source.inputStream().use { input ->
                    snapshot.outputStream().use { target ->
                        val block = ByteArray(64 * 1024)
                        while (true) {
                            checkEpoch(ticket)
                            val count = input.read(block)
                            if (count == -1) break
                            target.write(block, 0, count)
                        }
                    }
                }
                check(snapshot.length() == source.length())
                master = vault.key.copyOf()
                inUse.add(snapshot)
            } catch (error: Throwable) {
                snapshot.delete()
                throw error
            }
        }
        val guarded = object : FilterOutputStream(out) {
            override fun write(value: Int) { checkEpoch(ticket); out.write(value) }
            override fun write(bytes: ByteArray, off: Int, len: Int) {
                checkEpoch(ticket); out.write(bytes, off, len)
            }
        }
        try {
            checkEpoch(ticket)
            VaultArchive.write(guarded, secret, master, snapshot) { checkEpoch(ticket) }
            checkEpoch(ticket)
        } finally {
            master.fill(0)
            synchronized(this) { snapshot.delete(); inUse.remove(snapshot) }
        }
    }

    /** Fully authenticate, open and validate a separate database before atomically selecting it. */
    fun restore(input: InputStream, secret: ByteArray, wrap: (ByteArray) -> ByteArray,
                commit: ((() -> Unit) -> Unit) = { it() }) {
        val ticket: Long
        val startingRevision: Long
        val stage: File
        val validation = CancellationSignal()
        synchronized(this) {
            ticket = epoch.get()
            startingRevision = revision
            stage = newGeneration()
            validations.add(validation)
        }
        val guarded = object : FilterInputStream(input) {
            override fun read(): Int { checkEpoch(ticket); return super.read() }
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                checkEpoch(ticket); return super.read(b, off, len)
            }
        }
        var candidate: OpenVault? = null
        var promoted = false
        var previous: OpenVault? = null
        try {
            val recovered = VaultArchive.read(guarded, secret, File(stage, DATABASE))
            try {
                checkEpoch(ticket)
                val prepared = connect(stage, recovered, fresh = false, validation = validation)
                candidate = prepared
                checkEpoch(ticket)
                saveWrapper(stage, wrap(recovered))
                val selection = prepareSelection(stage)
                // The UI's authorization gate encloses just the atomic rename and memory swap.
                var accepting = true
                var gateError: Exception? = null
                try {
                    commit {
                        synchronized(this) {
                            check(accepting && !promoted)
                            checkEpoch(ticket)
                            check(startingRevision == revision) { "Existing vault changed during restore" }
                            previous = publish(prepared, selection)
                            promoted = true
                        }
                    }
                } catch (failure: Exception) {
                    gateError = failure
                } finally {
                    synchronized(this) { accepting = false }
                }
                if (!promoted) throw gateError ?: IOException("Restore was cancelled")
            } finally { recovered.fill(0) }
        } finally {
            synchronized(this) {
                validations.remove(validation)
                inUse.remove(stage)
                if (promoted) finishPublication(previous) else discard(candidate, stage)
            }
        }
    }

    private fun checkEpoch(ticket: Long) {
        if (epoch.get() != ticket || Thread.currentThread().isInterrupted)
            throw IOException("Vault operation cancelled")
    }

    private fun database(): SQLiteDatabase = checkNotNull(active) { "Vault locked" }.db

    private fun currentDirectory(): File {
        check(pointer.isFile && pointer.length() == 38L) { "Vault selection unavailable" }
        val name = pointer.readText(Charsets.US_ASCII)
        check(GENERATION.matches(name)) { "Invalid vault selection" }
        return File(root, name).also { check(it.isDirectory) { "Vault directory unavailable" } }
    }

    private fun newGeneration(): File {
        Files.createDirectories(root.toPath())
        val dir = File(root, "v-" + UUID.randomUUID())
        Files.createDirectory(dir.toPath())
        inUse.add(dir)
        return dir
    }

    private fun saveWrapper(dir: File, data: ByteArray) {
        require(data.size.toLong() in 1L..MAX_WRAPPER_BYTES)
        FileOutputStream(File(dir, WRAPPER)).use { out -> out.write(data); out.fd.sync() }
        syncDirectory(dir)
    }

    private fun prepareSelection(directory: File): File {
        val next = File(directory, "select.tmp")
        FileOutputStream(next).use { out ->
            out.write(directory.name.toByteArray(Charsets.US_ASCII))
            out.fd.sync()
        }
        syncDirectory(directory)
        syncDirectory(root)
        return next
    }

    /** Only the atomic pointer swap changes which complete database/wrapper pair is authoritative. */
    private fun publish(prepared: OpenVault, selection: File): OpenVault? {
        Files.move(selection.toPath(), pointer.toPath(), StandardCopyOption.ATOMIC_MOVE,
            StandardCopyOption.REPLACE_EXISTING)
        val previous = active
        active = prepared
        epoch.incrementAndGet()
        return previous
    }

    private fun finishPublication(previous: OpenVault?) {
        // The pointer is already visible. Retain both generations if persisting its rename fails.
        runCatching { previous?.close() }
        runCatching { syncDirectory(root); prune(currentDirectory()) }
    }

    private fun prune(live: File) {
        root.listFiles()?.forEach { file ->
            if (file != live && file !in inUse) {
                when {
                    GENERATION.matches(file.name) -> discard(null, file)
                    file.name.startsWith("snapshot-") && file.name.endsWith(".cipher") -> file.delete()
                }
            }
        }
    }

    private fun discard(handle: OpenVault?, dir: File) {
        runCatching { handle?.close() }
        listOf(DATABASE, DATABASE + "-journal", DATABASE + "-shm", DATABASE + "-wal", WRAPPER, "select.tmp")
            .forEach { File(dir, it).delete() }
        dir.delete()
    }

    private fun connect(dir: File, supplied: ByteArray, fresh: Boolean,
                        validation: CancellationSignal? = null): OpenVault {
        require(supplied.size == 32)
        val file = File(dir, DATABASE)
        if (fresh) check(!file.exists())
        else check(file.isFile && file.length() in 1L..MAX_DB_BYTES) { "Invalid vault database" }
        val flags = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS or
            (if (fresh) SQLiteDatabase.CREATE_IF_NECESSARY else 0)
        val key = supplied.copyOf() // SQLCipher retains the array for the connection pool.
        var opened: SQLiteDatabase? = null
        try {
            val db = SQLiteDatabase.openDatabase(file.absolutePath, key, null, flags, PRESERVE_CORRUPTION, null)
            opened = db
            check(number(db, "PRAGMA cipher_status") == 1L) { "Database encryption unavailable" }
            db.execSQL("PRAGMA cipher_memory_security=ON")
            db.setForeignKeyConstraintsEnabled(true)
            check(value(db, "PRAGMA journal_mode=DELETE").equals("delete", ignoreCase = true))
            db.execSQL("PRAGMA temp_store=MEMORY")
            db.execSQL("PRAGMA synchronous=FULL")
            db.execSQL("PRAGMA trusted_schema=OFF")
            check(number(db, "PRAGMA secure_delete=ON") == 1L)
            check(number(db, "PRAGMA temp_store") == 2L)
            check(number(db, "PRAGMA foreign_keys") == 1L)
            check(db.setMaximumSize(MAX_DB_BYTES) == MAX_DB_BYTES)
            if (validation != null) {
                db.rawQuery("PRAGMA cipher_integrity_check", emptyArray<String>(), validation).use {
                    check(!it.moveToFirst()) { "Vault authentication failed" }
                }
            }
            val migration = validation ?: CancellationSignal()
            if (validation == null) validations.add(migration)
            try { prepareSchema(db, fresh, migration) }
            finally { if (validation == null) validations.remove(migration) }
            if (validation != null) {
                db.rawQuery("PRAGMA integrity_check(1)", emptyArray<String>(), validation).use {
                    check(it.moveToFirst() && it.getString(0) == "ok") { "Vault integrity failed" }
                }
                db.rawQuery("PRAGMA foreign_key_check", emptyArray<String>(), validation).use {
                    check(!it.moveToFirst()) { "Invalid vault references" }
                }
                validateRecordLimits(db, validation)
                validateIndexRecords(db, validation)
                Planner(db).validate(validation)
                Connections(db).validate(validation)
                OrganizationData(db).validate(validation)
                CardData(db,validation).validate()
            }
            val memory = MemoryData(db)
            memory.validate(validation ?: CancellationSignal())
            tx(db) {
                // A restored snapshot may predate a revocation. Require fresh opt-in.
                if (validation != null) {
                    memory.pause()
                    // A restored note must be explicitly selected again for recovery.
                    db.execSQL("UPDATE climb_notes SET again=0 WHERE again=1")
                    // A running segment cannot be timed across a backup restore.
                    val links=Connections(db)
                    links.timer()?.takeIf { it.running }?.let {
                        links.setTimer(it.copy(since=-1L, uncertain=true, wall=0L),false)
                    }
                }
                memory.expire()
                validation?.throwIfCanceled()
            }
            return OpenVault(dir, key, db)
        } catch (error: Throwable) {
            try { opened?.close() } finally { key.fill(0) }
            throw error
        }
    }

    private fun prepareSchema(db: SQLiteDatabase, fresh: Boolean, signal: CancellationSignal) {
        if (fresh) {
            tx(db) {
                db.execSQL("PRAGMA application_id=$APPLICATION_ID")
                SCHEMA.values.forEach { db.execSQL(it) }
                db.version = 3
            }
        } else {
            check(number(db, "PRAGMA application_id") == APPLICATION_ID.toLong()) { "Unknown database type" }
            when (db.version) {
                1 -> tx(db) {
                    verifySchema(db, mapOf("entries" to ENTRY_SCHEMA))
                    SCHEMA.filterKeys { it != "entries" }.values.forEach { db.execSQL(it) }
                    db.version = 3
                }
                2 -> tx(db) {
                    verifySchema(db, SCHEMA.filterKeys { it != "chats" })
                    db.execSQL(checkNotNull(SCHEMA["chats"]))
                    db.execSQL("INSERT INTO chats(conversation_id,draft,selected) SELECT conversation_id,'',0 FROM messages GROUP BY conversation_id ORDER BY min(sequence)")
                    db.execSQL("UPDATE chats SET selected=1 WHERE number=(SELECT max(number) FROM chats)")
                    db.version = 3
                }
                3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16 -> Unit
                else -> throw IOException("Unsupported vault schema")
            }
        }
        if (db.version == 3) tx(db) {
            verifySchema(db, SCHEMA)
            journalSchema.values.forEach { db.execSQL(it) }
            db.execSQL("INSERT INTO journal SELECT id,'',modified,1,0 FROM entries")
            db.version = 4
        }
        if(db.version==4) tx(db) {
            verifySchema(db,SCHEMA+journalSchema)
            copySchema.values.forEach { db.execSQL(it) }
            db.version=5
        }
        val prior = SCHEMA + journalSchema + copySchema
        if (db.version == 5 || db.version == 6) tx(db) {
            // The initial v6 development build already carried title/search indexes but did
            // not identify its platform Unicode tables. Its exact schema is also supported.
            val initial = browseSchema.filterKeys { it != "journal_index_format" }
            val fromFive = db.version == 5
            verifySchema(db, if (fromFive) prior else prior + initial)
            validateRecordLimits(db, signal)
            if (fromFive) {
                browseSchema.values.forEach { db.execSQL(it) }
            } else {
                db.execSQL(browseSchema.getValue("journal_index_format"))
                db.execSQL("DELETE FROM journal_order")
            }
            JournalIndex.walk(db, signal, rebuild = true)
            signal.throwIfCanceled()
            JournalIndex.recordFormat(db)
            db.version = 7
        }
        if (db.version == 7) tx(db) {
            verifySchema(db, prior + browseSchema)
            scrollSchema.values.forEach { db.execSQL(it) }
            signal.throwIfCanceled()
            db.version = 8
        }
        val versionEight = prior + browseSchema + scrollSchema
        if (db.version == 8) tx(db) {
            verifySchema(db, versionEight)
            planningSchema.values.forEach { db.execSQL(it) }
            signal.throwIfCanceled()
            db.version = 9
        }
        val versionNine = versionEight + planningSchema
        if (db.version == 9) tx(db) {
            verifySchema(db, versionNine)
            // Never infer why an old reply is missing. Only new, verified empty
            // completions can opt a message into writer recall.
            db.execSQL(EMPTY_TURNS)
            signal.throwIfCanceled()
            db.version = 10
        }
        val versionTen = versionNine + ("empty_turns" to EMPTY_TURNS)
        if (db.version == 10) tx(db) {
            verifySchema(db,versionTen)
            memorySchema.values.forEach { db.execSQL(it) }
            db.execSQL("INSERT INTO memory_state VALUES(1,0,0)")
            signal.throwIfCanceled()
            db.version = 11
        }
        val versionEleven = versionTen + memorySchema
        if (db.version == 11) tx(db) {
            verifySchema(db,versionEleven)
            organizationSchema.values.forEach { db.execSQL(it) }
            signal.throwIfCanceled()
            db.version = 12
        }
        val versionTwelve = versionEleven + organizationSchema
        if (db.version == 12) tx(db) {
            verifySchema(db, versionTwelve)
            (activitySchema + connectionSchema).values.forEach { db.execSQL(it) }
            signal.throwIfCanceled()
            db.version = 13
        }
        val versionThirteen = versionTwelve + activitySchema + connectionSchema
        if (db.version == 13) tx(db) {
            verifySchema(db,versionThirteen)
            fieldSchema.values.forEach { db.execSQL(it) }
            signal.throwIfCanceled()
            db.version = 14
        }
        val versionFourteen = versionThirteen + fieldSchema
        if (db.version == 14) tx(db) {
            verifySchema(db,versionFourteen)
            cardSchema.values.forEach { db.execSQL(it) }
            signal.throwIfCanceled()
            db.version = 15
        }
        val versionFifteen=versionFourteen + cardSchema
        if(db.version==15) tx(db) {
            verifySchema(db,versionFifteen)
            climbSchema.values.forEach { db.execSQL(it) }
            verifySchema(db,versionFifteen + climbSchema)
            signal.throwIfCanceled()
            db.version=16
        }
        verifySchema(db,versionFifteen + climbSchema)
        ClimbData(db,signal).validate()
        if (JournalIndex.needsRebuild(db, signal)) tx(db) {
            validateRecordLimits(db, signal)
            db.execSQL("DELETE FROM journal_order")
            JournalIndex.walk(db, signal, rebuild = true)
            signal.throwIfCanceled()
            JournalIndex.recordFormat(db)
        }
    }

    private fun verifySchema(db: SQLiteDatabase, expected: Map<String, String>) {
        val found = mutableSetOf<String>()
        db.rawQuery("SELECT name,sql FROM sqlite_master WHERE substr(name,1,7) <> 'sqlite_' LIMIT ${expected.size + 1}",
            emptyArray<String>()).use { c ->
            while (c.moveToNext()) {
                val name = c.getString(0)
                check(name in expected && expected[name] == c.getString(1) && found.add(name)) { "Unexpected vault schema" }
            }
        }
        check(found.size == expected.size) { "Unexpected vault schema" }
    }

    private fun validateRecordLimits(db: SQLiteDatabase, signal: CancellationSignal) {
        if (db.version >= 10) {
            db.rawQuery("""SELECT 1 FROM empty_turns e JOIN messages m ON m.sequence=e.message
                WHERE m.role<>'user' LIMIT 1""", emptyArray<String>(), signal).use {
                check(!it.moveToFirst()) { "Invalid empty turn" }
            }
        }
        // A syntactically valid, authenticated database must still obey the UI and allocation limits.
        val oversized = """
            SELECT 1 WHERE (SELECT count(*) FROM entries) > $MAX_ENTRIES
            UNION ALL SELECT 1 FROM entries WHERE typeof(id) <> 'text' OR length(CAST(id AS BLOB)) NOT BETWEEN 1 AND 256
                OR typeof(body) <> 'text' OR length(CAST(body AS BLOB)) > $MAX_ENTRY_BYTES OR typeof(modified) <> 'integer'
            UNION ALL SELECT 1 FROM drafts WHERE typeof(body) <> 'text' OR length(CAST(body AS BLOB)) > $MAX_DRAFT_BYTES
            UNION ALL SELECT 1 FROM attachments WHERE typeof(id) <> 'text' OR length(CAST(id AS BLOB)) NOT BETWEEN 1 AND 256
                OR typeof(name) <> 'text' OR length(CAST(name AS BLOB)) > 1024
                OR typeof(payload) <> 'blob' OR length(payload) > $MAX_ATTACHMENT_BYTES
            UNION ALL SELECT 1 FROM messages WHERE typeof(conversation_id) <> 'text'
                OR length(CAST(conversation_id AS BLOB)) NOT BETWEEN 1 AND 256
                OR typeof(body) <> 'text' OR length(CAST(body AS BLOB)) > $MAX_ENTRY_BYTES
            UNION ALL SELECT 1 FROM (SELECT 1 FROM messages GROUP BY conversation_id HAVING count(*) > 256)
            UNION ALL SELECT 1 FROM chats WHERE typeof(conversation_id) <> 'text'
                OR length(CAST(conversation_id AS BLOB)) NOT BETWEEN 1 AND 256
                OR typeof(draft) <> 'text' OR length(CAST(draft AS BLOB)) > $CHAT_INPUT_BYTES
            UNION ALL SELECT 1 WHERE (SELECT count(*) FROM chats WHERE selected=1) <> 1 AND EXISTS(SELECT 1 FROM chats)
            UNION ALL SELECT 1 FROM entries e LEFT JOIN journal j ON j.entry=e.id WHERE j.entry IS NULL
            UNION ALL SELECT 1 FROM journal WHERE typeof(title)<>'text' OR length(CAST(title AS BLOB))>512 OR typeof(created)<>'integer' OR typeof(revision)<>'integer'
            UNION ALL SELECT 1 FROM stars WHERE typeof(id)<>'text' OR typeof(title)<>'text' OR typeof(description)<>'text' OR length(CAST(title AS BLOB)) NOT BETWEEN 1 AND 512 OR length(CAST(description AS BLOB))>4096 OR length(CAST(id AS BLOB)) NOT BETWEEN 1 AND 256 OR typeof(day)<>'integer'
            UNION ALL SELECT 1 FROM outlines o JOIN journal j ON j.entry=o.entry WHERE j.revision<>o.revision OR typeof(o.body)<>'text' OR typeof(o.covered)<>'integer' OR typeof(o.total)<>'integer' OR length(CAST(o.body AS BLOB))>$MAX_OUTLINE_BYTES OR o.covered NOT BETWEEN 0 AND o.total OR o.total NOT BETWEEN 1 AND 65536
            UNION ALL SELECT 1 FROM sources s JOIN journal j ON j.entry=s.entry JOIN messages m ON m.sequence=s.message WHERE s.revision<>j.revision OR m.role<>'assistant'
            LIMIT 1
        """.trimIndent()
        db.rawQuery(oversized, emptyArray<String>(), signal).use {
            check(!it.moveToFirst()) { "Unsupported vault records" }
        }
    }

    private fun validateIndexRecords(db: SQLiteDatabase, signal: CancellationSignal) {
        val oversized = """SELECT 1 FROM scroll_feedback WHERE slot<>1 OR typeof(enabled)<>'integer' OR enabled NOT IN (0,1)
            UNION ALL SELECT 1 FROM journal_order WHERE typeof(section)<>'integer' OR
            typeof(sort_key)<>'text' OR length(CAST(sort_key AS BLOB))>16384 OR
            (title_fold IS NOT NULL AND (typeof(title_fold)<>'text' OR length(CAST(title_fold AS BLOB))>2048)) OR
            (body_fold IS NOT NULL AND (typeof(body_fold)<>'text' OR length(CAST(body_fold AS BLOB))>${MAX_ENTRY_BYTES * 4})) OR
            (star_fold IS NOT NULL AND (typeof(star_fold)<>'text' OR length(CAST(star_fold AS BLOB))>2048)) OR
            (description_fold IS NOT NULL AND (typeof(description_fold)<>'text' OR length(CAST(description_fold AS BLOB))>16384))
            LIMIT 1"""
        db.rawQuery(oversized, emptyArray<String>(), signal).use { check(!it.moveToFirst()) { "Unsupported journal index" } }
        JournalIndex.walk(db, signal, rebuild = false)
    }

    private fun value(db: SQLiteDatabase, sql: String): String =
        db.rawQuery(sql, emptyArray<String>()).use { c -> check(c.moveToFirst()); c.getString(0) }

    private fun number(db: SQLiteDatabase, sql: String): Long =
        db.rawQuery(sql, emptyArray<String>()).use { c -> check(c.moveToFirst()); c.getLong(0) }

    private inline fun tx(db: SQLiteDatabase, operation: () -> Unit) {
        try {
            db.beginTransaction()
            try { operation(); db.setTransactionSuccessful() } finally { db.endTransaction() }
        } catch (full: SQLiteFullException) {
            throw JournalFullException(full)
        }
    }

    private fun fits(text: String, maxBytes: Int): Boolean =
        text.length <= maxBytes && text.toByteArray(Charsets.UTF_8).let { b ->
            val size = b.size
            b.fill(0)
            size <= maxBytes
        }

    private fun syncDirectory(dir: File) {
        check(dir.isDirectory)
        val descriptor = Os.open(dir.path, OsConstants.O_RDONLY, 0)
        try { Os.fsync(descriptor) } finally { Os.close(descriptor) }
    }

    companion object {
        init { System.loadLibrary("sqlcipher") }
        private const val APPLICATION_ID = 1314408018
        private const val DATABASE = "vault.db"
        private const val WRAPPER = "device.wrap"
        private const val MAX_WRAPPER_BYTES = 4096L
        private const val MAX_DB_BYTES = VaultArchive.MAX_DATABASE_BYTES
        internal const val MAX_ENTRIES = 20_000
        const val MAX_ENTRY_BYTES = 65536
        const val MAX_DRAFT_BYTES = 6 * (MAX_ENTRY_BYTES + 512) + 1024
        internal const val VOICE_BYTES = 16000 * 2 * 240
        private const val VOICE_NAME = "edge-voice-v1.s16le-16000-mono"
        const val MAX_ATTACHMENT_BYTES = 8 * 1024 * 1024
        const val MAX_OUTLINE_BYTES = 120000
        internal const val CHAT_INPUT_BYTES = 16384
        internal const val CHAT_PAGE_SIZE = 12
        internal const val CHAT_MAX_MESSAGES = 256
        private val GENERATION = Regex("v-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        // The library's default corruption handler deletes files. Preserve evidence and recovery options.
        private val PRESERVE_CORRUPTION = DatabaseErrorHandler { _, failure -> throw failure }
        private const val ENTRY_SCHEMA = "CREATE TABLE entries(id TEXT PRIMARY KEY NOT NULL, body TEXT NOT NULL, modified INTEGER NOT NULL)"
        private const val EMPTY_TURNS = "CREATE TABLE empty_turns(message INTEGER PRIMARY KEY REFERENCES messages(sequence) ON DELETE CASCADE)"
        private val SCHEMA = linkedMapOf(
            "entries" to ENTRY_SCHEMA,
            "drafts" to "CREATE TABLE drafts(slot INTEGER PRIMARY KEY CHECK(slot=1),body TEXT NOT NULL)",
            "attachments" to "CREATE TABLE attachments(id TEXT PRIMARY KEY NOT NULL,entry_id TEXT NOT NULL REFERENCES entries(id) ON DELETE CASCADE,name TEXT NOT NULL,payload BLOB NOT NULL)",
            "messages" to "CREATE TABLE messages(sequence INTEGER PRIMARY KEY,conversation_id TEXT NOT NULL,role TEXT NOT NULL CHECK(role IN ('user','assistant')),body TEXT NOT NULL)",
            "settings" to "CREATE TABLE settings(name TEXT PRIMARY KEY NOT NULL CHECK(name='recovery_ack'))",
            "entries_modified" to "CREATE INDEX entries_modified ON entries(modified DESC,id)",
            "attachments_entry" to "CREATE INDEX attachments_entry ON attachments(entry_id)",
            "messages_conversation" to "CREATE INDEX messages_conversation ON messages(conversation_id,sequence)",
            "chats" to "CREATE TABLE chats(number INTEGER PRIMARY KEY,conversation_id TEXT NOT NULL UNIQUE,draft TEXT NOT NULL,selected INTEGER NOT NULL CHECK(selected IN (0,1)))",
        )
    }
}
