package com.nullxoid.android.edge.vault

import android.database.Cursor
import android.os.CancellationSignal
import com.nullxoid.android.edge.memory.MemoryTopics
import com.nullxoid.android.edge.organize.OutputMode
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Each source has a stable rowid cursor for this store revision. Never read attachment payloads. */
internal enum class SearchSource(val area: SearchArea, val columns: String, val tables: String) {
    ENTRY(SearchArea.JOURNAL,"r.entry,r.title,e.body,r.created,s.title,s.description,s.day",
        """journal r JOIN entries e ON e.id=r.entry JOIN journal_order o ON o.entry=r.entry
            LEFT JOIN stars s ON s.entry=r.entry"""),
    MESSAGE(SearchArea.DISCUSS,"r.conversation_id,c.number,r.role,r.body",
        """messages r JOIN chats c ON c.conversation_id=r.conversation_id
           LEFT JOIN memory_links l ON l.message=r.sequence LEFT JOIN memories m ON m.id=l.id AND m.rev=l.rev"""),
    PLAN(SearchArea.CALENDAR,"r.day,r.title,r.notes,r.task,r.starts,r.ends,r.done,d.cue,d.steps,r.id,r.revision",
        "plans r LEFT JOIN session_details d ON d.activity=r.id"),
    MEMORY(SearchArea.MEMORY,"r.id,r.topic,r.body,r.category,c.number,r.rev,h.rev",
        """memories r JOIN memories h ON h.id=r.id AND h.rev=(SELECT max(rev) FROM memories WHERE id=r.id)
            LEFT JOIN chats c ON c.conversation_id=r.chat"""),
    CARD(SearchArea.THOUGHTS,
        """s.entry,s.chat,c.number,w.message,s.mode,s.slot,r.ordinal,r.label,r.choice,r.wording,
           coalesce(e.body,m.body),r.start16,r.end16,r.stance""",
        """org_cards r JOIN org_sets s ON s.id=r.set_id
            LEFT JOIN org_writers w ON w.set_id=r.set_id AND w.ordinal=r.writer_ordinal
            LEFT JOIN messages m ON m.sequence=w.message LEFT JOIN entries e ON e.id=s.entry
            LEFT JOIN chats c ON c.conversation_id=s.chat"""),
    NOTE_DRAFT(SearchArea.JOURNAL,"r.body","drafts r"),
    CHAT_DRAFT(SearchArea.DISCUSS,"r.conversation_id,r.number,r.draft","chats r"),
    OUTLINE(SearchArea.JOURNAL,"r.entry,j.title,r.body,r.accepted","outlines r JOIN journal j ON j.entry=r.entry"),
    ATTACHMENT(SearchArea.JOURNAL,"r.entry_id,r.name,j.title","attachments r JOIN journal j ON j.entry=r.entry_id"),
    ROUTINE(SearchArea.CALENDAR,"r.title,r.steps,r.first_day,r.paused","routines r"),
    HABIT(SearchArea.CALENDAR,"r.title,r.goal","habits r"),
    ACTION(SearchArea.CALENDAR,"r.label,h.title","habit_actions r JOIN habits h ON h.id=r.habit"),
    REFLECTION(SearchArea.CALENDAR,"r.tap,r.body,r.revision,t.habit,t.goal,t.day,h.title",
        "climb_notes r JOIN habit_taps t ON t.id=r.tap JOIN habits h ON h.id=t.habit"),
    TAP(SearchArea.CALENDAR,"r.label,h.title,r.day,r.goal","habit_taps r JOIN habits h ON h.id=r.habit"),
    TIMER(SearchArea.CALENDAR,"r.title,r.day","session_timer r");

    fun record(c: Cursor): SearchRecord {
        fun text(i: Int) = if (c.isNull(i)) "" else c.getString(i)
        fun day(i: Int) = LocalDate.ofEpochDay(c.getLong(i))
        fun date(i: Int) = Instant.ofEpochMilli(c.getLong(i)).atZone(ZoneId.systemDefault()).toLocalDate().toString()
        fun words(i: Int) = text(i).replace('_',' ').lowercase()
        return when (this) {
            ENTRY -> SearchRecord(Destination.Entry(text(1)),text(2).ifBlank { "Untitled entry" },
                if (c.isNull(7)) date(4) else "Milestone · "+date(7),text(3),text(5),text(6),date(4))
            NOTE_DRAFT -> NoteDraft.decode(text(1)).let {
                SearchRecord(Destination.Entry(it.id),it.title.ifBlank { "Journal draft" },"Draft",it.body)
            }
            OUTLINE -> SearchRecord(Destination.Entry(text(1)),text(2).ifBlank { "Untitled entry" },
                if (c.getInt(4)==1) "Outline" else "Outline draft",text(3))
            ATTACHMENT -> SearchRecord(Destination.Entry(text(1)),text(2),"Attachment",text(3))
            MESSAGE -> SearchRecord(Destination.Conversation(text(1),c.getLong(2),c.getLong(0)),
                "Chat "+text(2),if (text(3)=="user") "You" else "NullXoid",text(4))
            CHAT_DRAFT -> SearchRecord(Destination.Conversation(text(1),c.getLong(2),null),
                "Chat "+text(2),"Draft",text(3))
            PLAN -> {
                val time = PlanTime(c.getInt(5),c.getInt(6))
                val task = c.getInt(4)==1
                val kind = if (task) "Task" else "Activity"
                val state = if (c.getInt(7)==0) "" else if (task) " · Done" else " · Logged"
                SearchRecord(Destination.Calendar(day(1),plan=PlanTarget(text(10),c.getLong(11))),text(2),kind+state+" · "+day(1),text(3),
                    if (task) time.taskLabel() else time.activityLabel(day(1)),text(8),text(9))
            }
            MEMORY -> {
                val scope = if (c.isNull(5)) "All chats" else "Chat "+text(5)
                val revision = if (c.getLong(6)==c.getLong(7)) "" else " · Earlier version "+text(6)
                SearchRecord(Destination.Memory(text(1)),MemoryTopics.label(text(2)),scope+revision,text(3),words(4))
            }
            CARD -> {
                val target = if (!c.isNull(1)) Destination.Entry(text(1))
                    else Destination.Conversation(text(2),c.getLong(3),c.getLong(4))
                // Organization spans count UTF-16 units. SQLite substr counts code points.
                val quote = text(11).substring(c.getInt(12),c.getInt(13))
                SearchRecord(target,OutputMode.valueOf(text(5)).title,
                    words(6)+" · "+words(9)+" · Passage "+text(7),text(10),quote,words(8),words(14))
            }
            ROUTINE -> SearchRecord(Destination.Calendar(LocalDate.now(),1),text(1),
                if (c.getInt(4)==1) "Paused routine" else "Routine",text(2),day(3).toString())
            HABIT -> SearchRecord(Destination.Calendar(LocalDate.now(),2),text(1),"Habit",words(2))
            ACTION -> SearchRecord(Destination.Calendar(LocalDate.now(),2),text(1),"Habit action",text(2))
            REFLECTION -> SearchRecord(Destination.Calendar(day(6),2,climb=ClimbTarget(text(4),HabitGoal.valueOf(text(5)),text(1),c.getLong(3))),
                text(7),"Climb reflection · "+day(6),text(2))
            TAP -> SearchRecord(Destination.Calendar(day(3),2),text(1),"Check-in · "+day(3),text(2),words(4))
            TIMER -> SearchRecord(Destination.Calendar(day(2),1),text(1),"Timer · "+day(2))
        }
    }
}

internal class SearchChanged: IllegalStateException()

internal class SearchBatch(val hits: List<SearchHit>, val before: Long?)

internal class VaultSearch(private val db: SQLiteDatabase, private val signal: CancellationSignal,
                           private val snapshot: SearchSnapshot) {
    /** A small read per worker turn lets typing, cancellation and other vault work interleave. */
    fun batch(text: SearchText, source: SearchSource, before: Long?, limit: Int): SearchBatch {
        require(limit in 1..50)
        val args = mutableListOf<String>()
        val conditions = mutableListOf<String>()
        fun condition(sql: String, vararg values: String) {
            conditions += sql
            args.addAll(values)
        }
        if (before != null) condition("r.rowid<?",before.toString())
        val now = snapshot.now.toString()
        when (source) {
            SearchSource.MESSAGE -> condition("(m.expiry IS NULL OR m.expiry>?)",now)
            SearchSource.MEMORY -> condition("(h.expiry IS NULL OR h.expiry>?) AND (r.expiry IS NULL OR r.expiry>?)",now,now)
            SearchSource.NOTE_DRAFT -> condition("length(r.body)>0")
            SearchSource.CHAT_DRAFT -> condition("length(r.draft)>0")
            SearchSource.ENTRY -> {
                // Reuse the encrypted Unicode folds. A date or a generated label also matches metadata.
                if (!text.query.all { it.isDigit() || it=='-' } && !text.query.contains(" · ") &&
                    text.index("Untitled entry") < 0 && text.index("Milestone · ") < 0) {
                    condition("""(instr(coalesce(o.title_fold,lower(r.title)),?)>0 OR
                        instr(coalesce(o.body_fold,lower(e.body)),?)>0 OR
                        instr(coalesce(o.star_fold,lower(s.title)),?)>0 OR
                        instr(coalesce(o.description_fold,lower(s.description)),?)>0)""",
                        text.folded,text.folded,text.folded,text.folded)
                }
            }
            else -> Unit
        }
        val where = if (conditions.isEmpty()) "" else " WHERE "+conditions.joinToString(" AND ")
        val size = if (source == SearchSource.ENTRY || source == SearchSource.CARD) 48 else 128
        val sql = "SELECT r.rowid,${source.columns} FROM ${source.tables}$where ORDER BY r.rowid DESC LIMIT $size"
        val hits = mutableListOf<SearchHit>()
        var last: Long? = null
        var scanned = 0
        db.rawQuery(sql,args.toTypedArray(),signal).use { c ->
            while (hits.size < limit && c.moveToNext()) {
                signal.throwIfCanceled()
                scanned++
                val id = c.getLong(0)
                last = id
                text.match(source.record(c),snapshot,source,id)?.let(hits::add)
            }
        }
        return SearchBatch(hits,last.takeIf { hits.size == limit || scanned == size })
    }

    fun read(hit: SearchHit): SearchRecord {
        check(hit.snapshot === snapshot)
        val source = hit.source
        val sql = "SELECT r.rowid,${source.columns} FROM ${source.tables} WHERE r.rowid=?"
        return db.rawQuery(sql,arrayOf(hit.row.toString()),signal).use { c ->
            check(c.moveToFirst())
            source.record(c)
        }
    }
}
