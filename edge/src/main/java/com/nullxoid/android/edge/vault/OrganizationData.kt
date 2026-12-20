package com.nullxoid.android.edge.vault

import android.os.CancellationSignal
import com.nullxoid.android.edge.organize.*
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.util.UUID

internal class Writer(val id: Long, val body: String)
internal class WriterPage(val rows: List<Writer>, val older: Boolean, val selections: List<Source.Chat>)

/** All operations execute on the vault worker. Mutations require the caller's fenced transaction. */
internal class OrganizationData(private val db: SQLiteDatabase, private val signal: CancellationSignal = CancellationSignal()) {
    private fun query(sql: String, vararg args: String) = db.rawQuery(sql,arrayOf(*args),signal)
    private fun checkChat(id: String) {
        query("SELECT 1 FROM chats WHERE conversation_id=? AND selected=1",id).use { check(it.moveToFirst()) }
    }
    private fun selection(chat: String, key: String): Source.Chat =
        Source.Chat(chat,key.split(',').map { it.toLong() }).also { require(key==it.key) }

    fun writerPage(id: String, page: Int): WriterPage {
        require(page >= 0)
        checkChat(id)
        val rows = mutableListOf<Writer>()
        query("""SELECT sequence,body FROM messages WHERE conversation_id=? AND role='user'
            ORDER BY sequence DESC LIMIT 13 OFFSET ?""",id,(page*12L).toString()).use {
            while (it.moveToNext()) rows.add(Writer(it.getLong(0),it.getString(1)))
        }
        val selections = mutableListOf<Source.Chat>()
        query("SELECT selection FROM org_sets WHERE chat=? GROUP BY selection ORDER BY max(created_ms) DESC LIMIT 32",id).use {
            while (it.moveToNext()) selections.add(selection(id,it.getString(0)))
        }
        return WriterPage(rows.take(12),rows.size>12,selections)
    }

    fun checkSource(expected: Reading) {
        val source = expected.source
        if (source is Source.Chat) checkChat(source.id)
        check(input(source).bodies==expected.bodies)
    }

    private fun input(source: Source): Reading {
        val bodies = when (source) {
            is Source.Entry -> query("""SELECT body FROM entries JOIN journal ON entry=id
                WHERE id=? AND revision=?""",source.id,source.revision.toString()).use {
                check(it.moveToFirst())
                listOf(it.getString(0))
            }
            is Source.Chat -> source.messages.map { n ->
                query("SELECT body FROM messages WHERE sequence=? AND conversation_id=? AND role='user'",
                    n.toString(),source.id).use { check(it.moveToFirst()); it.getString(0) }
            }
        }
        return Reading(source,bodies)
    }

    fun read(source: Source, mode: OutputMode): Review {
        val reading = input(source)
        val sheets = mutableMapOf<Slot,Sheet>()
        val filter = when(source) {
            is Source.Entry -> query("SELECT id,slot FROM org_sets WHERE entry=? AND mode=?",source.id,mode.name)
            is Source.Chat -> {
                checkChat(source.id)
                query("SELECT id,slot FROM org_sets WHERE chat=? AND selection=? AND mode=?",source.id,source.key,mode.name)
            }
        }
        filter.use {
            while (it.moveToNext()) {
                val slot = Slot.valueOf(it.getString(1))
                sheets[slot] = load(it.getString(0),reading)
            }
        }
        return Review(reading,mode,sheets[Slot.DRAFT],sheets[Slot.SAVED])
    }

    /** Restore also uses this path for unselected chats. No model or recall grants are involved. */
    private fun load(id: String, existing: Reading? = null): Sheet =
        query("""SELECT entry,entry_revision,chat,selection,mode,slot,version,total,fallback
            FROM org_sets WHERE id=?""",id).use { set ->
            check(set.moveToFirst())
            val source = if (set.isNull(0)) selection(set.getString(2),set.getString(3))
                else Source.Entry(set.getString(0),set.getLong(1))
            val reading = existing ?: input(source)
            val rows = (source as? Source.Chat)?.messages.orEmpty()
            when (val expected = reading.source) {
                is Source.Entry -> check(source is Source.Entry && expected.id==source.id && expected.revision==source.revision)
                is Source.Chat -> check(source is Source.Chat && expected.id==source.id && expected.messages==rows)
            }
            OutputMode.valueOf(set.getString(4))
            val slot = Slot.valueOf(set.getString(5))
            query("SELECT ordinal,message FROM org_writers WHERE set_id=? ORDER BY ordinal",id).use { c ->
                for ((i,n) in rows.withIndex()) check(c.moveToNext() && c.getInt(0)==i+1 && c.getLong(1)==n)
                check(!c.moveToNext())
            }
            val cards = mutableListOf<Card>()
            query("""SELECT ordinal,writer_ordinal,start16,end16,label,stance,choice,origin,wording
                FROM org_cards WHERE set_id=? ORDER BY ordinal""",id).use { c ->
                while (c.moveToNext()) {
                    signal.throwIfCanceled()
                    check(c.isNull(1)==rows.isEmpty() && cards.size<Ranges.LIMIT)
                    val span = Span(if (rows.isEmpty()) 0 else c.getInt(1)-1,c.getInt(2),c.getInt(3))
                    cards.add(Card(c.getInt(0),span,Tag(Label.valueOf(c.getString(4)),Stance.valueOf(c.getString(5))),
                        Choice.valueOf(c.getString(6)),Origin.valueOf(c.getString(7)),if (c.isNull(8)) null else c.getString(8)))
                }
            }
            Sheet(Stamp(id,set.getLong(6)),set.getInt(7),set.getInt(8),cards).also {
                Ranges.validate(reading,it,slot)
            }
        }

    private fun capacity() {
        query("""SELECT 1 WHERE (SELECT count(*) FROM org_sets)>20000
            OR (SELECT count(*) FROM org_cards)>100000
            OR EXISTS(SELECT 1 FROM org_sets WHERE chat IS NOT NULL GROUP BY chat HAVING count(DISTINCT selection)>32)""").use {
            check(!it.moveToFirst())
        }
    }

    fun validate(cancellation: CancellationSignal) {
        val data = OrganizationData(db,cancellation)
        data.capacity()
        data.query("""SELECT 1 FROM org_sets WHERE typeof(id)<>'text' OR length(CAST(id AS BLOB))>64
            OR instr(id,char(0)) OR typeof(selection)<>'text' OR length(CAST(selection AS BLOB))>239
            OR (entry IS NOT NULL AND typeof(entry_revision)<>'integer')
            OR typeof(version)<>'integer' OR typeof(total)<>'integer' OR typeof(fallback)<>'integer'
            OR typeof(created_ms)<>'integer'
            UNION ALL SELECT 1 FROM org_writers WHERE typeof(ordinal)<>'integer' OR typeof(message)<>'integer'
            UNION ALL SELECT 1 FROM org_cards WHERE typeof(ordinal)<>'integer'
            OR typeof(writer_ordinal) NOT IN ('null','integer') OR typeof(start16)<>'integer' OR typeof(end16)<>'integer'
            OR typeof(wording) NOT IN ('null','text') OR instr(wording,char(0)) LIMIT 1""").use { check(!it.moveToFirst()) }
        data.query("SELECT id FROM org_sets").use {
            while (it.moveToNext()) {
                cancellation.throwIfCanceled()
                data.load(it.getString(0))
            }
        }
    }

    private fun drop(sheet: Sheet) {
        check(db.delete("org_sets","id=? AND version=?",arrayOf(sheet.stamp.id,sheet.stamp.version.toString()))==1)
    }

    private fun stage(view: Review, cards: List<Card>, fallback: Int, reopening: Boolean = false) {
        val id = UUID.randomUUID().toString()
        val entry = view.input.source as? Source.Entry
        val chat = view.input.source as? Source.Chat
        Ranges.validate(view.input,Sheet(Stamp(id,1),cards.size,fallback,cards),Slot.DRAFT)
        if (!reopening) {
            require(cards.all { it.origin==Origin.EXCERPT && it.choice==Choice.REVIEW })
            require(fallback==cards.count { it.tag==unclassified })
        }
        view.draft?.let(::drop)
        db.execSQL("""INSERT INTO org_sets(id,entry,entry_revision,chat,selection,mode,slot,version,segmenter,total,fallback,created_ms)
            VALUES(?,?,?,?,?,?,'DRAFT',1,1,?,?,?)""",arrayOf<Any?>(id,entry?.id,entry?.revision,chat?.id,chat?.key.orEmpty(),
            view.mode.name,cards.size,fallback,System.currentTimeMillis()))
        chat?.messages?.forEachIndexed { i,n -> db.execSQL("INSERT INTO org_writers VALUES(?,?,?)",arrayOf<Any?>(id,i+1,n)) }
        for (c in cards) db.execSQL("INSERT INTO org_cards VALUES(?,?,?,?,?,?,?,?,?,?)",
            arrayOf<Any?>(id,c.number,if (chat==null) null else c.span.body+1,c.span.start,c.span.end,
                c.tag.label.name,c.tag.stance.name,c.origin.name,c.wording,c.choice.name))
        capacity()
    }

    fun applyChange(expected: Review, change: Change) {
        val view = read(expected.input.source,expected.mode)
        check(view.input.bodies==expected.input.bodies && view.saved?.stamp==expected.saved?.stamp &&
            view.draft?.stamp==expected.draft?.stamp)
        when (change) {
            is Change.Remove -> drop(checkNotNull(if (change.slot==Slot.DRAFT) view.draft else view.saved))
            is Change.Stage -> stage(view,change.cards,change.fallback)
            Change.Reopen -> {
                val cards = ReviewPlan.reopen(view.input,checkNotNull(view.saved))
                stage(view,cards,cards.count { it.tag==unclassified },true)
            }
            else -> {
                val draft = checkNotNull(view.draft)
                val id = draft.stamp.id
                when (change) {
                    is Change.Decide -> {
                        require(change.numbers.isNotEmpty() && change.numbers.all { it in 1..draft.total })
                        for (n in change.numbers) db.execSQL("UPDATE org_cards SET choice=? WHERE set_id=? AND ordinal=?",
                            arrayOf<Any?>(change.choice.name,id,n))
                    }
                    is Change.Edit -> {
                        require(change.number in 1..draft.total)
                        val origin = when {
                            change.text==null -> Origin.EXCERPT
                            change.suggestion -> Origin.SUGGESTION
                            else -> Origin.EDIT
                        }
                        db.execSQL("""UPDATE org_cards SET label=?,stance=?,wording=?,origin=?,choice='REVIEW'
                            WHERE set_id=? AND ordinal=?""",arrayOf<Any?>(change.tag.label.name,change.tag.stance.name,
                            change.text,origin.name,id,change.number))
                    }
                    Change.Accept -> {
                        check(draft.ready)
                        db.delete("org_cards","set_id=? AND choice='SKIP'",arrayOf(id))
                        view.saved?.let(::drop)
                        db.execSQL("UPDATE org_sets SET slot='SAVED' WHERE id=?",arrayOf(id))
                    }
                }
                db.execSQL("UPDATE org_sets SET version=version+1 WHERE id=?",arrayOf(id))
                load(id,view.input)
            }
        }
    }
}
