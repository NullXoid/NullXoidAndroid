package com.nullxoid.android.edge.vault

import android.os.Bundle
import android.os.CancellationSignal
import android.os.Debug
import android.os.OperationCanceledException
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nullxoid.android.edge.DiscussRecall
import com.nullxoid.android.edge.memory.*
import com.nullxoid.android.edge.organize.*
import net.zetetic.database.sqlcipher.SQLiteDatabase
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.RandomAccessFile
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.TimeZone
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

private val disposableContext get() = InstrumentationRegistry.getInstrumentation().targetContext.also {
    check(it.packageName == "com.nullxoid.android.edge.testbuild") { "Disposable installation required" }
}

private fun dropConnections(db: SQLiteDatabase) {
    for ((name,sql) in (activitySchema + connectionSchema + fieldSchema + cardSchema + climbSchema).entries.reversed()) {
        if (sql.startsWith("CREATE TABLE")) db.execSQL("DROP TABLE $name")
    }
}

private fun dropOrganizationSchema(db: SQLiteDatabase) {
    dropConnections(db)
    db.execSQL("DROP TABLE org_cards")
    db.execSQL("DROP TABLE org_writers")
    db.execSQL("DROP TABLE org_sets")
}

private fun dropMemorySchema(db: SQLiteDatabase) {
    dropOrganizationSchema(db)
    db.execSQL("DROP TABLE memory_links")
    db.execSQL("DROP TABLE memories")
    db.execSQL("DROP TABLE memory_state")
}

private fun dropPlanningSchema(db: SQLiteDatabase) {
    dropMemorySchema(db)
    db.execSQL("DROP TABLE empty_turns")
    db.execSQL("DROP TABLE source_parts")
    db.execSQL("DROP TABLE plans")
}

internal fun dropBrowseSchema(db: SQLiteDatabase) {
    dropPlanningSchema(db)
    db.execSQL("DROP TABLE scroll_feedback")
    for ((name, sql) in browseSchema.entries.reversed()) {
        val kind = if (sql.startsWith("CREATE INDEX")) "INDEX" else "TABLE"
        db.execSQL("DROP $kind $name")
    }
}

// Compatibility for small historical instrumentation cases only. Production has no whole-journal API.
internal fun VaultStore.entries(): List<VaultEntry> = browse(CancellationSignal()) { b ->
    val q = BrowseQuery()
    val size = b.count(q)
    check(size <= 256) { "Use paged assertions for scale fixtures" }
    buildList {
        for (start in 0 until size step 32) b.page(q, start).forEach { add(checkNotNull(entry(it.id))) }
    }
}

private val baseDate = LocalDate.of(2018, 1, 2)
private fun digits(i: Int) = i.toString().padStart(4, '0')
internal fun browseFixtureId(i: Int) = "browse-fixture-" + digits(i)
private fun fixtureDate(i: Int) = baseDate.plusDays((i / 4) * 2L)
private fun noon(date: LocalDate) = date.atTime(12, 0).toInstant(ZoneOffset.UTC).toEpochMilli()
private fun future(i: Int) = i % 8 == 0
private fun granted(i: Int) = i % 89 == 7
private fun hasStar(i: Int) = i % 37 == 0 || i == 42
private fun starDay(i: Int) = fixtureDate(i).plusDays(if ((i / 37) % 3 == 1 && i != 42) 0 else 1)
private fun hasOutline(i: Int) = i == 31 || i == 2347 || i == 4888
private fun fixtureTitle(i: Int) = when {
    i == 42 -> "Winter trail notebook"
    i == 4999 -> "November field notes"
    else -> when (i % 24) {
        0 -> ""
        1 -> "  Élan"
        2 -> "ALPHA"
        3 -> "alpha"
        4 -> "４２ sketches"
        5 -> ".Places"
        6 -> "星の記録"
        7 -> "🛰 Orbit"
        8 -> "\u00a0  "
        9 -> "İzmir"
        10 -> "Журнал"
        11 -> "Ίριδα"
        12 -> "Ångström"
        13 -> "  Birch trail"
        14 -> "Cedar footbridge"
        15 -> "Garden notebook"
        16 -> "Lake walk"
        17 -> "Evening sketches"
        18 -> "Quiet water"
        19 -> "Autumn observations"
        20 -> "River crossing"
        21 -> "West trail"
        22 -> "Maple leaves"
        else -> "Zinnia garden"
    }
}

private fun fixtureBody(i: Int) = buildString {
    append("Field observation ").append(digits(i)).append(". The garden path was clear after the rain.")
    if (hasOutline(i)) {
        append(" The first marker is north.").append(" A planted row.".repeat(1900))
        append(" A stone marks the middle.").append(" A shaded path.".repeat(1900)).append(" Last marker east.")
    }
    if (i == 41) append(" The label reads 100%_ready. ИНЕЙ.")
    if (i == 4000) append(" Cinnabar sentinel.")
}

private fun databaseFile(store: VaultStore): File {
    val root = store.root.canonicalFile
    check(root.toPath().startsWith(disposableContext.noBackupFilesDir.canonicalFile.toPath()))
    val name = File(root, "current").readText()
    check(Regex("v-[0-9a-f-]{36}").matches(name))
    return File(File(root, name), "vault.db").also { check(it.isFile) }
}

private fun <T> fixtureDb(store: VaultStore, key: ByteArray, block: (SQLiteDatabase) -> T): T {
    val flags = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
    val copy = key.copyOf()
    try {
        return SQLiteDatabase.openDatabase(databaseFile(store).path, copy, null, flags, null, null).use {
            it.setForeignKeyConstraintsEnabled(true)
            it.execSQL("PRAGMA temp_store=MEMORY")
            it.execSQL("PRAGMA trusted_schema=OFF")
            it.rawQuery("PRAGMA cipher_status", emptyArray<String>()).use { c -> check(c.moveToFirst() && c.getInt(0) == 1) }
            block(it)
        }
    } finally { copy.fill(0) }
}

/** Test-only canonical history. Invoke on the unlocked worker. Keep its open handle, selected chat and device key. */
internal fun seedBrowsingJournal(store: VaultStore, count: Int = 5000) {
    val key = DeviceKeyring().unwrap(store.wrappedKey())
    try { seedBrowsingJournal(store, key, count) } finally { key.fill(0) }
}

private fun seedBrowsingJournal(store: VaultStore, key: ByteArray, count: Int) {
    require(count in 1..5000)
    store.chatPage() // keep a selected chat when the fixture adds conversation-only grants
    fixtureDb(store, key) { db ->
        check(db.version == 16)
        db.beginTransaction()
        try {
            for (i in 0 until count) {
                val id = browseFixtureId(i)
                val title = fixtureTitle(i)
                val body = fixtureBody(i)
                val time = noon(fixtureDate(i))
                db.execSQL("INSERT INTO entries VALUES(?,?,?)", arrayOf<Any>(id, body, time))
                db.execSQL("INSERT INTO journal VALUES(?,?,?,1,?)", arrayOf<Any>(id, title, time, if (future(i)) 1 else 0))
                JournalIndex.writeEntry(db, id, title, body)
                if (hasStar(i)) JournalData(db).star(id, "Trail milestone " + digits(i), noon(starDay(i)),
                    if (i == 0) "Première ÉTAPE." else "Completed the marked stretch of trail.")
                if (hasOutline(i)) JournalData(db).outline(id, 1,
                    Outline("First, middle, and final garden markers. ".repeat(160), 12, 12, true))
                if (granted(i)) {
                    val chat = "fixture-chat-" + digits(i)
                    db.execSQL("INSERT INTO chats(conversation_id,draft,selected) VALUES(?,'',0)", arrayOf(chat))
                    JournalData(db).grant(chat, id)
                }
            }
            db.setTransactionSuccessful()
        } finally { db.endTransaction() }
    }
}

@RunWith(AndroidJUnit4::class)
class JournalBrowsingChecks {
    private val utc = ZoneOffset.UTC
    private val all = BrowseQuery(zone = utc)

    private fun <T> withStore(label: String, block: (VaultStore, ByteArray) -> T): T {
        val dir = File(disposableContext.noBackupFilesDir, "browse-$label-" + UUID.randomUUID())
        val store = VaultStore(dir)
        val key = ByteArray(32).also(SecureRandom()::nextBytes)
        try {
            store.create(key, DeviceKeyring().wrapNew(key))
            return block(store, key)
        } finally {
            store.close()
            key.fill(0)
            dir.deleteRecursively()
        }
    }

    private fun metric(name: String, value: Long) {
        InstrumentationRegistry.getInstrumentation().sendStatus(2, Bundle().apply {
            putString("stream", "\nEDGE_BROWSE_METRIC $name=$value\n")
        })
    }

    private fun micros(start: Long) = (SystemClock.elapsedRealtimeNanos() - start) / 1000
    private fun <T> VaultStore.query(operation: (JournalBrowse) -> T) = browse(CancellationSignal(), operation)

    private fun rejects(block: () -> Unit) {
        try { block() } catch (_: Exception) { return }
        throw AssertionError("Invalid operation was accepted")
    }

    @Test fun chatDeletionAndEmptyTurns() = withStore("conversation") { store, key ->
        val first = store.chatPage()
        fun send(id: String, text: String): Long {
            store.chatDraft(id, text) { it() }
            return store.sendChatDraft(id, text) { it() }
        }
        send(first.id, "Old gap")
        store.chatDraft(first.id, "Leave my draft alone") { it() }
        // Reopen the exact v9 layout. Older missing assistant rows have no reliable reason.
        store.close()
        fixtureDb(store, key) { db ->
            dropMemorySchema(db)
            db.execSQL("DROP TABLE empty_turns")
            db.version = 9
        }
        store.open(key)
        check(store.chatPage().draft == "Leave my draft alone")
        store.newChat()
        val middle = store.chatPage()
        val chat = middle.id
        val entry = store.commitEntry(null, "I finished a cedar bridge.", "Workshop")
        send(chat, "My room number is 21.")
        store.saveChatAnswer(chat, "Okay!") { it() }
        val stopped = send(chat, "The cancelled text")
        rejects { store.markEmptyTurn(chat, stopped) { error("locked") } }
        val correction = send(chat, "My room number is now 47.")
        rejects { store.markEmptyTurn(chat, stopped) { it() } }
        store.markEmptyTurn(chat, correction) { it() }
        store.close()
        store.open(key)
        val q = "What is my room number?"
        send(chat, q)
        val eligible = store.modelHistory(chat)
        check(eligible.map { it.body } == listOf("My room number is 21.", "Okay!", "My room number is now 47.", q))
        val answer = com.nullxoid.android.edge.DiscussRecall.lookup(q, store.chatPage().messages, eligible, emptyList())
        check(answer != null && "47" in answer.text && "21" !in answer.text)
        store.saveChatAnswer(chat, answer.text) { it() }
        store.journalWrite { it.grant(chat, entry) }
        send(chat, "What did I finish?")
        val refs = store.readJournal { it.recallForTurn(chat, "What did I finish?") }
        check(refs.single().id == entry)
        store.saveChatAnswer(chat, "A bridge.", refs, omitted = true) { it() }
        store.saveAnswerAsEntry(chat, store.chatPage().messages.last())
        store.chatDraft(chat, "Unsaved idea") { it() }
        val before = store.chatPage()
        rejects { store.deleteChat(chat) { error("locked") } }
        check(store.chatPage() == before)
        store.newChat()
        val last = store.chatPage()
        send(last.id, "Only in the last chat")
        rejects { store.deleteChat(chat) { it() } }
        check(store.modelHistory(last.id).single().body == "Only in the last chat")
        store.selectChat(middle.number)
        store.deleteChat(chat) { it() }
        check(store.chatPage().let { it.id == first.id && it.draft == "Leave my draft alone" && it.next == last.number })
        check(store.messages(chat).isEmpty() && store.messages(last.id) == listOf("Only in the last chat"))
        check(store.entry(entry)?.conversations?.isEmpty() == true)
        check(store.entries().any { it.body == "A bridge." })
        rejects { store.selectChat(middle.number) }
        rejects { store.deleteChat(chat) { it() } }
        rejects { store.saveChatAnswer(chat, "Late reply") { it() } }
        send(first.id, "What came before?")
        check(store.modelHistory(first.id).single().body == "What came before?")
        store.deleteChat(first.id) { it() }
        check(store.chatPage().id == last.id)
        store.deleteChat(last.id) { it() }
        val fresh = store.chatPage()
        check(fresh.id !in listOf(first.id, chat, last.id) && fresh.total == 0 && fresh.draft.isEmpty())
        store.close()
        fixtureDb(store, key) { db ->
            check(db.version == 16)
            for (table in listOf("messages", "empty_turns", "grants", "sources", "source_parts", "reply_status")) {
                db.rawQuery("SELECT 1 FROM $table LIMIT 1", emptyArray<String>()).use { check(!it.moveToFirst()) }
            }
        }
        store.open(key)
        check(store.chatPage() == fresh && store.entries().size == 2)
        store.commitEntry(entry, "I finished a maple bridge.", "Workshop")
        check(store.entries().single().id == entry) // Saved copy remains linked to its original.
    }

    @Test fun repeatedRequestsAndMissingEvidence() = withStore("evidence") { store, key ->
        val chat = store.chatPage().id
        val text = "I finished a cedar bridge. The NX7VQ marker is JASPER572. Maybe I should add a rail."
        val entry = store.commitEntry(null, text, "Lantern NX7VQ")
        fun send(q: String) {
            store.chatDraft(chat, q) { it() }
            store.sendChatDraft(chat, q) { it() }
        }
        fun direct(q: String, shared: Boolean = false): String {
            send(q)
            val refs = store.readJournal { it.recallForTurn(chat, q) }
            if (shared) check(refs.single().id == entry) else check(refs.isEmpty())
            val result = checkNotNull(DiscussRecall.lookup(q, store.chatPage().messages, store.modelHistory(chat), refs))
            store.saveChatAnswer(chat, result.text, refs) { it() }
            return result.text
        }
        send("My stage name is Rowan.")
        store.saveChatAnswer(chat, "Okay.") { it() }
        val name = "What stage name did I tell you earlier?"
        check("Rowan" in direct(name))
        check(direct("Give the stage name I told you in one word.") == "Rowan")
        check("Rowan" in direct(name))
        check(direct("Tell me my stage name in one word.") == "Rowan")

        val marker = "What is the NX7VQ marker? Reply with only the marker."
        val unavailable = direct(marker)
        check("don’t know" in unavailable && "NX7VQ" !in unavailable)
        store.journalWrite { it.grant(chat, entry) }
        check(direct(marker, true) == "JASPER572")
        check("cedar" in direct("What did I finish?", true))
        check("cedar" in direct("What material was it?", true))
        check("don’t know" in direct("How much did I spend building the bridge?", true))
        store.journalWrite { it.grant(chat, null) }
        check(direct(marker) == unavailable)
        store.journalWrite { it.policy(entry, true) }
        store.commitEntry(entry, text.replace("JASPER572", "AMBER849"), "Lantern NX7VQ")
        check(direct(marker, true) == "AMBER849")
        store.journalWrite { it.policy(entry, false) }
        store.close()
        store.open(key)
        check(direct(marker) == unavailable)
        check(store.messages(chat).none { "JASPER572" in it || "AMBER849" in it })
        check("Rowan" in direct(name))
    }

    @Test fun longChatAndJournal() = withStore("long-chat") { store, key ->
        val first = store.chatPage()
        val body = "My favorite color is blue. " + "Morning light. ".repeat(1900) +
            "The lighthouse marker is FLINT739. " + "Evening walk. ".repeat(2000) +
            "The orchard marker is PLUM285."
        val id = store.commitEntry(null, body, "A long walk")
        store.commitEntry(null, "The orchard marker is SECRET951.", "Private orchard")
        fun send(text: String) {
            val chat = store.chatPage().id
            store.chatDraft(chat, text) { it() }
            store.sendChatDraft(chat, text) { it() }
        }
        fun ask(q: String, shared: Boolean): String {
            send(q)
            val page = store.chatPage()
            val refs = store.readJournal { it.recallForTurn(page.id, q) }
            if (shared) check(refs.single().id == id) else check(refs.isEmpty())
            val direct = checkNotNull(DiscussRecall.lookup(q, page.messages, store.modelHistory(page.id), refs))
            store.saveChatAnswer(page.id, direct.text, refs) { it() }
            return direct.text
        }
        val color = "What's my favorite color?"
        val marker = "What is the orchard marker? Reply with only the marker."
        // A real encrypted 200-row transcript, with fictional assistant replies.
        repeat(100) { i ->
            val line = when (i) {
                0 -> "My stage name is Rowan."
                1 -> "Actually, my favorite color is purple now."
                2 -> "My stage name is Iris."
                else -> "Describe project $i."
            }
            send(line)
            store.saveChatAnswer(first.id, "A guess about blue. " + "Filler. ".repeat(50)) { it() }
        }
        store.close()
        store.open(key)
        check(store.chatPage().total == 200)
        check(ask("Give the stage name I told you in one word.", false) == "Iris")
        check(ask(color, false) == "purple")
        check("don’t know" in ask(marker, false))
        store.journalWrite { it.grant(first.id, id) }
        val updated = ask(color, true)
        check(updated.startsWith("purple.") && "blue" in updated)
        send("Change topic. Name a fruit.")
        store.saveChatAnswer(first.id, "Apple") { it() }
        check(ask(color, true).startsWith("purple."))
        check("blue" in ask("What was my favorite color in my journal?", true))
        check(ask("What is the lighthouse marker? Reply with only the marker.", true) == "FLINT739")
        check(ask(marker, true) == "PLUM285")
        store.newChat()
        check("don’t know" in ask(color, false))
        check("don’t know" in ask(marker, false))
        store.selectChat(first.number)
        store.journalWrite { it.grant(first.id, null) }
        check(ask(color, false) == "purple")
        check("don’t know" in ask(marker, false))
        check(store.messages(first.id).none { "FLINT739" in it || "PLUM285" in it || "SECRET951" in it })
        check(store.entry(id)?.body == body)
        store.journalWrite { it.policy(id, true) }
        check(ask(marker, true) == "PLUM285")
        store.commitEntry(id, body.replace("PLUM285", "PEAR482"), "A long walk")
        check(ask(marker, true) == "PEAR482")
        check(store.messages(first.id).none { "PLUM285" in it })
        store.journalWrite { it.policy(id, false) }
        check("don’t know" in ask(marker, false))
        check(store.messages(first.id).none { "PEAR482" in it })
    }

    @Test fun organizationLifecycle() = withStore("thoughts") { store,key ->
        val text = "Maybe I could build this. I finished the shelf."
        val entry = store.commitEntry(null,text,"Workshop")
        val earlier = Outline("Prior view",2,2,true)
        store.journalWrite { it.outline(entry,1,earlier) }
        store.close()
        fixtureDb(store,key) { db -> dropOrganizationSchema(db); db.version=11 }
        store.open(key)
        val source = Source.Entry(entry,1)
        fun read(from: Source=source) = store.readOrganization(from,OutputMode.GROUP)
        fun commit(view: Review,change:Change) = store.changeOrganization(view,change) { it() }
        fun stage(view:Review) {
            val cards = ReviewPlan.excerpts(view.input)
            commit(view,Change.Stage(cards,cards.size))
        }
        val initial = read()
        check(initial.saved==null && initial.draft==null && store.entry(entry)?.outline==earlier)
        stage(initial)
        rejects { stage(initial) }
        rejects { commit(read(),Change.Accept) }
        rejects { commit(read(),Change.Edit(1,Tag(Label.DECISION,Stance.STATED),null)) }
        commit(read(),Change.Decide(setOf(1,2),Choice.KEEP))
        commit(read(),Change.Edit(1,Tag(Label.IDEA,Stance.TENTATIVE),"Discard this annotation"))
        check(read().draft!!.remaining==1)
        commit(read(),Change.Decide(setOf(1),Choice.SKIP))
        val candidate = read()
        rejects { store.changeOrganization(candidate,Change.Accept) { error("lock before commit") } }
        check(read().draft!!.stamp==candidate.draft!!.stamp && read().saved==null)
        commit(candidate,Change.Accept)
        rejects { commit(candidate,Change.Accept) }
        store.close()
        store.open(key)
        val accepted = read()
        check(accepted.draft==null && accepted.saved!!.cards.single().number==2)
        check(accepted.input.quote(accepted.saved.cards.single().span)=="I finished the shelf.")
        check(store.entry(entry)!!.let { it.body==text && !it.recall && it.outline==earlier })
        commit(accepted,Change.Reopen)
        val both=read()
        check(both.draft!!.cards.first().wording==null && both.saved!!.stamp==accepted.saved.stamp)
        commit(both,Change.Remove(Slot.SAVED))
        rejects { commit(both,Change.Remove(Slot.DRAFT)) }
        check(read().draft!!.stamp==both.draft.stamp)
        commit(read(),Change.Decide(setOf(1),Choice.KEEP))
        commit(read(),Change.Accept)
        stage(read())
        val update = read()
        check(update.draft!=null && update.saved!=null)
        fixtureDb(store,key) { OrganizationData(it).validate(CancellationSignal()) }
        store.journalWrite { it.policy(entry,true) }
        rejects { stage(update) }
        check(read(Source.Entry(entry,2)).let { it.saved==null && it.draft==null })
        val chat = store.chatPage().id
        fun send(message:String):Long {
            store.chatDraft(chat,message) { it() }
            return store.sendChatDraft(chat,message) { it() }
        }
        val first=send("Same.")
        store.saveChatAnswer(chat,"Do not include the assistant.") { it() }
        val answer=store.chatPage().sequences.last()
        val last=send("Same.")
        val selection=Source.Chat(chat,listOf(first,last))
        rejects { read(Source.Chat(chat,listOf(first,answer))) }
        check(store.writerPage(chat,0,CancellationSignal()).rows.map { it.id }==listOf(last,first))
        stage(read(selection))
        commit(read(selection),Change.Decide(setOf(1,2),Choice.KEEP))
        commit(read(selection),Change.Accept)
        check(read(selection).saved!!.cards.map { it.span.body }==listOf(0,1))
        check(store.writerPage(chat,0,CancellationSignal()).selections.single().key==selection.key)
        store.newChat()
        val other=store.chatPage()
        rejects { read(Source.Chat(other.id,listOf(last))) }
        rejects { read(selection) }
        fixtureDb(store,key) { OrganizationData(it).validate(CancellationSignal()) }
        store.deleteChat(other.id) { it() }
        check(read(selection).saved!=null)
        store.deleteChat(chat) { it() }
        fixtureDb(store,key) { db ->
            listOf("org_cards","org_writers","org_sets").forEach {
                db.rawQuery("SELECT 1 FROM $it LIMIT 1",emptyArray<String>()).use { check(!it.moveToFirst()) }
            }
        }
    }

    @Test fun memoryLifecycle() = withStore("approved-memory") { store, key ->
        val first = store.chatPage()
        val topic = "favorite_color"
        val query = "What is my favorite color?"
        fun send(chat:String, text:String):Long {
            store.chatDraft(chat,text) { it() }
            return store.sendChatDraft(chat,text) { it() }
        }
        val original = "My favorite color is tangerine."
        val seq = send(first.id, original)
        store.saveChatAnswer(first.id,"Thanks.") { it() }
        val reply = store.chatPage().sequences.last()
        store.chatDraft(first.id,"Keep my draft") { it() }
        val entry = store.commitEntry(null,"Journal stays private.","Private note")
        // The exact schema 10 layout must upgrade without inventing any saved facts.
        store.close()
        fixtureDb(store,key) { db -> dropMemorySchema(db); db.version=10 }
        store.open(key)
        val off = store.memorySnapshot()
        check(!off.enabled && off.items.isEmpty() && store.chatPage().draft=="Keep my draft")
        check(store.entry(entry)?.recall==false && store.memoryForTurn(first.id,query)==null)
        fun change(op:MemoryChange,view:MemorySnapshot=store.memorySnapshot()) {
            store.changeMemory(view,op) { it() }
        }
        fun save(p:Proposal,action:Approval,r:Revision?=null) =
            MemoryChange.Save(p,Category.PREFERENCES,action,r)
        val writer = MemorySource.Writer(first.id,seq)
        val fact = Proposal(topic,"tangerine",writer,MemoryScope.AllChats)
        val approve = save(fact,Approval.SAVE_ACROSS_CHATS)
        rejects { change(approve) }
        change(MemoryChange.Switch(true))
        rejects { store.memorySnapshot(WriterRef(first.id,reply)) }
        val ref = WriterRef(first.id,seq)
        val review = store.memorySnapshot(ref)
        check(review.sourceText==original)
        rejects { change(save(fact,Approval.CANCEL),review) }
        rejects { change(save(fact,Approval.SAVE_IN_THIS_CHAT),review) }
        rejects { change(save(Proposal(topic,"blue",MemorySource.Journal(entry,1),MemoryScope.AllChats),
            Approval.SAVE_ACROSS_CHATS),review) }
        rejects { store.changeMemory(review,approve) { error("locked before commit") } }
        check(store.memorySnapshot().items.isEmpty())
        change(approve,review)
        rejects { change(approve,review) }
        val prior = store.memorySnapshot().heads.single().revision
        check(prior.number==1L)
        store.close()
        store.open(key)
        check(store.memorySnapshot().enabled && store.memorySource(ref)==original)
        store.newChat()
        val second=store.chatPage()
        val pair = checkNotNull(store.memoryForTurn(second.id,query))
        val use=pair.second
        send(second.id,query)
        val turn=com.nullxoid.android.edge.MemoryTurn.resolve(pair.first,use,store.modelHistory(second.id),query)
        check(turn.answer?.text=="tangerine")
        store.saveChatAnswer(second.id,"tangerine",memory=use) { it() }
        val saved=store.chatPage().messages.last()
        check(saved.memoryTopic==topic)
        rejects { store.saveAnswerAsEntry(second.id,saved) }
        send(second.id,"Change topic.")
        check(store.modelHistory(second.id).map { it.body }==listOf("Change topic."))
        val corrected=save(Proposal(topic,"jade",writer,MemoryScope.AllChats),Approval.SAVE_ACROSS_CHATS,prior)
        rejects { store.changeMemory(store.memorySnapshot(),corrected) { error("cancel after invalidation") } }
        check(store.chatPage().messages.any { it.memoryTopic==topic })
        change(corrected)
        check(store.chatPage().messages.none { it.role=="assistant" })
        check(store.memorySnapshot().items.map { it.revision.fact.value }==listOf("jade","tangerine"))
        rejects { store.saveChatAnswer(second.id,"late result",memory=use) { it() } }
        rejects { change(MemoryChange.Forget(prior)) }
        val local = Proposal(topic,"teal",MemorySource.Manual,MemoryScope.Chat(second.id))
        change(save(local,Approval.SAVE_IN_THIS_CHAT))
        check(store.memoryForTurn(second.id,query)?.second?.revision?.fact?.value=="teal")
        store.selectChat(first.number)
        check(store.memoryForTurn(first.id,query)?.second?.revision?.fact?.value=="jade")
        store.selectChat(second.number)
        change(MemoryChange.Forget(store.memorySnapshot().heads.single { it.revision.fact.scope is MemoryScope.Chat }.revision))
        val revised=checkNotNull(store.memoryForTurn(second.id,query)).second
        store.saveChatAnswer(second.id,"jade",memory=revised) { it() }
        store.selectChat(first.number)
        store.deleteChat(first.id) { it() }
        check(store.chatPage().id==second.id && store.chatPage().messages.none { it.memoryTopic!=null })
        check(store.memorySnapshot().items.isEmpty() && store.memoryForTurn(second.id,query)==null)
        check(store.entry(entry)?.body=="Journal stays private.")
        change(save(local,Approval.SAVE_IN_THIS_CHAT))
        val localUse=checkNotNull(store.memoryForTurn(second.id,query)).second
        store.saveChatAnswer(second.id,"teal",memory=localUse) { it() }
        change(MemoryChange.Switch(false))
        check(store.memoryForTurn(second.id,query)==null && store.chatPage().messages.none { it.memoryTopic!=null })
        rejects { store.saveChatAnswer(second.id,"late result",memory=localUse) { it() } }
        change(MemoryChange.Forget(store.memorySnapshot().heads.single().revision))
        check(store.memorySnapshot().items.isEmpty())
    }

    @Test fun organizationRecovery() = withStore("thought-archive") { store,key ->
        val text="Maybe we should try cedar. What about pine?"
        val id=store.commitEntry(null,text,"Workshop")
        val source=Source.Entry(id,1)
        fun read() = store.readOrganization(source,OutputMode.SUMMARY)
        fun write(change:Change) = store.changeOrganization(read(),change) { it() }
        val cards=ReviewPlan.excerpts(read().input)
        write(Change.Stage(cards,cards.size))
        write(Change.Decide(setOf(1,2),Choice.KEEP))
        write(Change.Accept)
        write(Change.Reopen)
        write(Change.Edit(1,unclassified,"REVIEW-PINE-417"))
        val prior=read()
        val signal=CancellationSignal()
        val plan=Planning(1,PlanSource.kept(prior,prior.saved!!.cards.first()))
        val proposal=store.readPlanning(signal) { plan.preview(it,
            PlanFields(LocalDate.of(2027,1,8),"Get cedar","",true,-1,-1,link=true)) }
        store.confirmPlan(plan,proposal,false,signal) {it()}
        store.journalWrite { it.preferences(JournalPrefs("AMOLED")) }
        val secret=VaultArchive.newSecret()
        try {
            val bytes=java.io.ByteArrayOutputStream()
            store.backup(bytes,secret)
            check(!bytes.toByteArray().toString(Charsets.ISO_8859_1).contains("REVIEW-PINE-417"))
            fixtureDb(store,key) { db ->
                db.beginTransaction()
                try {
                    db.execSQL("UPDATE org_cards SET start16=1 WHERE ordinal=1")
                    rejects { OrganizationData(db).validate(CancellationSignal()) }
                } finally { db.endTransaction() }
            }
            store.commitEntry(id,text,"Corrected title")
            rejects { read() }
            store.restore(bytes.toByteArray().inputStream(),secret,DeviceKeyring()::wrapNew)
            val after=read()
            check(after.draft!!.stamp==prior.draft!!.stamp && after.saved!!.stamp==prior.saved!!.stamp)
            check(after.draft.cards.first().wording=="REVIEW-PINE-417" && after.draft.remaining==1)
            check(after.input.bodies.single()==text && store.entry(id)?.recall==false)
            check(store.connected(CardAnchor.Entry(id),true,signal).plans.single().id==proposal.item.id)
            check(store.readJournal { it.preferences() }.theme=="AMOLED")
            store.deleteEntry(id)
            check(store.agenda(proposal.item.day,signal).items.single().id==proposal.item.id)
            check(store.agenda(proposal.item.day,signal).linked.isEmpty())
            rejects { read() }
        } finally { secret.fill(0) }
    }

    @Test fun memoryRecovery() = withStore("memory-archive") { store, key ->
        val chat = store.chatPage().id
        val query="What is my project code?"
        fun change(op:MemoryChange) = store.changeMemory(store.memorySnapshot(),op) { it() }
        change(MemoryChange.Switch(true))
        val stamp = System.currentTimeMillis()+86_400_000L
        val fact=Proposal("project_code","HARBOR-573",MemorySource.Manual,MemoryScope.AllChats,stamp)
        change(MemoryChange.Save(fact,Category.PROJECTS,Approval.SAVE_ACROSS_CHATS,null))
        val use = checkNotNull(store.memoryForTurn(chat,query)).second
        store.saveChatAnswer(chat,"HARBOR-573",memory=use) { it() }
        val secret = VaultArchive.newSecret()
        val bytes = java.io.ByteArrayOutputStream()
        try {
            store.backup(bytes,secret)
            check(!bytes.toByteArray().toString(Charsets.ISO_8859_1).contains("HARBOR-573"))
            store.close()
            fixtureDb(store,key) { db ->
                val expired=MemoryData(db,stamp)
                check(expired.lookup(chat,query)==null)
                db.beginTransaction()
                try { check(expired.expire()); db.setTransactionSuccessful() } finally { db.endTransaction() }
                check(expired.snapshot().items.isEmpty())
            }
            store.open(key)
            check(store.chatPage().messages.isEmpty())
            store.restore(bytes.toByteArray().inputStream(),secret,DeviceKeyring()::wrapNew)
            val restored=store.memorySnapshot()
            check(!restored.enabled && restored.items.single().revision.fact.value=="HARBOR-573")
            check(store.memoryForTurn(chat,query)==null && store.chatPage().messages.isEmpty())
            change(MemoryChange.Switch(true))
            check(store.memoryForTurn(chat,query)?.second?.revision?.fact?.value=="HARBOR-573")
            rejects { store.saveChatAnswer(chat,"late",memory=use) { it() } }
        } finally { secret.fill(0) }
    }

    @Test fun memoryPrototype() = withStore("memory-prototype") { store, key ->
        val first = store.chatPage().id
        val entry = store.commitEntry(null, "My favorite color is blue.", "Synthetic")
        store.journalWrite { it.grant(first, entry) }
        store.newChat()
        val second = store.chatPage().id
        store.close()
        val source = MemorySource.Journal(entry, 1)
        val chatOnly = Proposal("color", "blue", source, MemoryScope.Chat(first))
        val future = Proposal("color", "blue", source, MemoryScope.AllChats)
        var stamp = 10L
        var live = true
        var cancelOnInvalidation = false
        fun ledger(db: SQLiteDatabase, chat: String) = DisposableMemoryLedger(db, chat,
            { stamp }, { live }, { origin ->
                when (origin) {
                    MemorySource.Manual -> SourceAccess.ALL_CHATS
                    is MemorySource.Writer -> SourceAccess.DENIED
                    is MemorySource.Journal -> {
                        val journal = JournalData(db)
                        val allowed = journal.recall(chat, "favorite color").any {
                            it.id == origin.entry && it.revision == origin.revision
                        }
                        when {
                            !allowed -> SourceAccess.DENIED
                            journal.scope(chat) != null -> SourceAccess.THIS_CHAT
                            else -> SourceAccess.ALL_CHATS
                        }
                    }
                }
            }, { id ->
                db.delete("linked_fixture", "id=?", arrayOf(id))
                if (cancelOnInvalidation) live = false
            })
        val before = fixtureDb(store, key) { db ->
            DisposableMemoryLedger.install(db)
            db.execSQL("CREATE TABLE linked_fixture(id TEXT PRIMARY KEY)")
            val repo = ledger(db, first)
            rejects { repo.confirm(chatOnly, Approval.CANCEL) }
            rejects { repo.confirm(future, Approval.SAVE_ACROSS_CHATS) }
            check(repo.current("color") == null)
            val firstRevision = repo.confirm(chatOnly, Approval.SAVE_IN_THIS_CHAT)
            db.execSQL("INSERT INTO linked_fixture VALUES(?)", arrayOf(firstRevision.id))
            firstRevision
        }
        fixtureDb(store, key) { db ->
            val repo = ledger(db, first)
            fun links() = db.rawQuery("SELECT count(*) FROM linked_fixture", emptyArray<String>()).use {
                check(it.moveToFirst()); it.getInt(0)
            }
            check(repo.current("color")?.fact?.value == "blue")
            check(ledger(db, second).current("color") == null)
            stamp = 20
            val corrected = Proposal("color", "purple", MemorySource.Manual, MemoryScope.Chat(first), 40)
            cancelOnInvalidation = true
            rejects { repo.confirm(corrected, Approval.SAVE_IN_THIS_CHAT, before) }
            rejects { repo.current("color") }
            live = true
            cancelOnInvalidation = false
            check(repo.current("color")?.number == 1L && links() == 1)
            val next = repo.confirm(corrected, Approval.SAVE_IN_THIS_CHAT, before)
            check(next.createdAt == 10L && next.confirmedAt == 20L && next.number == 2L && links() == 0)
            check(repo.current("color")?.fact?.value == "purple")
            rejects { repo.confirm(corrected, Approval.SAVE_IN_THIS_CHAT, before) }
            rejects { repo.forget(before) }
            stamp = 40
            check(repo.current("color") == null)
            repo.forget(next)
            check(repo.current("color") == null)
            val journal = JournalData(db)
            journal.grant(first, null)
            journal.policy(entry, true)
            val version = journal.recall(first, "favorite color").single().revision
            val revised = MemorySource.Journal(entry, version)
            repo.confirm(Proposal("color", "blue", revised, MemoryScope.AllChats), Approval.SAVE_ACROSS_CHATS)
            check(ledger(db, second).current("color")?.fact?.value == "blue")
            journal.policy(entry, false)
            check(ledger(db, second).current("color") == null)
            repo.revoke(revised)
            db.rawQuery("SELECT count(*) FROM memory_fixture", emptyArray<String>()).use {
                check(it.moveToFirst() && it.getInt(0) == 0)
            }
        }
    }

    @Test fun privatePlanningAndRecall() = withStore("planner") { store, key ->
        val chat = store.chatPage().id
        val id = store.commitEntry(null, "Rain on the summit. ".repeat(24) + "I finished a cedar bridge.", "Workshop")
        store.commitEntry(null, "The private bridge is gold.", "Secret")
        store.journalWrite { it.policy(id, true) }
        fun ask(text: String): List<Passage> {
            store.chatDraft(chat, text) { it() }
            store.sendChatDraft(chat, text) { it() }
            return store.readJournal { it.recallForTurn(chat, text) }
        }
        fun answer(text: String, refs: List<Passage>) = store.saveChatAnswer(chat, text, refs) { it() }
        fun day(date: LocalDate) = store.agenda(date, CancellationSignal())
        answer("Okay, Rowan.", ask("Call me Rowan.").also { check(it.isEmpty()) })
        val direct = ask("What did I finish?")
        check(direct.single().id == id && "cedar" in direct.single().text)
        answer("An unsupported guess.", direct)
        store.close()
        fixtureDb(store, key) { db ->
            dropPlanningSchema(db)
            db.version = 8
        }
        store.open(key)
        check(store.chatPage().id == chat && store.entry(id)?.recall == true)
        // Links created on v8 have no passage number. Resolve only the prior authorized subject.
        val follow = ask("What material was it?")
        check(follow.single().text == direct.single().text)
        check(store.modelHistory(chat).map { it.body } ==
            listOf("Call me Rowan.", "Okay, Rowan.", "What material was it?"))
        answer("Cedar", follow)
        check(ask("Tell me more") == follow)
        answer("Cedar again", follow)
        check(ask("Change topic. Name a color.").isEmpty())
        answer("Blue", emptyList())
        store.journalWrite { it.policy(id, false); it.grant(chat, id) }
        check(store.readJournal { it.recall(chat, "What material was in Workshop?") }.isEmpty())
        check(store.readJournal { it.recall(chat, "What did I finish?") }.single().id == id)
        val single = ask("What about the bridge?")
        check(single.single().id == id)
        answer("A bridge", single)
        check(ask("What material was it?") == single)
        answer("Cedar", single)
        store.newChat()
        check(store.readJournal { it.recallForTurn(store.chatPage().id, "bridge") }.isEmpty())
        store.selectChat(1)
        store.commitEntry(id, "The new bridge is birch.", "Workshop")
        rejects { answer("Stale", single) }
        check(ask("What material was it?").none { "cedar" in it.text })
        store.journalWrite { it.grant(chat, null) }
        check(ask("What material was it?").isEmpty())

        val date = LocalDate.of(2028, 2, 29)
        val plan = PlanItem(date, "Lakeside session", "private itinerary", start = 540, end = 600)
        val task = PlanItem(date, "Carry water", task = true)
        fun write(item: PlanItem, delete: Boolean = false) = store.writePlan(item, delete) { it() }
        rejects { store.writePlan(task, false) {} }
        check(day(date).items.isEmpty())
        write(plan)
        write(task)
        check(day(date).counts[date] == 2 && day(date).items.map { it.id } == listOf(task.id, plan.id))
        check(store.readJournal { it.recall(chat, "Lakeside itinerary") }.isEmpty())
        val saved = day(date).items.first()
        write(saved.copy(day = date.plusDays(1), done = true))
        rejects { write(saved) }
        rejects { write(saved, true) }
        rejects { write(plan.copy(id = "equal-times",start = 600)) }
        store.close()
        store.open(key)
        val moved = day(date.plusDays(1)).items.single()
        check(moved.done && moved.revision == 2L && day(date).items.single().id == plan.id)
        write(moved.copy(done = false))
        val reopened = day(moved.day).items.single()
        check(!reopened.done)
        write(reopened, true)
        check(day(moved.day).items.isEmpty())
        val deadline = PlanItem(date, "Return the key", task = true, end = 780)
        val endOnly = PlanItem(date, "Practice", end = 570)
        val startOnly = PlanItem(date, "Lesson", start = 600)
        val untimed = PlanItem(date, "Walk")
        val legacy = PlanItem(date, "Old task", task = true, start = 30, end = 60, done = true)
        listOf(untimed, legacy, startOnly, endOnly, deadline).forEach { write(it) }
        rejects { write(deadline.copy(id = "bad-minute", end = 1440)) }
        store.close()
        store.open(key)
        val daily = day(date)
        check(daily.counts[date] == 6 && daily.taskProgress == "1 of 2 complete")
        check(daily.tasks == listOf(deadline, legacy).map { it.copy(revision = 1) })
        check(daily.activities == listOf(plan, endOnly, startOnly, untimed).map { it.copy(revision = 1) })
        write(daily.tasks.first().copy(end = -1))
        check(day(date).tasks.first() == deadline.copy(end = -1, revision = 2))
        rejects { store.agenda(date, CancellationSignal().apply { cancel() }) }
    }

    @Test fun linkedActivityProgress() = withStore("activity-work") { store, key ->
        val date = LocalDate.of(2020, 3, 1)
        fun write(item: PlanItem, delete: Boolean = false) = store.writePlan(item, delete) { it() }
        fun day(on: LocalDate) = store.agenda(on, CancellationSignal())
        val task = PlanItem(date, "Build enclosure", task = true)
        val other = PlanItem(date.plusMonths(1), "Second build", task = true, done = true)
        val old = PlanItem(date.minusDays(1), "Draft", start = 540, end = 600)
        write(task)
        write(other)
        write(old)
        // Exercise the exact prior schema with real records. Never infer old time or links.
        store.close()
        fixtureDb(store,key) { db ->
            dropConnections(db)
            db.version = 12
        }
        store.open(key)
        check(day(old.day).items.single() == old.copy(revision = 1))
        check(day(date).totals.isEmpty())
        val first = old.copy(revision = 1, linkedTask = task.taskRef(), done = true, minutes = 45)
        val next = PlanItem(date.minusMonths(2), "Print", done = true, minutes = 90, linkedTask = task.taskRef())
        val noTime = PlanItem(date, "Test fit", done = true, linkedTask = task.taskRef())
        val later = first.repeatActivity().copy(day = date.plusMonths(1))
        fun history() = store.taskActivities(task.id, 0, CancellationSignal()).rows
        fun totals() = day(date).totals[task.id]
        rejects { store.writePlan(first,false) { error("discard") } }
        check(totals() == null && day(old.day).items.single().linkedTask == null)
        for (activity in listOf(first, next, noTime, later)) write(activity)
        check(totals() == ActivityTotals(3,135,1,1) && history().size == 4)
        check(day(date).taskProgress == "0 of 1 complete")
        check(store.taskChoices("ENCLOSURE",0,CancellationSignal()).rows.single().id == task.id)
        rejects { write(first) }
        rejects { write(later.copy(id = "bad", linkedTask = task.taskRef().copy(id = first.id))) }
        rejects { write(later.copy(id = "not-found", linkedTask = task.taskRef().copy(id = "missing"))) }
        rejects { write(later.copy(id = "future", day = LocalDate.now().plusDays(1), done = true)) }
        write(day(date).tasks.single().copy(done = true))
        store.close()
        store.open(key)
        check(day(date).tasks.single().done && totals() == ActivityTotals(3,135,1,1))
        check(history().all { it.linkedTask?.done == true })
        write(day(date).tasks.single().copy(done = false))
        write(history().single { it.id == next.id }.copy(minutes = 75))
        check(totals() == ActivityTotals(3,120,1,1))
        write(history().single { it.id == first.id }.copy(linkedTask = other.taskRef()))
        check(totals() == ActivityTotals(2,75,1,1))
        check(day(other.day).totals[other.id] == ActivityTotals(1,45))
        write(day(other.day).tasks.single(), true)
        val detached = day(first.day).items.single()
        check(detached.linkedTask == null && detached.minutes == 45)
        write(history().single { it.id == next.id }.copy(linkedTask = null))
        write(history().single { it.id == noTime.id }, true)
        check(totals() == ActivityTotals(planned = 1))
        repeat(PLAN_PAGE) { write(PlanItem(date.minusDays(3), "Sample $it", linkedTask = task.taskRef())) }
        val page = store.taskActivities(task.id, 0, CancellationSignal())
        val tail = store.taskActivities(task.id, PLAN_PAGE, CancellationSignal())
        check(page.hasNext && page.rows.size == PLAN_PAGE && !tail.hasNext && tail.rows.size == 1)
        check((page.rows + tail.rows).map { it.id }.distinct().size == PLAN_PAGE + 1)
        rejects { store.taskActivities(task.id, 0, CancellationSignal().apply { cancel() }) }
        rejects { store.taskChoices("",0,CancellationSignal().apply { cancel() }) }
    }

    @Test fun climbLargeLedger() = withStore("climb-large") { store,key ->
        val day=LocalDate.now()
        val h=Habit("Proofs",HabitGoal.BUILD,HabitGoal.BUILD.defaults.mapIndexed { i,label ->
            HabitAction(label,outcome=if(i==0)Outcome.WIN else Outcome.HOLD)
        })
        store.updateCalendar({it.saveHabit(h)}){it()}
        store.close()
        // The same distribution as the 0.10.0 field benchmark. Seed before any cached read.
        fixtureDb(store,key) { db ->
            db.beginTransaction()
            try {
                h.actions.forEachIndexed { i,a ->
                    db.execSQL("""WITH RECURSIVE seq(n) AS (SELECT ? UNION ALL SELECT n+3 FROM seq WHERE n+3<100000)
                        INSERT INTO habit_taps(id,habit,action,label,goal,day,stamp,activity,from_session)
                        SELECT 't'||n,?,?,?,'BUILD',?-CAST(n/200 AS INT),0,NULL,0 FROM seq""",
                        arrayOf<Any>(i,h.id,a.id,a.label,day.toEpochDay()))
                }
                db.execSQL("INSERT INTO climb_outcomes SELECT t.id,r.kind FROM habit_taps t JOIN climb_rules r ON r.action=t.action")
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
        store.open(key)
        val signal=CancellationSignal()
        val target=ClimbTarget(h.id,h.goal)
        fun read()=store.climb(signal){read(target)}
        fun now()=SystemClock.elapsedRealtimeNanos()
        val start=now()
        val first=read()
        metric("climb_100k_first_us",micros(start))
        val p=first.progress
        check(p.total==500 && p.events==100000 && p.current==500 && p.points.size==5)
        check(first.history.size==32 && first.more)
        val warm=List(15) {
            val t=now()
            val view=read()
            micros(t).also { check(view==first) }
        }.sorted()
        metric("climb_100k_warm_median_us",warm[7])
        val latest=store.climb(signal){read(target.copy(tap="t0"))}
        store.updateCalendar({it.climb.classify(latest,Outcome.RESET)}){it()}
        val edited=now()
        val conflict=read()
        metric("climb_100k_edited_us",micros(edited))
        check(conflict.progress.pending==day && conflict.progress.events==99800)
        val pick=conflict.choices.single { it.id=="t0" }
        store.updateCalendar({it.climb.resolve(conflict,pick)}){it()}
        val resolved=read().progress
        check(resolved.pending==null && resolved.current==0 && resolved.best==499 && resolved.events==100000)
        check(store.climb(signal){progress(h.id,h.goal,day.minusDays(1))}.total==499)
        store.close()
        store.open(key)
        check(read().progress==resolved)
    }

    @Test fun climbSessionCorrections() = withStore("climb-session") { store,_ ->
        val today=LocalDate.now()
        val yesterday=today.minusDays(1)
        val habit=Habit("Observe",HabitGoal.MONITOR,HabitGoal.MONITOR.defaults.map { HabitAction(it,outcome=Outcome.OBSERVE) })
        val action=habit.actions.first().id
        val item=PlanItem(yesterday,"Session",done=true)
        fun view(day:LocalDate)=store.climb(CancellationSignal()){progress(habit.id,habit.goal,day)}
        store.updateCalendar({
            it.saveHabit(habit)
            it.save(item,SessionChoice(newAction=action))
            it.tap(action,today)
        }){it()}
        val before=view(today)
        check(before.total==2 && before.current==null && view(yesterday).total==1)
        val move=item.copy(day=today,revision=1)
        rejects { store.updateCalendar({
            it.save(move)
            check(it.climb.progress(habit.id,habit.goal).total==1)
        }){error("revoked")} }
        check(view(today)==before && view(yesterday).total==1)
        store.writePlan(move,false){it()}
        check(view(yesterday).events==0 && view(today).total==1 && view(today).events==2)
        store.updateCalendar({it.save(item.copy(revision=2))}){it()}
        check(view(today)==before && view(yesterday).total==1)
    }

    @Test fun climbLifecycle() = withStore("climb") { store,key ->
        val signal=CancellationSignal()
        val today=LocalDate.now()
        val h=Habit("Fictional habit",HabitGoal.STOP,listOf(
            HabitAction("Wait",outcome=Outcome.WIN),HabitAction("Tried",outcome=Outcome.HOLD),
            HabitAction("Setback",outcome=Outcome.RESET)))
        val series=ClimbTarget(h.id,h.goal)
        fun view(id:String?=null)=store.climb(signal){read(series.copy(tap=id))}
        fun update(f:(Connections)->Unit)=store.updateCalendar(f){it()}
        val chat=store.chatPage()
        val entry=store.commitEntry(null,"Private sample","Print")
        store.journalWrite{it.star(entry,"Print",1000,"Artwork")}
        update { db->
            db.saveHabit(h)
            for(i in 1..48)db.tap(h.actions[if(i==18)2 else 0].id,today.minusDays(49L-i),id="x"+i)
        }
        val p=view().progress
        check(p.current==30 && p.total==47 && p.points.map{it.step}==listOf(1,7,30))
        val first=view("x7")
        val quote="Teacup 8X47"
        update { it.climb.saveNote(first,quote,true) }
        rejects {update { it.climb.saveNote(first,"stale",false) }}
        val saved=view("x7")
        val star=store.climb(signal){stars().single()}
        update { it.climb.link(saved,star) }
        val point=SkyPoint(star.id,StarCursor(star.day,entry),star.title,Instant.ofEpochMilli(star.day).atZone(ZoneId.systemDefault()).toLocalDate())
        check(store.climb(signal){destination(point)}?.climb?.tap=="x7")
        check(view("x7").star==star && !store.entry(entry)!!.recall)
        rejects {store.updateCalendar({it.tap(h.actions[2].id,today)}){error("revoked")}}
        check(view().progress==p)
        update { it.tap(h.actions[2].id,today,id="slip") }
        val slip=view()
        check(slip.progress.current==0 && slip.progress.total==47 && slip.reminder?.body==quote)
        update { it.tap(h.actions[0].id,today,id="win") }
        val conflict=view()
        check(conflict.progress.pending==today && conflict.reminder==null)
        update { it.tap(h.actions[1].id,today,id="partial") }
        rejects {update {it.climb.resolve(conflict,conflict.choices.first())}}
        val review=view()
        check(review.picked?.id=="partial")
        update { it.climb.resolve(review,review.choices.single{r->r.id=="slip"}) }
        check(view().reminder?.body==quote && view().history.size==32 && view().more)
        check(store.chatPage()==chat && store.memorySnapshot().items.isEmpty())
        val snapshot=store.beginSearch(signal)
        val hit=store.search(snapshot,signal){it.batch(SearchText("8X47"),SearchSource.REFLECTION,null,5).hits.single()}
        check((store.search(snapshot,signal){it.read(hit)}.target as Destination.Calendar).climb?.tap=="x7")
        store.close()
        store.open(key)
        check(view().reminder?.body==quote)
        val bytes=java.io.ByteArrayOutputStream()
        val secret=VaultArchive.newSecret()
        try{
            store.backup(bytes,secret)
            check(!bytes.toByteArray().toString(Charsets.ISO_8859_1).contains(quote))
            store.restore(bytes.toByteArray().inputStream(),secret,DeviceKeyring()::wrapNew)
            check(view().reminder==null && view("x7").note?.body==quote && view("x7").star==star)
        }finally{secret.fill(0)}
        val restored=view("x7")
        update { it.climb.saveNote(restored,quote,true) }
        update { it.tap(h.actions[2].id,today.minusDays(48),id="early") }
        check(view().progress.pending==today.minusDays(48))
        val keep=view("x7")
        update { it.climb.classify(keep,Outcome.HOLD) }
        store.close()
        store.open(key)
        check(view("x7").note?.again==false)
        check(view("x7").star==null && view("x7").note?.body==quote && store.entry(entry)?.star?.id==star.id)
        update { it.climb.remove("x7",h.id,checkNotNull(keep.selected).day) }
        rejects {view("x7")}
        check(store.entry(entry)?.star?.id==star.id)
        val actual=store.calendarWeek(today,signal).habits.single()
        update { it.saveHabit(actual.copy(actions=actual.actions.reversed())) }
        check(store.calendarWeek(today,signal).habits.single().actions==actual.actions.reversed())
        rejects {store.climb(CancellationSignal().apply{cancel()}){read(series)}}
    }

    @Test fun reviewedMove() = withStore("reviewed-move") { store,_ ->
        val signal=CancellationSignal()
        val day=LocalDate.of(2027,1,9)
        val tomorrow=day.plusDays(1)
        val entry=store.commitEntry(null,"Private original","Studio")
        val source=PlanSource.entry(checkNotNull(store.entry(entry)))
        val create=Planning(1,source)
        val plan=store.readPlanning(signal) {
            create.preview(it,PlanFields(day,"Proof","Keep margins",false,600,645,link=true))
        }
        store.confirmPlan(create,plan,false,signal) { it() }
        val original=store.agenda(day,signal).items.single()
        fun write(op:(Connections)->Unit)=store.updateCalendar(op) { it() }
        write { it.prioritize(original,true); it.save(PlanItem(tomorrow,"Proof",start=630,end=660)) }
        fun session()=Moving(1,original,false)
        fun preview(s:Moving,start:Int=600)=store.readPlanning(signal) { s.preview(it,MoveChoice(tomorrow,start)) }
        fun save(s:Moving,r:MoveReview,overlap:Boolean=false)=store.confirmMove(s,r,overlap,signal) { it() }
        val first=session()
        val conflict=preview(first)
        check(conflict.conflicts.minutes==15 && conflict.conflicts.alternative?.start()==660)
        rejects { save(first,conflict) }
        val alt=preview(first,660)
        rejects { save(first,conflict,true) }
        rejects { store.confirmMove(first,alt,false,signal) { error("Simulated lock at commit") } }
        check(store.agenda(day,signal).items.single()==original)
        rejects { save(first,alt) }
        val second=session()
        val changed=preview(second)
        val busy=store.agenda(tomorrow,signal).items.single()
        write { it.save(busy.copy(notes="new revision")) }
        rejects { save(second,changed,true) }
        val timerSession=session()
        val timed=preview(timerSession,660)
        write { it.setTimer(SessionTimer("timer","Proof",day,null,null,original.id,0,-1,1),true) }
        rejects { save(timerSession,timed) }
        write { it.stopTimer("timer") }
        val final=session()
        val ready=preview(final,660)
        save(final,ready)
        rejects { save(final,ready) }
        check(store.agenda(day,signal).items.isEmpty())
        val expected=original.copy(day=tomorrow,start=660,end=705,revision=2)
        val live=store.agenda(tomorrow,signal)
        check(live.items.single { it.id==original.id }==expected)
        check(original.id in live.linked && original.id in store.calendarWeek(tomorrow,signal).priorities)
        val card=store.connected(CardAnchor.Entry(entry),true,signal).plans.single()
        check(card.day==tomorrow && card.revision==2L && card.id==expected.id)
        val stamp=store.beginSearch(signal)
        val hits=store.search(stamp,signal) { it.batch(SearchText("Proof"),SearchSource.PLAN,null,10).hits }
        check(hits.size==2)
        val target=store.search(stamp,signal) { it.read(hits.single { row -> row.planId==original.id }) }.target as Destination.Calendar
        check(target.plan==PlanTarget(original.id,2) && target.day==tomorrow)
        check(!store.entry(entry)!!.recall)
        val task=PlanItem(day,"Task",task=true,end=1050)
        write { it.save(task) }
        val moving=Moving(1,store.agenda(day,signal).tasks.single(),false)
        val due=store.readPlanning(signal) { moving.preview(it,MoveChoice(tomorrow,-1)) }
        save(moving,due)
        check(store.agenda(tomorrow,signal).tasks.single()==task.copy(day=tomorrow,revision=2))
    }

    @Test fun universePagingAndSources() = withStore("universe") { store,_ ->
        val zone=ZoneId.of("America/New_York")
        val month=YearMonth.of(2026,11)
        fun at(m: YearMonth)=m.atDay(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end=at(month.plusMonths(1))
        val ids=(0..68).map { i ->
            val id=store.commitEntry(null,"One private line $i","Entry $i")
            store.journalWrite { it.star(id,"Print",if(i==68) end else end-1,"Details") }
            id
        }
        fun page(after:StarCursor?=null)=store.query { it.universe(month,zone,after) }
        val first=page()
        val second=page(checkNotNull(first.next))
        val third=page(checkNotNull(second.next))
        check(first.total==68 && first.later==month.plusMonths(1) && first.earlier==null)
        check(third.next==null && third.points.size==4)
        val points=first.points+second.points+third.points
        check(points.map { it.cursor.entry }==ids.take(68).sorted())
        check(points.all { it.day==month.atEndOfMonth() })
        val star=points.first()
        val source=star.cursor.entry
        check(store.query { it.milestone(star) }=="Details")
        check(!store.entry(source)!!.recall)
        store.journalWrite { it.star(source,"Updated",end-1,"New") }
        check(page().points.first().id==star.id && store.query { it.milestone(star) }==null)
        store.journalWrite { it.removeStar(source) }
        check(page().total==67 && store.entry(source)!=null)
        store.deleteEntry(ids.last())
        check(page().later==null)
        check(store.query { it.universe(month.plusMonths(1),zone) }.earlier==month)
    }

    @Test fun reviewedPlanning() = withStore("reviewed-planning") { store,key ->
        val signal = CancellationSignal()
        val day = LocalDate.of(2027,1,9)
        val chat = store.chatPage().id
        val text = "Test the finish on the cedar shelf."
        store.chatDraft(chat,text) { it() }
        val sequence = store.sendChatDraft(chat,text) { it() }
        store.saveChatAnswer(chat,"Fictional reply") { it() }
        val answer = store.chatPage().sequences.last()
        store.chatDraft(chat,"Untouched chat draft") { it() }
        store.saveDraft("Untouched journal draft")
        val history = store.messages(chat)
        val writer = PlanSource.message(WriterRef(chat,sequence),text)
        fun open(s: PlanSource) = store.readPlanning(signal) { it.open(s) }
        rejects { open(PlanSource.message(WriterRef(chat,answer),"Fictional reply")) }
        rejects { open(PlanSource.message(WriterRef(chat,sequence),"Other words")) }
        check(!open(writer))
        fun memory(change: MemoryChange) = store.changeMemory(store.memorySnapshot(),change) { it() }
        memory(MemoryChange.Switch(true))
        memory(MemoryChange.Save(Proposal("work_block","45 minutes",MemorySource.Manual,MemoryScope.Chat(chat)),
            Category.PREFERENCES,Approval.SAVE_IN_THIS_CHAT,null))
        fun kept(src: Source): PlanSource {
            fun read() = store.readOrganization(src,OutputMode.PLAN)
            fun change(c: Change) = store.changeOrganization(read(),c) { it() }
            val cards = ReviewPlan.excerpts(read().input)
            change(Change.Stage(cards,cards.size))
            val draft = read()
            rejects { PlanSource.kept(draft,draft.draft!!.cards.first()) }
            change(Change.Decide(cards.map { it.number }.toSet(),Choice.KEEP))
            change(Change.Accept)
            val saved = read()
            return PlanSource.kept(saved,saved.saved!!.cards.last())
        }
        val card = kept(Source.Chat(chat,listOf(sequence)))
        check(open(card) && card.original == text)
        val pref = store.readPlanning(signal) { it.preference(card) }!!
        check(pref.scope == BlockScope.CHAT && pref.minutes==45)
        val blocker = PlanItem(day,"Other",start=630,end=660)
        store.updateCalendar({it.save(blocker)}) { it() }
        fun plans() = store.agenda(day,signal).items
        fun preview(s: Planning, start: Int, block: WorkBlock? = pref, link: Boolean=false) =
            store.readPlanning(signal) { s.preview(it,PlanFields(day,"Private copy","",false,start,start+45,block,link)) }
        fun save(s: Planning, p: PlanPreview, overlap: Boolean = false) = store.confirmPlan(s,p,overlap,signal) { it() }
        val first = Planning(1,card)
        val busy = preview(first,600)
        check(busy.conflicts.minutes==15 && busy.conflicts.alternative==PlanTime(660,705))
        rejects { save(first,busy) }
        store.updateCalendar({it.save(plans().single().copy(title="Changed"))}) { it() }
        rejects { save(first,busy,true) }
        val canceled = Planning(1,writer)
        val ready = preview(canceled,660)
        rejects { store.confirmPlan(canceled,ready,false,signal) { canceled.close(); it() } }
        check(plans().size==1)
        val second = Planning(1,card)
        val superseded = preview(second,600)
        val chosen = preview(second,660,link=true)
        rejects { save(second,superseded,true) }
        save(second,chosen)
        rejects { save(second,chosen) }
        val copy = plans().single { it.id==chosen.item.id }
        check(!copy.done && copy.minutes==0 && copy.revision==1L && store.currentTimer()==null)
        val anchor=CardAnchor.Writer(WriterRef(chat,sequence))
        val cards=store.connected(anchor,true,signal)
        check(cards.plans.single().id==copy.id && cards.memories.single().value=="45 minutes")
        check(store.connected(CardAnchor.Plan(copy.id),true,signal).thoughts.single().used)
        check(store.connected(anchor,false,signal).plans.isEmpty())
        check(store.connected(anchor,false,signal).memories.isEmpty())
        check(store.readPlanning(signal) { it.conflicts(copy,java.time.ZoneId.systemDefault()) }.minutes==0)
        val ask = Asking(1,OnceItem(copy))
        val allowed = ask.preview(true,true,false,PlanQuestion.LENGTH)
        check(store.answerOnce(ask,allowed,signal)=="45 minutes")
        rejects { store.answerOnce(ask,allowed,signal) }
        val stale = Asking(1,OnceItem(copy))
        val request = stale.preview(false,false,true,PlanQuestion.TITLE)
        store.updateCalendar({ it.save(copy.copy(notes="later")) }) { it() }
        rejects { store.answerOnce(stale,request,signal) }
        val forgotten = Planning(1,writer)
        val approved = preview(forgotten,900)
        memory(MemoryChange.Forget(store.memorySnapshot().heads.single().revision))
        rejects { save(forgotten,approved) }
        check(store.connected(anchor,true,signal).memories.isEmpty())
        val privateId = store.commitEntry(null,"Keep private. Test 🌳 wood.","Private")
        val passage = kept(Source.Entry(privateId,1))
        check(!open(passage) && passage.writer==null && passage.original.contains("🌳"))
        val journal = Planning(1,passage)
        rejects { preview(journal,900) }
        val task = store.readPlanning(signal) { journal.preview(it,PlanFields(day,"A task","",true,-1,900,link=true)) }
        save(journal,task)
        val entryAnchor=CardAnchor.Entry(privateId)
        check(store.connected(entryAnchor,true,signal).plans.single().id==task.item.id)
        check(store.connected(entryAnchor,true,signal).memories.isEmpty())
        val changed = Planning(1,passage)
        val invalid = preview(changed,900,null)
        store.commitEntry(privateId,"Updated","Private")
        rejects { save(changed,invalid) }
        check(store.connected(entryAnchor,true,signal).plans.isEmpty())
        check(store.entry(privateId)?.recall==false && store.entry(privateId)?.conversations!!.isEmpty())
        check(store.messages(chat)==history && store.chatPage().draft=="Untouched chat draft")
        val switched = Planning(1,card)
        val previous = preview(switched,900,null)
        store.newChat()
        rejects { save(switched,previous) }
        store.close()
        store.open(key)
        check(plans().size==3 && plans().single { it.id==copy.id }.end==705)
        check(store.connected(anchor,true,signal).plans.single().id==copy.id)
        store.updateCalendar({it.unlink(copy.id)}) { it() }
        check(plans().size==3 && store.connected(anchor,true,signal).plans.isEmpty())
        check(store.messages(chat)==history)
    }

    @Test fun connectedCardLifecycle() = withStore("linked-cards") { store,key ->
        val signal=CancellationSignal()
        val day=LocalDate.of(2027,1,1)
        val chat=store.chatPage().id
        val text="Remember the sketchbook"
        store.chatDraft(chat,text) {it()}
        val seq=store.sendChatDraft(chat,text) {it()}
        val source=PlanSource.message(WriterRef(chat,seq),text)
        fun schedule(link:Boolean):PlanItem {
            val session=Planning(1,source)
            val preview=store.readPlanning(signal) { session.preview(it,
                PlanFields(day,text,"",false,1410,30,link=link)) }
            store.confirmPlan(session,preview,true,signal) {it()}
            return preview.item
        }
        val free=schedule(false)
        val linked=schedule(true)
        val agenda=store.agenda(day,signal)
        check(agenda.linked==setOf(linked.id) && free.id !in agenda.linked)
        check(store.agenda(day.plusDays(1),signal).overnight.size==2)
        store.journalWrite { it.preferences(JournalPrefs("AMOLED","Quiet",false,true)) }
        store.close()
        store.open(key)
        check(store.readJournal { it.preferences() }==JournalPrefs("AMOLED","Quiet",false,true))
        store.journalWrite { it.preferences(JournalPrefs("Dark")) }
        check(store.readJournal { it.preferences() }.theme=="Dark")
        store.deleteChat(chat) {it()}
        val after=store.agenda(day,signal)
        check(after.items.size==2 && after.linked.isEmpty())
        rejects { store.connected(CardAnchor.Plan(linked.id),true,signal) }
    }

    @Test fun vaultWideSearch() = withStore("vault-wide") { store,_ ->
        val signal = CancellationSignal()
        val day = LocalDate.of(2025,1,14)
        val chat = store.chatPage()
        val entry = store.commitEntry(null,"🌲 First note. Cedar 🌲 pattern.","Étude")
        store.journalWrite { it.outline(entry,1,Outline("Cedar outline",2,2,true)) }
        store.saveDraft(NoteDraft(null,"Cedar journal draft","Unfinished").encode())
        store.addAttachment(entry,"cedar.txt","do not search my payload".toByteArray())
        store.chatDraft(chat.id,"Cedar message") { it() }
        val first = store.sendChatDraft(chat.id,"Cedar message") { it() }
        store.saveChatAnswer(chat.id,"Cedar reply") { it() }
        repeat(15) {
            store.chatDraft(chat.id,"Find page $it") { it() }
            store.sendChatDraft(chat.id,"Find page $it") { it() }
            store.saveChatAnswer(chat.id,"Page reply $it") { it() }
        }
        store.chatDraft(chat.id,"Cedar draft") { it() }
        store.changeMemory(store.memorySnapshot(),MemoryChange.Switch(true)) { it() }
        val preference = Proposal("work_block","45 minutes",MemorySource.Manual,MemoryScope.Chat(chat.id))
        store.changeMemory(store.memorySnapshot(),MemoryChange.Save(preference,Category.PREFERENCES,
            Approval.SAVE_IN_THIS_CHAT,null)) { it() }
        val writer = PlanSource.message(WriterRef(chat.id,first),"Cedar message")
        check(store.readPlanning(signal) { it.preference(writer) }?.minutes==45)
        fun read() = store.readOrganization(Source.Entry(entry,1),OutputMode.GROUP)
        fun change(c: Change) = store.changeOrganization(read(),c) { it() }
        val cards = ReviewPlan.excerpts(read().input)
        change(Change.Stage(cards,cards.size))
        change(Change.Decide(setOf(1),Choice.SKIP))
        change(Change.Decide(setOf(2),Choice.KEEP))
        change(Change.Accept)
        val habit = Habit("Cedar practice",HabitGoal.BUILD)
        val rule = Routine("Cedar workshop",day,steps="Plane wood\nUse 100%_finish")
        val task = PlanItem(day,"Build frame","Cedar stock",task=true)
        store.updateCalendar({ db ->
            db.save(task)
            db.saveHabit(habit)
            db.tap(habit.actions.first().id,day)
            db.saveRoutine(rule)
            db.save(rule.session(day,false))
            db.setTimer(SessionTimer("trial-clock","Cedar timer",day,null,null,null,60000,-1,1000),true)
        }) { it() }
        store.newChat()
        val other = store.chatPage().id
        store.chatDraft(other,"Other draft") { it() }
        fun search(needle: String): List<SearchHit> {
            val stamp = store.beginSearch(signal)
            val text = SearchText(needle)
            return buildList {
                for (source in SearchSource.entries) {
                    var before: Long? = null
                    do {
                        val page = store.search(stamp,signal) { it.batch(text,source,before,3) }
                        addAll(page.hits)
                        before=page.before
                    } while (before != null)
                }
            }.also { check(it.distinctBy { hit -> hit.key }.size==it.size) }
        }
        val tap=store.calendarWeek(day,signal).events.single()
        val row=store.climb(signal){read(ClimbTarget(habit.id,habit.goal,tap.id))}
        store.updateCalendar({it.climb.saveNote(row,"Cedar reflection",false)}){it()}
        val hits = search("cEDar")
        val sources = hits.map { it.source }.toSet()
        check(sources == SearchSource.entries.toSet()-SearchSource.MEMORY)
        check(search("ÉTUDE").any { it.source==SearchSource.ENTRY })
        check(search("Cedar 🌲").single { it.source==SearchSource.CARD }.label.contains("Passage 2"))
        check(search("do not search my payload").isEmpty())
        check(search("100%_finish").size==2 && search("100%Xfinish").isEmpty())
        check(search("45 MINUTES").single().source==SearchSource.MEMORY)
        check(search("2025-01-14").count { it.source==SearchSource.PLAN }==2)
        check(search("Find page").count { it.source==SearchSource.MESSAGE }==15)
        check(store.chatPage().id==other && store.chatPage().draft=="Other draft")
        check(!store.entry(entry)!!.recall)
        val hit = hits.single { it.source==SearchSource.MESSAGE && it.label=="You" }
        val opened = store.openChatHit(hit) { it() }
        check(opened.id==chat.id && first in opened.sequences && opened.page==2 && opened.draft=="Cedar draft")
        rejects { store.openChatHit(hit) { it() } }
        val stamp = store.beginSearch(signal)
        val canceled = CancellationSignal().also { it.cancel() }
        rejects { store.search(stamp,canceled) { it.batch(SearchText("x"),SearchSource.ENTRY,null,3) } }
        store.chatDraft(chat.id,"My work block is 30 minutes.") { it() }
        store.sendChatDraft(chat.id,"My work block is 30 minutes.") { it() }
        check(store.readPlanning(signal) { it.preference(writer) }?.minutes==30)
        store.changeMemory(store.memorySnapshot(),MemoryChange.Switch(false)) { it() }
        check(store.readPlanning(signal) { it.preference(writer) }==null)
        rejects { store.search(stamp,signal) { it.read(hit) } }
    }

    @Test fun searchAtScale() = withStore("search-scale") { store,key ->
        seedBrowsingJournal(store,key,5000)
        val signal = CancellationSignal()
        val snapshot = store.beginSearch(signal)
        fun find(query: String, source: SearchSource): List<SearchHit> {
            val text = SearchText(query)
            var before: Long? = null
            return buildList {
                do {
                    val page = store.search(snapshot,signal) { it.batch(text,source,before,32) }
                    addAll(page.hits)
                    before = page.before
                } while (before != null)
            }
        }
        val cold = SystemClock.elapsedRealtimeNanos()
        val hit = find("Cinnabar sentinel",SearchSource.ENTRY).single()
        metric("vault_find_cold_us",micros(cold))
        check(hit.snippet.contains("Cinnabar sentinel"))
        val start = SystemClock.elapsedRealtimeNanos()
        check(SearchSource.entries.all { find("unmatched workshop phrase",it).isEmpty() })
        metric("vault_find_absent_us",micros(start))
        val numeric = SystemClock.elapsedRealtimeNanos()
        check(find("Field observation 4999",SearchSource.ENTRY).size==1)
        metric("vault_find_with_digits_us",micros(numeric))
        check(find("première étape",SearchSource.ENTRY).single().snippet.contains("Première ÉTAPE"))
        check(find("100%_ready",SearchSource.ENTRY).size==1)
        val common = SystemClock.elapsedRealtimeNanos()
        val first = store.search(snapshot,signal) { it.batch(SearchText("observation"),SearchSource.ENTRY,null,32) }
        metric("vault_first_page_us",micros(common))
        check(first.hits.size==32 && first.before!=null)
        val next = store.search(snapshot,signal) { it.batch(SearchText("observation"),SearchSource.ENTRY,first.before,32) }
        check((first.hits+next.hits).distinctBy { it.key }.size==64)
    }

    @Test fun fieldVoiceAndTimer() = withStore("field") { store,key ->
        val day=LocalDate.of(2026,6,21)
        val signal=CancellationSignal()
        val place=SolarPlace(40.7128,-74.006,"America/New_York")
        val rule=Routine("Cedar",first=day,sun=SunRule(SunEvent.RISE,30))
        val task=PlanItem(day,"Fictional outcome",task=true)
        val activity=PlanItem(day,"Practice",linkedTask=task.taskRef(),routineId=rule.id)
        fun week()=store.calendarWeek(day,signal)
        fun write(op: (Connections)->Unit) = store.updateCalendar(op){it()}
        write { it.savePlace(place);it.saveRoutine(rule);it.save(task);it.save(activity) }
        write { it.prioritize(task.copy(revision=1),true) }
        val timer=SessionTimer("field","Practice",day,rule.id,task.taskRef(),activity.id,0,200,1000,boot=2)
        write { it.setTimer(timer,true) }
        store.close()
        store.open(key)
        check(week().place==place && week().routines.single().sun==rule.sun)
        check(week().priorities==setOf(task.id))
        val restored=checkNotNull(store.currentTimer())
        check(restored.boot==2 && restored.started==1000L)
        val paused=restored.pause(60200,61000)
        check(paused.elapsed(96000,96800)==60000L)
        write { it.setTimer(paused,false) }
        val done=week().items.single { it.id==activity.id }.copy(done=true,minutes=2)
        val choice=SessionChoice(timer=paused.id)
        write { it.save(done,choice) }
        check(runCatching { write { it.save(done,choice) } }.isFailure)
        check(store.currentTimer()==null && week().score(rule).minutes==2)
        check(!store.agenda(day,signal).tasks.single().done)
        store.saveDraft("Independent draft")
        val audio=ByteArray(1100000) { (it%13).toByte() }
        check(runCatching {store.writeVoice("Cancelled",audio) {}}.isFailure)
        check(store.entries().isEmpty())
        check(runCatching {store.writeVoice("Invalid",byteArrayOf(1)) { it() }}.isFailure)
        store.writeVoice("Fictional transcript",audio) { it() }
        store.close()
        store.open(key)
        check(store.readDraft()=="Independent draft")
        val entry=store.entries().single()
        check(!entry.recall && entry.body=="Fictional transcript")
        val ref=checkNotNull(store.voiceId(entry.id))
        check(store.attachment(ref).contentEquals(audio))
        store.deleteEntry(entry.id)
        check(store.voiceId(entry.id)==null && runCatching { store.attachment(ref) }.isFailure)
        check(store.readDraft()=="Independent draft")
    }

    @Test fun connectedPlanner() = withStore("connections") { store, key ->
        val day = LocalDate.of(2024,4,6)
        fun week(date: LocalDate = day) = store.calendarWeek(date,CancellationSignal())
        fun change(f: (Connections) -> Unit) = store.updateCalendar(f) { it() }
        fun agenda() = store.agenda(day,CancellationSignal())
        val task = PlanItem(day,"Finish enclosure",task=true)
        val habit = Habit("Print prep",HabitGoal.BUILD)
        val button = habit.actions.first()
        val rule = Routine("Prototype",day,task=task.taskRef(),action=button.id,steps="Check bed\nTest fit")
        change { c ->
            c.save(task)
            c.saveHabit(habit)
            c.saveRoutine(rule)
            c.tap(button.id,day)
        }
        val tap = week().events.single()
        val plan = rule.session(day,false).copy(start=1320,end=45)
        change { it.save(plan) }
        check(agenda().totals[task.id] == ActivityTotals(planned=1))
        val log = agenda().activities.single().copy(done=true,minutes=45,checked=1,cue="Try the lid")
        val timer = SessionTimer(calendarId(),rule.title,day,rule.id,task.taskRef(),plan.id,2700000,-1,1000)
        change { it.setTimer(timer,true) }
        val choice = SessionChoice(existingTap=tap.id,timer=timer.id)
        rejects { store.updateCalendar({ it.save(log,choice) }) { error("vault locked") } }
        check(week().timer==timer && week().events.single().activity==null && !agenda().activities.single().done)
        store.close()
        store.open(key)
        check(week().timer==timer)
        change { it.save(log,choice) }
        check(week().timer==null && week().events.single().activity==log.id)
        check(week().score(rule)==RoutineScore(1,3,45,1,0,0))
        check(week().cues[rule.id]=="Try the lid")
        rejects { change { it.save(log.copy(id="duplicate",revision=0),SessionChoice(existingTap=tap.id)) } }
        check(agenda().totals[task.id]==ActivityTotals(1,45))
        val correction = agenda().activities.single().copy(minutes=35)
        change { it.save(correction) }
        val next = day.plusDays(1)
        change { it.tap(button.id,next) }
        val afterMidnight = week(next).events.single()
        change { it.link(afterMidnight,log.id) }
        check(week(next).previousOvernight.single().id==log.id && week().linkedTaps(log.id).size==2)
        val originalRule = week().routines.single()
        change { it.saveRoutine(originalRule.copy(target=5)) }
        check(week().score(week().routines.single()).goal==3)
        check(week(LocalDate.now()).score(week().routines.single()).goal==5)
        val updated = week().habits.single()
        change { it.saveHabit(updated.copy(actions=updated.actions.reversed())) }
        check(week().routines.single().action==button.id)
        val current = week().habits.single()
        change { it.saveHabit(current.copy(actions=current.actions.map {
            if(it.id==button.id)HabitAction("Another action") else it
        })) }
        check(week().events.single().label==button.label && week().routines.single().action==null)
        val finish = agenda().tasks.single().copy(done=true)
        change { it.save(finish) }
        check(week().routines.single().paused && agenda().totals[task.id]==ActivityTotals(1,35))
        store.saveDraft("Unfinished private draft")
        store.writeReflection("My week","I made a trial part.") { it() }
        store.close()
        store.open(key)
        check(store.readDraft()=="Unfinished private draft")
        check(store.entries().single().let { !it.recall && it.title=="My week" && it.body=="I made a trial part." })
        check(week().score(rule).minutes==35 && week(next).events.single().activity==log.id)
        val archive = java.io.ByteArrayOutputStream()
        val secret = VaultArchive.newSecret()
        try {
            store.backup(archive,secret)
            check(!archive.toByteArray().toString(Charsets.ISO_8859_1).contains("Try the lid"))
            val saved = agenda().activities.single()
            change { it.save(saved,delete=true) }
            check(week().events.single().activity==null && week(next).events.single().activity==null)
            check(agenda().totals.isEmpty() && week().score(rule).sessions==0)
            store.restore(archive.toByteArray().inputStream(),secret,DeviceKeyring()::wrapNew)
            check(agenda().totals[task.id]==ActivityTotals(1,35) && week().linkedTaps(log.id).size==2)
            check(week().score(rule).minutes==35 && week().routines.single().paused)
            check(!store.entries().single().recall && store.readDraft()=="Unfinished private draft")
        } finally { secret.fill(0) }
        rejects { store.calendarWeek(day,CancellationSignal().apply { cancel() }) }
    }

    @Test fun overnightAndScheduleEdits() = withStore("overnight") { store, key ->
        fun week(day: LocalDate) = store.calendarWeek(day,CancellationSignal())
        fun change(f: (Connections) -> Unit) = store.updateCalendar(f) { it() }
        val saturday = LocalDate.of(2024,4,6)
        val sunday = saturday.plusDays(1)
        val habit = Habit("Workshop")
        val button = habit.actions.first()
        val rule = Routine("Practice",saturday,action=button.id)
        change { c ->
            c.saveHabit(habit)
            c.saveRoutine(rule)
            c.tap(button.id,sunday)
        }
        val log = rule.session(saturday).copy(start=1200,end=480,minutes=90)
        val tap = week(sunday).events.single()
        val choice = suggestedTap(week(saturday).availableTaps(log),rule.action,null,false)
        check(choice == SessionChoice(existingTap=tap.id))
        rejects { change { it.save(log.copy(end=1320),choice) } }
        check(week(saturday).items.isEmpty() && week(sunday).events.single() == tap)
        change { it.save(log,choice) }
        store.close()
        store.open(key)
        val prior = week(saturday)
        check(prior.events.isEmpty() && prior.score(rule).minutes == 90)
        check(prior.linkedTaps(log.id).single().id == tap.id)
        check(week(sunday).events.single() == tap.copy(activity=log.id))
        check(week(sunday).score(rule).minutes == 0)
        change { it.save(prior.items.single().copy(end=1320)) }
        check(week(sunday).events.single() == tap && week(saturday).linkedTaps(log.id).isEmpty())

        val today = LocalDate.now()
        val lastWeek = today.minusWeeks(1)
        val fixed = Routine("Fixed days",lastWeek,mask=today.dayOfWeek.flag())
        change { c ->
            c.saveRoutine(fixed)
            c.skip(fixed,lastWeek,true)
            c.skip(fixed,today,true)
        }
        fun edit(mask: Int) {
            val updated = checkNotNull(week(today).routine(fixed.id)).copy(mask=mask)
            change { it.saveRoutine(updated) }
        }
        edit(0)
        check(!week(today).skipped(fixed,today) && week(lastWeek).skipped(fixed,lastWeek))
        edit(fixed.mask)
        check(!week(today).skipped(fixed,today))
        change { it.skip(fixed,today,true) }
        edit(today.plusDays(1).dayOfWeek.flag())
        store.close()
        store.open(key)
        check((fixed.id to today) !in week(today).skipped && week(lastWeek).skipped(fixed,lastWeek))
    }

    @Test fun largeEncryptedJournal() = withStore("scale") { store, key ->
        seedBrowsingJournal(store, key, 5000)
        store.close()

        val pssBefore = Debug.getPss()
        val opened = SystemClock.elapsedRealtimeNanos()
        store.open(key)
        val (total, first) = store.query { it.count(all) to it.page(all, 0) }
        metric("open_count_first_page_us", micros(opened))
        metric("sampled_pss_before_kib", pssBefore)
        metric("sampled_pss_after_first_page_kib", Debug.getPss())
        check(total == 5000 && first.size == 32)
        check(first.first().id == browseFixtureId(4996) && first.all { it.preview.codePointCount(0, it.preview.length) <= 160 })
        check(store.entry(browseFixtureId(31))!!.body.length > 48000 && store.entry(browseFixtureId(31))!!.outline!!.accepted)

        check(store.query { it.writingBounds(all) } == (fixtureDate(0) to fixtureDate(4999)))
        val oldMonth = YearMonth.of(2018, 2)
        val jumpTime = SystemClock.elapsedRealtimeNanos()
        val (offset, jumped) = store.query { b ->
            val index = b.monthRank(all, oldMonth)
            index to b.page(all, index)
        }
        metric("distant_month_and_page_us", micros(jumpTime))
        check(offset > 4800 && YearMonth.from(Instant.ofEpochMilli(jumped.first().date).atZone(utc)) == oldMonth)
        check(store.query { it.summary(browseFixtureId(42)) }?.title == "Winter trail notebook")
        check(store.entryExists(browseFixtureId(42)) && !store.entryExists("absent-fixture"))

        val sortKeys = (0 until 5000).map { i -> JournalIndex.titleOrder(fixtureTitle(i)) }
        val knownSections = listOf(28,4,0,0,26,27,27,27,28,8,27,27,0)
        for (i in knownSections.indices) check(sortKeys[i].section == knownSections[i])
        check(sortKeys[1].key == "elan" && sortKeys[2] == sortKeys[3] && sortKeys[12].key == "angstrom")
        val titleOrder = compareBy<Int> { sortKeys[it].section }.thenComparator { a, b ->
            compareCodePoints(sortKeys[a].key, sortKeys[b].key)
        }.thenBy { it }
        val chronology = compareByDescending<Int> { fixtureDate(it) }.thenBy { it }

        for (sort in JournalSort.entries) for (stars in listOf(false,true)) for (shared in listOf(false,true)) {
            val q = all.copy(sort = sort, milestones = stars, shared = shared)
            val expected = (0 until 5000).filter { (!stars || hasStar(it)) && (!shared || future(it) || granted(it)) }
                .sortedWith(if (sort == JournalSort.DATE) chronology else titleOrder)
            store.query { b ->
                check(b.count(q) == expected.size)
                check(b.sections(q) == expected.groupingBy { sortKeys[it].section }.eachCount())
                val searched = q.copy(search="field observation")
                check(b.count(searched) == expected.size)
                val middle = expected.size / 2
                check(b.page(searched,middle,8).map { it.id } == expected.drop(middle).take(8).map(::browseFixtureId))
                for (start in listOf(0, expected.size / 2, (expected.size - 16).coerceAtLeast(0))) {
                    val rows = b.page(q, start, 16)
                    check(rows.map { it.id } == expected.drop(start).take(16).map(::browseFixtureId))
                    check(b.rank(q, rows.first()) == start)
                }
                val months = b.months(q, 2018)
                val expectedMonths = expected.groupBy { YearMonth.from(fixtureDate(it)) }
                for ((month, stats) in months) {
                    check(stats.entries == expectedMonths[month].orEmpty().size)
                    check(stats.milestones == expected.count { hasStar(it) && YearMonth.from(starDay(it)) == month })
                }
                check(months.values.sumOf { it.entries } == expected.count { fixtureDate(it).year == 2018 })
            }
        }
        store.query { b ->
            check(b.bounds(all) == (baseDate to LocalDate.of(2024,11,4)))
            val days = b.days(all, YearMonth.from(baseDate))
            check(days[baseDate] == DateCounts(4,0))
            val starOnly = baseDate.plusDays(1)
            check(days[starOnly] == DateCounts(0,1))
            check(b.page(all.copy(day=starOnly), 0).single().id == browseFixtureId(0))
            val empty = baseDate.plusDays(3)
            check(empty !in days && b.count(all.copy(day=empty)) == 0)
            check(b.neighbor(all, empty, false) == empty.minusDays(1) && b.neighbor(all, empty, true) == empty.plusDays(1))
            val sameDate = b.page(all.copy(day=fixtureDate(37)), 0)
            check(sameDate.size == 4 && sameDate.count { it.id == browseFixtureId(37) && it.starTitle != null } == 1)
            check(b.count(all.copy(search="100%_ready")) == 1 && b.page(all.copy(search="иней"),0).single().id == browseFixtureId(41))
            check(b.page(all.copy(search="étape"), 0).single().id == browseFixtureId(0))
            check(b.page(all.copy(search="trail milestone 0042", milestones=true), 0).single().id == browseFixtureId(42))
            check(b.page(all.copy(search="cinnabar", shared=true),0).single().id == browseFixtureId(4000))
            check(b.count(all.copy(search="100%_ready", shared=true)) == 0)
            rejects { b.page(all, 0, 97) }
            rejects { b.page(all, -1) }
            rejects { b.page(all.copy(search="🌙".repeat(1025)), 0) }
        }

        val chat = store.chatPage().id
        val recallTime = SystemClock.elapsedRealtimeNanos()
        val found = store.readJournal { it.recall(chat, "cinnabar") }
        metric("recall_among_625_authorized_us", micros(recallTime))
        check(found.single().id == browseFixtureId(4000))
        cancelActiveRecall(store, chat)
        store.journalWrite { it.policy(browseFixtureId(4000), false) }
        check(store.readJournal { it.recall(chat,"cinnabar") }.isEmpty())
        check(store.query { it.count(all.copy(search="cinnabar",shared=true)) } == 0)
        check(store.query { it.count(all.copy(search="cinnabar")) } == 1)

        val old = checkNotNull(store.entry(browseFixtureId(42)))
        store.saveDraft(NoteDraft(old.id, "Off-page revision", old.title).encode())
        store.close()
        store.open(key)
        val draft = NoteDraft.decode(store.readDraft())
        check(draft.id == old.id && store.entry(draft.id!!)!!.body != draft.body)
        check(store.commitEntry(draft.id, draft.body, draft.title) == old.id)
        check(store.entry(old.id)!!.date == old.date && store.query { it.count(all) } == total)

        val anchor = store.query { it.page(all, 2199, 1).single() }
        val next = store.query { it.page(all, 2200, 1).single() }
        store.commitEntry(null, "A normal save above 256.", "New words")
        check(store.query { it.page(all,it.rank(all,anchor),1).single().id } == anchor.id)
        store.deleteEntry(anchor.id)
        check(store.query { it.page(all,it.rank(all,anchor),1).single().id } == next.id)
        store.saveChatAnswer(chat,"A second normal save from Discuss.") { it() }
        store.saveAnswerAsEntry(chat,store.chatPage().messages.last())
        check(store.query { it.count(all) } == total + 1)
        check(store.query { it.count(all.copy(search="second normal save from Discuss")) } == 1)
    }

    private fun cancelActiveRecall(store: VaultStore, chat: String) {
        val signal = CancellationSignal()
        val worker = Executors.newSingleThreadExecutor()
        val thread = AtomicReference<Thread>()
        val entered = CountDownLatch(1)
        try {
            val outcome = worker.submit<Boolean> {
                try {
                    store.readJournal(signal) { journal ->
                        thread.set(Thread.currentThread())
                        entered.countDown()
                        // Repeat real authorized queries if the first finishes before the observing thread runs.
                        while (!signal.isCanceled) journal.recall(chat, "field garden path after rain")
                        signal.throwIfCanceled()
                    }
                    false
                } catch (_: OperationCanceledException) { true }
            }
            check(entered.await(5, TimeUnit.SECONDS))
            val end = SystemClock.elapsedRealtime() + 5000
            var observed = false
            while (!observed && SystemClock.elapsedRealtime() < end) {
                observed = thread.get().stackTrace.any { it.className == JournalData::class.java.name && it.methodName == "recall" }
                if (!observed) Thread.yield()
            }
            check(observed) { "Live recall was not observed" }
            val start = SystemClock.elapsedRealtimeNanos()
            signal.cancel()
            check(outcome.get(5, TimeUnit.SECONDS))
            metric("active_recall_stop_us", micros(start))
        } finally { signal.cancel(); worker.shutdownNow() }
    }

    // UTF-8 BINARY ordering compares Unicode scalar values lexically, including supplementary characters.
    private fun compareCodePoints(left: String, right: String): Int {
        var a = 0
        var b = 0
        while (a < left.length && b < right.length) {
            val x = left.codePointAt(a)
            val y = right.codePointAt(b)
            if (x != y) return x.compareTo(y)
            a += Character.charCount(x)
            b += Character.charCount(y)
        }
        return (left.length - a).compareTo(right.length - b)
    }
    @Test fun largeJournalRecovery() = withStore("recovery-source") { source, key ->
        seedBrowsingJournal(source, key, 5000)
        val ring = DeviceKeyring()
        val secret = VaultArchive.newSecret()
        val temp = File(disposableContext.noBackupFilesDir, "browse-transfer-" + UUID.randomUUID()).apply { mkdir() }
        val archive = File(temp, "valid")
        try {
            val id = browseFixtureId(42)
            val old = checkNotNull(source.entry(id))
            val draft = NoteDraft(id, "Continuing an old winter trail note.", old.title)
            val chat = source.chatPage().id
            source.saveDraft(draft.encode())
            source.journalWrite { it.grant(chat, id); it.preferences(JournalPrefs("Dark","Quiet",false,true)) }
            val refs = source.readJournal { it.recall(chat, "garden") }
            check(refs.single().id == id)
            source.saveChatAnswer(chat, "The trail was clear.", refs) { it() }
            val plan = PlanItem(LocalDate.of(2029, 5, 2), "Private bouldering practice", task = true, done = true)
            source.writePlan(plan, false) { it() }
            archive.outputStream().use { source.backup(it, secret) }
            source.close()
            val data = databaseFile(source)
            val broken = File(temp, "corrupted")
            archive.copyTo(broken)
            RandomAccessFile(broken, "rw").use {
                it.seek(it.length() - 1); val original = it.read()
                it.seek(it.length() - 1); it.write(original xor 0x01)
            }
            val disagreeing = File(temp, "reindexed")
            val changed = data.copyTo(File(temp, "changed.cipher"))
            val flags = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            SQLiteDatabase.openDatabase(changed.path,key,null,flags,null,null).use {
                it.execSQL("UPDATE journal_order SET sort_key=? WHERE entry=?", arrayOf("wrong index key", id))
            }
            disagreeing.outputStream().use { VaultArchive.write(it, secret, key, changed) }
            for (file in listOf(archive, data)) {
                val ciphertext = file.readBytes().toString(Charsets.ISO_8859_1)
                check(!ciphertext.contains("Continuing an old winter trail note.") &&
                    !ciphertext.contains("Winter trail notebook") && !ciphertext.contains("winter trail notebook") &&
                    !ciphertext.contains(plan.title) && !ciphertext.contains("browse-fixture-0042"))
            }

            withStore("recovery-target") { target, _ ->
                val existing = target.commitEntry(null, "Still present after failure", "Target")
                val wrapper = target.wrappedKey()
                val wrong = VaultArchive.newSecret()
                try { rejects { archive.inputStream().use { target.restore(it, wrong, ring::wrapNew) } } }
                finally { wrong.fill(0) }
                fun preserved() {
                    check(target.wrappedKey().contentEquals(wrapper) && target.entry(existing)?.title == "Target")
                    check(target.query { it.count(all) } == 1)
                }
                preserved()
                for (file in listOf(broken, disagreeing)) {
                    rejects { file.inputStream().use { target.restore(it, secret, ring::wrapNew) } }
                    preserved()
                }
                var staged: ByteArray? = null
                try {
                    rejects {
                        archive.inputStream().use { input ->
                            target.restore(input, secret, { master -> ring.wrapNew(master).also { staged = it } }) { /* interrupted before promotion */ }
                        }
                    }
                } finally { staged?.let(ring::retire) }
                preserved()

                // Retire only this disposable source's alias after retaining an intact archive.
                ring.retire(source.wrappedKey())
                key.fill(0)
                rejects { ring.unwrap(source.wrappedKey()) }
                val started = SystemClock.elapsedRealtimeNanos()
                archive.inputStream().use { target.restore(it, secret, ring::wrapNew) }
                metric("validate_restore_5000_us", micros(started))
                check(target.query { it.count(all) } == 5000 && target.entry(existing) == null)
                check(NoteDraft.decode(target.readDraft()) == draft)
                check(target.entry(id)?.body == old.body && target.entry(id)?.star == old.star)
                check(target.entry(browseFixtureId(2347))!!.outline?.accepted == true)
                check(target.readJournal { it.preferences() } == JournalPrefs("Dark","Quiet",false,true))
                check(target.agenda(plan.day, CancellationSignal()).items.single() == plan.copy(revision = 1))
                check(target.chatPage().messages.last().sources == listOf(id) && target.chatPage().scope == id)
                check(!target.wrappedKey().contentEquals(wrapper))
                target.close()
                val fresh = ring.unwrap(target.wrappedKey())
                try { target.open(fresh) } finally { fresh.fill(0) }
                check(target.query { it.page(all.copy(search = "иней"),0).single().id } == browseFixtureId(41))
            }
        } finally { secret.fill(0); temp.deleteRecursively() }
    }

    @Test fun cancellationAndIndexes() = withStore("dates") { store, key ->
        seedBrowsingJournal(store, key, 160)
        val times = listOf(
            "2020-01-01T00:10:00Z",
            "2024-03-10T04:59:59.999Z", "2024-03-10T05:00:00Z",
            "2024-03-11T03:59:59.999Z", "2024-03-11T04:00:00Z",
            "2024-11-03T05:30:00Z", "2024-11-03T06:30:00Z", "2024-11-04T05:00:00Z"
        )
        fixtureDb(store, key) { db ->
            db.beginTransaction()
            try {
                for ((i, value) in times.withIndex()) {
                    val id = "date-boundary-$i"
                    val stamp = Instant.parse(value).toEpochMilli()
                    db.execSQL("INSERT INTO entries VALUES(?,?,?)", arrayOf<Any>(id,"Boundary case",stamp))
                    db.execSQL("INSERT INTO journal VALUES(?,?,?,1,0)", arrayOf<Any>(id,"Date edge",stamp))
                    JournalIndex.writeEntry(db,id,"Date edge","Boundary case")
                }
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
            val select = """SELECT j.entry,j.title,substr(e.body,1,160),j.created,s.title,s.day,o.section,o.sort_key
                FROM journal j JOIN journal_order o ON o.entry=j.entry LEFT JOIN stars s ON s.entry=j.entry
                JOIN entries e ON e.id=j.entry """
            for ((order, index) in listOf("j.created DESC,j.entry" to "journal_created",
                    "o.section,o.sort_key,o.entry" to "journal_alphabet")) {
                val plan = db.rawQuery("EXPLAIN QUERY PLAN $select ORDER BY $order LIMIT 32 OFFSET 128", emptyArray<String>()).use { c ->
                    buildList { while(c.moveToNext()) add(c.getString(3)) }
                }
                check(plan.any { index in it } && plan.none { "TEMP B-TREE FOR ORDER BY" in it })
            }
        }
        val ny = ZoneId.of("America/New_York")
        val q = all.copy(search="Boundary case", zone=ny)
        val starts = LocalDate.of(2024,3,10)
        val falls = LocalDate.of(2024,11,3)
        store.query { b ->
            check(b.page(q.copy(day=starts),0).map { it.id }.toSet() == setOf("date-boundary-2","date-boundary-3"))
            check(b.days(q,YearMonth.from(starts))[starts] == DateCounts(2,0))
            check(b.days(q,YearMonth.from(falls))[falls] == DateCounts(2,0))
            check(b.page(q.copy(day=falls),0).map { it.id }.toSet() == setOf("date-boundary-5","date-boundary-6"))
            check(b.neighbor(q, falls, true) == falls.plusDays(1))
        }
        val original = TimeZone.getDefault()
        try {
            fun defaultDay(day: LocalDate) = store.query { it.page(BrowseQuery(search="Boundary case",day=day),0) }
            val first = LocalDate.of(2020,1,1)
            TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
            val row = defaultDay(first).single()
            TimeZone.setDefault(TimeZone.getTimeZone(ny))
            check(defaultDay(first).isEmpty() && defaultDay(first.minusDays(1)).single() == row)
        } finally { TimeZone.setDefault(original) }

        store.close()
        fixtureDb(store,key) { db ->
            db.execSQL("UPDATE journal_index_format SET format='1/1/1.0/1.0'")
            // An older valid format can derive a different ordering key for the same title.
            db.execSQL("UPDATE journal_order SET sort_key='previous ordering' WHERE entry=?", arrayOf(browseFixtureId(42)))
        }
        store.open(key)
        check(store.query { it.summary(browseFixtureId(42))?.sortKey } == "winter trail notebook")

        store.close()
        fixtureDb(store, key) { db ->
            dropPlanningSchema(db)
            db.execSQL("DROP TABLE scroll_feedback")
            db.execSQL("DROP TABLE journal_index_format")
            db.version = 6
        }
        store.open(key)
        check(store.query { it.summary(browseFixtureId(42))?.sortKey } == "winter trail notebook")
        fixtureDb(store, key) { check(it.version == 16) }

        val signal = CancellationSignal().apply { cancel() }
        rejects { store.browse(signal) { it.page(all,0) } }
        rejects { store.readJournal(signal) { it.recall(store.chatPage().id,"garden") } }
        val worker = Executors.newSingleThreadExecutor()
        val ready = CountDownLatch(1)
        val proceed = CountDownLatch(1)
        try {
            val delayed = worker.submit<Boolean> {
                try {
                    store.browse(CancellationSignal()) {
                        val initial = it.page(all,0)
                        ready.countDown()
                        check(proceed.await(5,TimeUnit.SECONDS))
                        initial // even a completely read page may not escape the session after lock
                    }
                    false
                } catch (_: OperationCanceledException) { true }
            }
            check(ready.await(5,TimeUnit.SECONDS))
            store.cancelPendingIO()
            proceed.countDown()
            check(delayed.get(5,TimeUnit.SECONDS))
            store.close()
            rejects { store.query { it.page(all,0) } }
            store.open(key)
            check(store.entry(browseFixtureId(42))?.title == "Winter trail notebook")
        } finally { proceed.countDown(); worker.shutdownNow() }
    }

    @Test fun capacityPreservesDraft() = withStore("capacity") { store, key ->
        fixtureDb(store, key) { db ->
            db.beginTransaction()
            try {
                db.execSQL("""WITH RECURSIVE nums(n) AS (VALUES(1) UNION ALL SELECT n+1 FROM nums WHERE n<?)
                    INSERT INTO entries SELECT printf('capacity-%05d',n),'Capacity fixture',1700000000000 FROM nums""",
                    arrayOf(VaultStore.MAX_ENTRIES - 1))
                db.execSQL("INSERT INTO journal SELECT id,'',modified,1,0 FROM entries")
                db.execSQL("INSERT INTO journal_order(entry,section,sort_key) SELECT entry,28,'' FROM journal")
                db.setTransactionSuccessful()
            } finally { db.endTransaction() }
        }
        store.commitEntry(null,"Last available slot","Capacity")
        val writing = NoteDraft(null,"Uncommitted writing survives a full journal.","Still writing")
        store.saveDraft(writing.encode())
        fun full(action: () -> Unit) {
            try { action() } catch (_: JournalFullException) { return }
            throw AssertionError("Capacity gate was not applied")
        }
        full { store.commitEntry(null,writing.body,writing.title) }
        val chat = store.chatPage().id
        store.saveChatAnswer(chat,"Saved conversation stays readable.") { it() }
        val answer = store.chatPage().messages.last()
        full { store.saveAnswerAsEntry(chat, answer) }
        check(NoteDraft.decode(store.readDraft()) == writing && store.chatPage().messages.last() == answer)
        check(store.query { it.count(all) } == VaultStore.MAX_ENTRIES)
        val secret = VaultArchive.newSecret()
        val malformed = File(disposableContext.noBackupFilesDir, "excess-journal-" + UUID.randomUUID())
        try {
            // Manufacture one excess canonical row only to test authenticated archive rejection.
            fixtureDb(store, key) { db ->
                db.beginTransaction()
                try {
                    db.execSQL("INSERT INTO entries VALUES('excess-entry','Excess',1700000000000)")
                    db.execSQL("INSERT INTO journal VALUES('excess-entry','',1700000000000,1,0)")
                    JournalIndex.writeEntry(db,"excess-entry","","Excess")
                    db.setTransactionSuccessful()
                } finally { db.endTransaction() }
            }
            store.close()
            malformed.outputStream().use { VaultArchive.write(it, secret, key, databaseFile(store)) }
            withStore("capacity-target") { target, _ ->
                val sentinel = target.saveEntry(null,"Existing source")
                rejects { malformed.inputStream().use { target.restore(it,secret,DeviceKeyring()::wrapNew) } }
                check(target.entry(sentinel)?.body == "Existing source" && target.query { it.count(all) } == 1)
            }
        } finally { secret.fill(0); malformed.delete() }
    }
}
