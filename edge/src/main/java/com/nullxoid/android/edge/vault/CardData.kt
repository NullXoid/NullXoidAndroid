package com.nullxoid.android.edge.vault

import android.os.CancellationSignal
import com.nullxoid.android.edge.memory.MemoryTopics
import com.nullxoid.android.edge.memory.WriterRef
import com.nullxoid.android.edge.organize.OutputMode
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.time.LocalDate

// Schema 15 is additive. A link owns no text and never owns a plan or its source.
internal val cardSchema = linkedMapOf(
    "oled_preference" to "CREATE TABLE oled_preference(slot INTEGER PRIMARY KEY CHECK(slot=1))",
    "plan_origins" to """CREATE TABLE plan_origins(
        plan TEXT PRIMARY KEY NOT NULL REFERENCES plans(id) ON DELETE CASCADE,
        entry TEXT REFERENCES entries(id) ON DELETE CASCADE,
        writer INTEGER REFERENCES messages(sequence) ON DELETE CASCADE,
        thought TEXT, ordinal INTEGER,
        CHECK((entry IS NULL) <> (writer IS NULL)),
        CHECK((thought IS NULL) = (ordinal IS NULL)),
        FOREIGN KEY(thought,ordinal) REFERENCES org_cards(set_id,ordinal) ON DELETE CASCADE)""",
    "plans_by_entry" to "CREATE INDEX plans_by_entry ON plan_origins(entry)",
    "plans_by_writer" to "CREATE INDEX plans_by_writer ON plan_origins(writer)",
    "linked_blocks" to """CREATE TABLE linked_blocks(
        plan TEXT PRIMARY KEY NOT NULL REFERENCES plan_origins(plan) ON DELETE CASCADE,
        memory TEXT NOT NULL, revision INTEGER NOT NULL,
        FOREIGN KEY(memory,revision) REFERENCES memories(id,rev) ON DELETE CASCADE)"""
)

internal sealed interface CardAnchor {
    class Entry(val id: String) : CardAnchor
    class Writer(val ref: WriterRef) : CardAnchor
    class Plan(val id: String) : CardAnchor
}

internal class RelatedThought(val label: String, val body: String, val used: Boolean)
internal class RelatedMemory(val label: String, val value: String, val id: String, val expiry: Long?)
internal class RelatedPlan(val id: String, val day: LocalDate, val label: String, val title: String, val revision: Long)
internal class CardGroup(val title: String, val body: String, val entry: String?,
                         val thoughts: List<RelatedThought>, val memories: List<RelatedMemory>,
                         val plans: List<RelatedPlan>, val more: Boolean)

/** Only called on the vault worker. No inference, text similarity, or grant creation. */
internal class CardData(private val db: SQLiteDatabase, private val signal: CancellationSignal) {
    private fun query(sql: String,vararg args: String)=db.rawQuery(sql,args,signal)

    fun attach(plan: String, source: PlanSource, block: WorkBlock?) {
        db.execSQL("INSERT INTO plan_origins VALUES(?,?,?,?,?)",
            arrayOf<Any?>(plan,source.journalId,source.writer?.sequence,source.setId,source.cardNumber))
        block?.memoryKey?.let { (id,rev) ->
            db.execSQL("INSERT INTO linked_blocks VALUES(?,?,?)",arrayOf<Any>(plan,id,rev))
        }
    }

    fun validate() {
        query("""SELECT 1 FROM plan_origins o LEFT JOIN messages m ON o.writer=m.sequence
            LEFT JOIN org_sets s ON s.id=o.thought
            LEFT JOIN org_cards c ON c.set_id=s.id AND c.ordinal=o.ordinal
            LEFT JOIN org_writers w ON w.set_id=s.id AND w.ordinal=c.writer_ordinal
            WHERE (o.writer IS NOT NULL AND m.role IS NOT 'user') OR
            (o.thought IS NOT NULL AND (s.slot IS NOT 'SAVED' OR c.choice IS NOT 'KEEP'
              OR s.entry IS NOT o.entry OR w.message IS NOT o.writer))
            UNION ALL SELECT 1 FROM linked_blocks b JOIN plan_origins o ON o.plan=b.plan
            JOIN memories r ON r.id=b.memory AND r.rev=b.revision
            LEFT JOIN messages m ON m.sequence=o.writer
            WHERE o.writer IS NULL OR r.topic!='work_block' OR
             (r.chat IS NOT NULL AND r.chat IS NOT m.conversation_id) LIMIT 1""").use {
            check(!it.moveToFirst()) { "Invalid plan connection" }
        }
    }

    fun read(anchor: CardAnchor, showPlans: Boolean): CardGroup {
        val entry: String?
        val writer: Long?
        when(anchor) {
            is CardAnchor.Entry -> { entry=anchor.id; writer=null }
            is CardAnchor.Writer -> { entry=null; writer=anchor.ref.sequence }
            is CardAnchor.Plan -> {
                check(showPlans)
                val key=query("SELECT entry,writer FROM plan_origins WHERE plan=?",anchor.id).use {
                    check(it.moveToFirst())
                    it.getString(0) to if(it.isNull(1)) null else it.getLong(1)
                }
                entry=key.first; writer=key.second
            }
        }
        val (title,body) = if (entry!=null) {
            query("SELECT title,body FROM entries JOIN journal ON entry=id WHERE id=?",entry).use {
                check(it.moveToFirst())
                it.getString(0).ifBlank { "Journal entry" } to it.getString(1)
            }
        } else {
            query("""SELECT c.number,m.body,m.conversation_id FROM messages m JOIN chats c
                ON m.conversation_id=c.conversation_id WHERE m.sequence=? AND m.role='user'""",writer.toString()).use {
                check(it.moveToFirst() && (anchor !is CardAnchor.Writer || it.getString(2)==anchor.ref.chat))
                "Your message · Chat "+it.getLong(0) to it.getString(1)
            }
        }
        val key=entry ?: checkNotNull(writer).toString()
        val where=if(entry!=null) "s.entry=?" else "w.message=?"
        val by=if(entry!=null) "o.entry=?" else "o.writer=?"
        val thoughts=mutableListOf<RelatedThought>()
        val memories=mutableListOf<RelatedMemory>()
        val plans=mutableListOf<RelatedPlan>()
        // Prioritize the saved passage which produced this plan.
        query("""SELECT s.mode,c.wording,c.start16,c.end16,
            EXISTS(SELECT 1 FROM plan_origins o WHERE o.plan=? AND o.thought=s.id AND o.ordinal=c.ordinal) used
            FROM org_sets s JOIN org_cards c ON c.set_id=s.id
            LEFT JOIN org_writers w ON w.set_id=s.id AND w.ordinal=c.writer_ordinal
            WHERE $where AND s.slot='SAVED' AND c.choice='KEEP'
            ORDER BY used DESC,s.created_ms DESC,c.ordinal LIMIT 9""",
            (anchor as? CardAnchor.Plan)?.id.orEmpty(),key).use { c ->
            while(c.moveToNext()) thoughts+=RelatedThought(OutputMode.valueOf(c.getString(0)).title,
                c.getString(1) ?: body.substring(c.getInt(2),c.getInt(3)),c.getInt(4)!=0)
        }
        if(writer!=null && MemoryData(db).enabled) {
            query("""SELECT m.id,m.topic,m.body,m.expiry,ch.number FROM memories m
                LEFT JOIN chats ch ON ch.conversation_id=m.chat
                JOIN messages src ON src.sequence=?
                WHERE (m.writer=src.sequence OR EXISTS(SELECT 1 FROM linked_blocks b JOIN plan_origins o
                  ON o.plan=b.plan WHERE o.writer=src.sequence AND b.memory=m.id AND b.revision=m.rev AND ?='1'))
                AND (m.chat IS NULL OR m.chat=src.conversation_id)
                AND m.rev=(SELECT max(rev) FROM memories WHERE id=m.id)
                AND (m.expiry IS NULL OR m.expiry>?) ORDER BY m.confirmed DESC,m.id LIMIT 9""",
                key,if(showPlans)"1" else "0",System.currentTimeMillis().toString()).use { c ->
                while(c.moveToNext()) memories+=RelatedMemory(MemoryTopics.label(c.getString(1))+
                    if(c.isNull(4)) " · All chats" else " · Chat "+c.getLong(4)+" only",
                    c.getString(2),c.getString(0),if(c.isNull(3)) null else c.getLong(3))
            }
        }
        if(showPlans) query("""SELECT p.id,p.day,p.task,p.title,p.revision FROM plan_origins o JOIN plans p ON p.id=o.plan
            WHERE $by ORDER BY p.id=? DESC,p.day DESC,p.starts,p.id LIMIT 9""",
            key,(anchor as? CardAnchor.Plan)?.id.orEmpty()).use { c ->
            while(c.moveToNext()) plans+=RelatedPlan(c.getString(0),LocalDate.ofEpochDay(c.getLong(1)),
                if(c.getInt(2)==1)"Task" else "Activity",c.getString(3),c.getLong(4))
        }
        return CardGroup(title,body,entry,thoughts.take(8),memories.take(8),plans.take(8),
            thoughts.size>8 || memories.size>8 || plans.size>8)
    }
}
