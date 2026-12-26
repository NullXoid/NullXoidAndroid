package com.nullxoid.android.edge.vault

import android.os.CancellationSignal
import com.nullxoid.android.edge.memory.*
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.util.UUID

internal val memorySchema = linkedMapOf(
    "memory_state" to """CREATE TABLE memory_state(singleton INTEGER PRIMARY KEY CHECK(singleton=1),
        enabled INTEGER NOT NULL CHECK(enabled IN (0,1)),generation INTEGER NOT NULL CHECK(generation>=0))""",
    "memories" to """CREATE TABLE memories(id TEXT NOT NULL,rev INTEGER NOT NULL CHECK(rev>0),
        topic TEXT NOT NULL,body TEXT NOT NULL,category TEXT NOT NULL,
        chat TEXT REFERENCES chats(conversation_id),writer INTEGER REFERENCES messages(sequence),
        created INTEGER NOT NULL,confirmed INTEGER NOT NULL,expiry INTEGER,
        PRIMARY KEY(id,rev))""",
    "memory_topics" to "CREATE INDEX memory_topics ON memories(topic,chat)",
    "memory_links" to """CREATE TABLE memory_links(message INTEGER PRIMARY KEY REFERENCES messages(sequence) ON DELETE CASCADE,
        id TEXT NOT NULL,rev INTEGER NOT NULL,FOREIGN KEY(id,rev) REFERENCES memories(id,rev))""",
    "memory_replies" to "CREATE INDEX memory_replies ON memory_links(id,rev)"
)

/** All calls on the vault worker. Mutations share the caller's SQLCipher transaction. */
internal class MemoryData(private val db: SQLiteDatabase, private val now: Long = System.currentTimeMillis()) {
    private fun count(sql: String) = db.compileStatement(sql).use { it.simpleQueryForLong() }
    val enabled get() = count("SELECT enabled FROM memory_state") == 1L
    private val generation get() = count("SELECT generation FROM memory_state")
    private fun advance() = db.execSQL("UPDATE memory_state SET generation=generation+1")

    private fun selected() = db.rawQuery("SELECT conversation_id,number FROM chats WHERE selected=1",
        emptyArray<String>()).use { c -> check(c.moveToFirst()); c.getString(0) to c.getLong(1) }

    private fun read(all: Boolean, signal: CancellationSignal? = null, blockChat: String? = null): List<MemoryItem> {
        val where = if (all) "" else "WHERE m.rev=(SELECT max(h.rev) FROM memories h WHERE h.id=m.id)"
        val filter = if (blockChat == null) "" else " AND m.topic='work_block' AND (m.chat IS NULL OR m.chat=?)"
        val args = if (blockChat == null) emptyArray<String>() else arrayOf(blockChat)
        return db.rawQuery("""SELECT m.id,m.rev,m.topic,m.body,m.category,m.chat,m.writer,m.created,m.confirmed,m.expiry,
            c.number,w.conversation_id,w.role,o.number FROM memories m
            LEFT JOIN chats c ON c.conversation_id=m.chat
            LEFT JOIN messages w ON w.sequence=m.writer
            LEFT JOIN chats o ON o.conversation_id=w.conversation_id
            $where$filter ORDER BY m.rev DESC,m.confirmed DESC,m.id LIMIT 2049""",args,signal).use { c ->
            buildList {
                while(c.moveToNext()) {
                    check(size < 2048)
                    val origin = if (c.isNull(6)) MemorySource.Manual else {
                        check(c.getString(12) == "user" && !c.isNull(13))
                        MemorySource.Writer(c.getString(11), c.getLong(6))
                    }
                    val scope = if (c.isNull(5)) MemoryScope.AllChats else {
                        check(!c.isNull(10))
                        MemoryScope.Chat(c.getString(5))
                    }
                    val fact = Proposal(c.getString(2), c.getString(3), origin, scope,
                        if (c.isNull(9)) null else c.getLong(9))
                    val revision = Revision(c.getString(0), c.getLong(1), c.getLong(7), c.getLong(8), fact)
                    add(MemoryItem(revision, Category.valueOf(c.getString(4)),
                        if (c.isNull(10)) null else c.getLong(10), if (c.isNull(13)) null else c.getLong(13)))
                }
            }
        }
    }

    fun source(ref: WriterRef): String =
        db.rawQuery("SELECT body FROM messages WHERE role='user' AND conversation_id=? AND sequence=?",
            arrayOf(ref.chat,ref.sequence.toString())).use { check(it.moveToFirst()); it.getString(0) }

    fun nextExpiry(): Long? = db.rawQuery("SELECT min(expiry) FROM memories",emptyArray<String>()).use {
        if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
    }

    fun snapshot(ref: WriterRef? = null): MemorySnapshot {
        val (chat,number) = selected()
        check(ref == null || ref.chat == chat)
        return MemorySnapshot(enabled,generation,chat,number,read(true),nextExpiry(),
            if (ref != null && enabled) source(ref) else null)
    }

    private fun invalidate(id: String) {
        db.execSQL("DELETE FROM messages WHERE sequence IN (SELECT message FROM memory_links WHERE id=?)", arrayOf(id))
    }

    private fun remove(id: String) {
        invalidate(id)
        check(db.delete("memories","id=?",arrayOf(id)) > 0)
    }

    private fun matchingIds(where: String, args: Array<String>) =
        db.rawQuery("SELECT DISTINCT id FROM memories m WHERE $where",args).use { c ->
            buildList { while(c.moveToNext()) add(c.getString(0)) }
        }

    fun deleteChat(chat: String) {
        // Remove records derived from this writer and chat-scoped records in the same
        // transaction as chat deletion. Also invalidate their answers in other chats.
        val ids = matchingIds("chat=? OR writer IN (SELECT sequence FROM messages WHERE conversation_id=?)",
            arrayOf(chat,chat))
        ids.forEach(::remove)
        if (ids.isNotEmpty()) advance()
    }

    fun expire(): Boolean {
        if ((nextExpiry() ?: return false) > now) return false
        val args = arrayOf(now.toString())
        matchingIds("expiry<=? AND rev=(SELECT max(h.rev) FROM memories h WHERE h.id=m.id)",args)
            .forEach(::remove)
        // An expired historical revision is no longer visible in the review screen.
        db.delete("memories","expiry<=?",args)
        advance()
        return true
    }

    fun pause() {
        db.execSQL("DELETE FROM messages WHERE sequence IN (SELECT message FROM memory_links)")
        db.execSQL("UPDATE memory_state SET enabled=0")
        advance()
    }

    fun apply(view: MemorySnapshot, change: MemoryChange) {
        val chat = selected().first
        check(view.chat == chat && generation == view.generation)
        when(change) {
            is MemoryChange.Switch -> {
                check(change.enabled != enabled)
                if (!change.enabled) pause() else {
                    db.execSQL("UPDATE memory_state SET enabled=1")
                    advance()
                }
            }
            is MemoryChange.Forget -> {
                val head = read(false).single { it.revision.id == change.expected.id }.revision
                check(head.number == change.expected.number)
                remove(head.id)
                advance()
            }
            is MemoryChange.Save -> {
                check(enabled)
                val fact = change.reviewed
                check(MemoryPolicy.approved(fact, change.action))
                check(fact.topic == MemoryTopics.key(fact.topic))
                check(fact.expiresAt?.let { it > now } != false)
                val items = read(true)
                check(items.size < 2048)
                val heads = items.distinctBy { it.revision.id }.map { it.revision }
                val previous = change.previous?.let { expected ->
                    heads.single { it.id == expected.id }.also {
                        check(it.number == expected.number && it.fact.topic == fact.topic && it.confirmedAt <= now)
                        check(it.fact.origin is MemorySource.Manual && fact.origin is MemorySource.Manual ||
                            it.fact.origin is MemorySource.Writer && fact.origin is MemorySource.Writer &&
                            it.fact.origin.sequence == fact.origin.sequence &&
                            it.fact.origin.conversation == fact.origin.conversation)
                    }
                }
                val scope = fact.scope.key()
                check(scope == null || scope == chat || scope == previous?.fact?.scope?.key() ||
                    scope == (fact.origin as? MemorySource.Writer)?.conversation)
                check(heads.none { it.id != previous?.id && it.fact.topic == fact.topic && it.fact.scope.key() == scope })
                if(previous == null) check(heads.size < 256)
                val writer = when(val from = fact.origin) {
                    MemorySource.Manual -> null
                    is MemorySource.Writer -> {
                        val original = source(WriterRef(from.conversation, from.sequence))
                        if (previous == null) check(from.conversation == chat && original == view.sourceText)
                        from.sequence
                    }
                    is MemorySource.Journal -> error("Journal memory is disabled")
                }
                if (previous != null) invalidate(previous.id)
                db.execSQL("INSERT INTO memories VALUES(?,?,?,?,?,?,?,?,?,?)",arrayOf<Any?>(
                    previous?.id ?: UUID.randomUUID().toString(),(previous?.number ?: 0L)+1,
                    fact.topic,fact.value,change.category.name,scope,writer,previous?.createdAt ?: now,now,fact.expiresAt))
                advance()
            }
        }
    }

    private fun select(chat: String, topic: String, heads: List<Revision>) =
        MemoryPolicy.select(heads,topic,chat,now) { origin ->
            // read() already requires the exact user row and a live conversation.
            // Persisted, explicit all-chat approval is the only cross-chat path.
            if (origin is MemorySource.Journal) SourceAccess.DENIED else SourceAccess.ALL_CHATS
        }

    /** One explicit request, one topic. No assistant text, journal lookup or foreign chat history. */
    fun workBlock(chat: String, signal: CancellationSignal): WorkBlock? {
        if (!enabled || selected().first != chat) return null
        val writers = db.rawQuery("""SELECT sequence,body FROM messages
            WHERE conversation_id=? AND role='user' ORDER BY sequence DESC LIMIT ${VaultStore.CHAT_MAX_MESSAGES}""",
            arrayOf(chat),signal).use { c ->
            buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) }.asReversed()
        }
        val topic = "work_block"
        val index = writers.indexOfLast { MemoryTopics.suggestion(it.second)?.first == topic }
        if (index >= 0) {
            val recent = writers.drop(index)
            val value = MemoryTopics.local(topic,recent.map { it.second }) ?: return null
            // Do not silently use an older value after an unsupported correction.
            val correction = Regex("""(?i)^(?:actually|correction|i meant)[:,]?\s+(.+?)[.!]?$""")
            val changes = recent.drop(1).takeWhile { correction.matches(it.second.trim()) }
            val corrected = changes.lastOrNull()?.let { correction.matchEntire(it.second.trim())!!.groupValues[1] }
            val minutes = WorkBlock.parse(corrected ?: value) ?: return null
            return WorkBlock(minutes,BlockScope.WRITER,generation,"",0,0,null,chat,recent.take(1+changes.size))
        }
        val heads = read(false,signal,chat)
        val winner = select(chat,topic,heads.map { it.revision }) ?: return null
        if (heads.single { it.revision === winner }.category != Category.PREFERENCES) return null
        val minutes = WorkBlock.parse(winner.fact.value) ?: return null
        val scope = if (winner.fact.scope is MemoryScope.Chat) BlockScope.CHAT else BlockScope.GLOBAL
        return WorkBlock(minutes,scope,generation,winner.id,winner.number,winner.confirmedAt,winner.fact.expiresAt,chat)
    }

    fun lookup(chat: String, query: String): Pair<MemoryMatch,MemoryUse>? {
        if (!enabled || selected().first != chat) return null
        val heads = read(false).map { it.revision }.filter {
            it.fact.scope.key() == null || it.fact.scope.key() == chat
        }
        val match = MemoryTopics.match(query,heads.map { it.fact.topic }) ?: return null
        val winner = select(chat,match.topic,heads) ?: return null
        return match to MemoryUse(winner,generation)
    }

    fun link(chat: String, sequence: Long, use: MemoryUse) {
        check(enabled && generation == use.generation && selected().first == chat)
        val expected = use.revision
        val current = checkNotNull(select(chat,expected.fact.topic,read(false).map { it.revision }))
        check(current.id == expected.id && current.number == expected.number)
        db.execSQL("INSERT INTO memory_links VALUES(?,?,?)",arrayOf<Any>(sequence,current.id,current.number))
    }

    fun validate(signal: CancellationSignal) {
        check(count("SELECT count(*) FROM memory_state WHERE singleton=1 AND typeof(generation)='integer' AND generation>=0 AND enabled IN (0,1)")==1L)
        db.rawQuery("""SELECT 1 FROM memories WHERE typeof(id)<>'text' OR length(id)<>36
            OR typeof(rev)<>'integer' OR rev NOT BETWEEN 1 AND 2147483647
            OR typeof(topic)<>'text' OR length(CAST(topic AS BLOB)) NOT BETWEEN 1 AND 64
            OR typeof(body)<>'text' OR length(CAST(body AS BLOB)) NOT BETWEEN 1 AND 1024
            OR typeof(category)<>'text' OR length(CAST(category AS BLOB)) NOT BETWEEN 1 AND 20
            OR typeof(created)<>'integer' OR typeof(confirmed)<>'integer'
            OR (expiry IS NOT NULL AND (typeof(expiry)<>'integer' OR expiry<=confirmed))
            UNION ALL SELECT 1 FROM memory_links l
            LEFT JOIN memories m ON m.id=l.id AND m.rev=l.rev
            LEFT JOIN messages a ON a.sequence=l.message
            WHERE m.id IS NULL OR a.sequence IS NULL OR a.role<>'assistant'
            OR (m.chat IS NOT NULL AND m.chat<>a.conversation_id)
            OR EXISTS(SELECT 1 FROM sources WHERE message=l.message)
            OR l.rev<>(SELECT max(rev) FROM memories h WHERE h.id=l.id)
            LIMIT 1""", emptyArray<String>(),signal).use { check(!it.moveToFirst()) }
        val records = read(true,signal)
        val groups = records.groupBy { it.revision.id }
        check(groups.size <= 256)
        val unique = HashSet<Pair<String,String?>>()
        for (chain in groups.values) {
            val first = chain.first().revision
            check(unique.add(first.fact.topic to first.fact.scope.key()))
            check(MemoryTopics.key(first.fact.topic) == first.fact.topic)
            var last = Long.MAX_VALUE
            for (item in chain) {
                val r = item.revision
                check(r.createdAt == first.createdAt && r.confirmedAt <= last && r.fact.topic == first.fact.topic)
                check((r.fact.origin as? MemorySource.Writer)?.sequence == (first.fact.origin as? MemorySource.Writer)?.sequence)
                last = r.confirmedAt
            }
        }
    }
}
