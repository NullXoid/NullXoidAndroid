package com.nullxoid.android.edge.vault

import com.nullxoid.android.edge.memory.*
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.util.UUID

/** SQLCipher integration prototype for a disposable instrumentation vault only.
 * Does not create tables in the shipped schema. No stored approval is reusable. */
internal class DisposableMemoryLedger(
    private val db: SQLiteDatabase,
    private val chat: String,
    private val now: () -> Long,
    private val live: () -> Boolean,
    private val access: (MemorySource) -> SourceAccess,
    private val invalidate: (String) -> Unit
) : MemoryLedger {
    companion object {
        fun install(db: SQLiteDatabase) {
            db.execSQL("""CREATE TABLE memory_fixture(
                id TEXT NOT NULL, rev INTEGER NOT NULL CHECK(rev>0), created INTEGER NOT NULL,
                confirmed INTEGER NOT NULL, topic TEXT NOT NULL, value TEXT NOT NULL,
                scope TEXT NOT NULL, expiry INTEGER, kind TEXT NOT NULL,
                source TEXT NOT NULL, version INTEGER NOT NULL, PRIMARY KEY(id,rev))""")
            db.execSQL("CREATE INDEX memory_fixture_lookup ON memory_fixture(topic,scope)")
        }
    }

    private fun <T> write(block: () -> T): T {
        check(live())
        db.beginTransaction()
        try {
            val result = block()
            check(live())
            db.setTransactionSuccessful()
            return result
        } finally { db.endTransaction() }
    }

    private fun heads(topic: String): List<Revision> {
        check(live())
        return db.rawQuery("""SELECT id,rev,created,confirmed,topic,value,scope,expiry,kind,source,version
            FROM memory_fixture m WHERE topic=? AND scope IN ('',?)
            AND rev=(SELECT max(rev) FROM memory_fixture h WHERE h.id=m.id)""",
            arrayOf(topic, chat)).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val src = when (c.getString(8)) {
                        "manual" -> MemorySource.Manual
                        "journal" -> MemorySource.Journal(c.getString(9), c.getLong(10))
                        "writer" -> MemorySource.Writer(c.getString(9), c.getLong(10))
                        else -> error("Unknown source")
                    }
                    val scope = if (c.getString(6).isEmpty()) MemoryScope.AllChats else MemoryScope.Chat(c.getString(6))
                    val fact = Proposal(c.getString(4), c.getString(5), src, scope, if (c.isNull(7)) null else c.getLong(7))
                    add(Revision(c.getString(0), c.getLong(1), c.getLong(2), c.getLong(3), fact))
                }
            }
        }
    }

    override fun current(topic: String): Revision? =
        MemoryPolicy.select(heads(topic), topic, chat, now(), access).also { check(live()) }

    private fun scope(fact: Proposal) = (fact.scope as? MemoryScope.Chat)?.id.orEmpty()
    private fun origin(source: MemorySource) = when (source) {
        MemorySource.Manual -> Triple("manual", "", 0L)
        is MemorySource.Journal -> Triple("journal", source.entry, source.revision)
        is MemorySource.Writer -> Triple("writer", source.conversation, source.sequence)
    }

    override fun confirm(proposal: Proposal, action: Approval, previous: Revision?): Revision = write {
        check(MemoryPolicy.approved(proposal, action))
        val stamp = now()
        check(MemoryPolicy.eligible(proposal, chat, stamp, access(proposal.origin)))
        val existing = heads(proposal.topic).filter { scope(it.fact) == scope(proposal) }
        val prior = if (previous == null) {
            check(existing.isEmpty())
            null
        } else {
            val head = existing.single()
            check(head.id == previous.id && head.number == previous.number)
            check(MemoryPolicy.eligible(head.fact, chat, stamp, access(head.fact.origin)))
            check(stamp >= head.confirmedAt)
            invalidate(head.id)
            head
        }
        val head = Revision(prior?.id ?: UUID.randomUUID().toString(), (prior?.number ?: 0) + 1,
            prior?.createdAt ?: stamp, stamp, proposal)
        val (kind, source, version) = origin(proposal.origin)
        db.execSQL("INSERT INTO memory_fixture VALUES(?,?,?,?,?,?,?,?,?,?,?)",
            arrayOf<Any?>(head.id, head.number, head.createdAt, stamp, proposal.topic, proposal.value,
                scope(proposal), proposal.expiresAt, kind, source, version))
        check(MemoryPolicy.eligible(proposal, chat, now(), access(proposal.origin)))
        head
    }

    private fun remove(id: String) {
        invalidate(id)
        check(db.delete("memory_fixture", "id=?", arrayOf(id)) > 0)
    }

    override fun forget(expected: Revision) = write {
        val head = heads(expected.fact.topic).single { it.id == expected.id }
        check(head.number == expected.number)
        remove(head.id)
    }

    override fun revoke(source: MemorySource) = write {
        require(source != MemorySource.Manual)
        val (kind, ref, version) = origin(source)
        // A journal edit or revocation invalidates all revisions for that entry.
        val args = if (source is MemorySource.Journal) arrayOf(kind, ref) else arrayOf(kind, ref, version.toString())
        val where = if (args.size == 2) "" else " AND version=?"
        val affected = db.rawQuery("SELECT DISTINCT id FROM memory_fixture WHERE kind=? AND source=?$where", args)
            .use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
        affected.forEach(::remove)
    }
}
