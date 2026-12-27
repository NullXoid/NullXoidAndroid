package com.nullxoid.android.edge.vault

import android.os.CancellationSignal
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.util.UUID

data class Star(val id: String, val title: String, val day: Long, val description: String)
data class Outline(val text: String, val covered: Int, val total: Int, val accepted: Boolean)
data class VaultEntry(val id: String, val body: String, val title: String = "", val date: Long = 0,
    val revision: Long = 1, val recall: Boolean = false, val star: Star? = null, val outline: Outline? = null, val conversations:List<Long> = emptyList())
data class Passage(val id: String, val revision: Long, val title: String, val text: String, val part: Int = -1)
data class JournalPrefs(val theme: String = "System", val celebration: String = "Gentle", val motion: Boolean = true,
    val scrollHaptics: Boolean = false)

internal val journalSchema = linkedMapOf(
    "journal" to "CREATE TABLE journal(entry TEXT PRIMARY KEY NOT NULL REFERENCES entries(id) ON DELETE CASCADE,title TEXT NOT NULL,created INTEGER NOT NULL,revision INTEGER NOT NULL CHECK(revision>0),recall INTEGER NOT NULL CHECK(recall IN (0,1)))",
    "grants" to "CREATE TABLE grants(chat TEXT PRIMARY KEY NOT NULL REFERENCES chats(conversation_id) ON DELETE CASCADE,entry TEXT NOT NULL REFERENCES entries(id) ON DELETE CASCADE)",
    "outlines" to "CREATE TABLE outlines(entry TEXT PRIMARY KEY NOT NULL REFERENCES entries(id) ON DELETE CASCADE,revision INTEGER NOT NULL,body TEXT NOT NULL,covered INTEGER NOT NULL,total INTEGER NOT NULL,accepted INTEGER NOT NULL CHECK(accepted IN (0,1)))",
    "stars" to "CREATE TABLE stars(id TEXT PRIMARY KEY NOT NULL,entry TEXT NOT NULL UNIQUE REFERENCES entries(id) ON DELETE CASCADE,title TEXT NOT NULL,day INTEGER NOT NULL,description TEXT NOT NULL)",
    "sources" to "CREATE TABLE sources(message INTEGER NOT NULL REFERENCES messages(sequence) ON DELETE CASCADE,entry TEXT NOT NULL REFERENCES entries(id) ON DELETE CASCADE,revision INTEGER NOT NULL,PRIMARY KEY(message,entry))",
    "journal_preferences" to "CREATE TABLE journal_preferences(slot INTEGER PRIMARY KEY CHECK(slot=1),theme TEXT NOT NULL CHECK(theme IN ('System','Light','Dark')),celebration TEXT NOT NULL CHECK(celebration IN ('Quiet','Gentle','Celebratory')),motion INTEGER NOT NULL CHECK(motion IN (0,1)))"
)

internal val scrollSchema = mapOf(
    "scroll_feedback" to "CREATE TABLE scroll_feedback(slot INTEGER PRIMARY KEY CHECK(slot=1),enabled INTEGER NOT NULL CHECK(enabled IN (0,1)))"
)

internal val copySchema = mapOf("saved_sources" to "CREATE TABLE saved_sources(copy TEXT NOT NULL REFERENCES entries(id) ON DELETE CASCADE,source TEXT NOT NULL REFERENCES entries(id) ON DELETE CASCADE,PRIMARY KEY(copy,source),CHECK(copy<>source))",
    "reply_status" to "CREATE TABLE reply_status(message INTEGER PRIMARY KEY REFERENCES messages(sequence) ON DELETE CASCADE,omitted INTEGER NOT NULL CHECK(omitted IN (0,1)),limited INTEGER NOT NULL CHECK(limited IN (0,1)))")

internal class JournalData(private val db: SQLiteDatabase, private val signal: CancellationSignal? = null) {
    fun entry(id: String): VaultEntry? {
        val sql = """SELECT j.entry,e.body,j.title,j.created,j.revision,j.recall,s.id,s.title,s.day,s.description,
            o.body,o.covered,o.total,o.accepted FROM journal j JOIN entries e ON e.id=j.entry
            LEFT JOIN stars s ON s.entry=j.entry LEFT JOIN outlines o ON o.entry=j.entry WHERE j.entry=?"""
        return db.rawQuery(sql, arrayOf(id), signal).use { c ->
            if (!c.moveToFirst()) return null
            val conversations = db.rawQuery("""SELECT c.number FROM grants g JOIN chats c ON c.conversation_id=g.chat
                WHERE g.entry=? ORDER BY c.number""", arrayOf(id), signal).use { grants ->
                buildList { while (grants.moveToNext()) { signal?.throwIfCanceled(); add(grants.getLong(0)) } }
            }
            VaultEntry(c.getString(0), c.getString(1), c.getString(2), c.getLong(3), c.getLong(4), c.getInt(5)==1,
                if (c.isNull(6)) null else Star(c.getString(6),c.getString(7),c.getLong(8),c.getString(9)),
                if (c.isNull(10)) null else Outline(c.getString(10),c.getInt(11),c.getInt(12),c.getInt(13)==1),
                conversations)
        }
    }

    fun exists(id: String): Boolean =
        db.rawQuery("SELECT 1 FROM journal WHERE entry=?", arrayOf(id), signal).use { it.moveToFirst() }

    fun scope(chat: String): String? = db.rawQuery("SELECT entry FROM grants WHERE chat=?",arrayOf(chat)).use {
        if (it.moveToFirst()) it.getString(0) else null
    }

    fun sources(message: Long): List<String> = buildList {
        db.rawQuery("SELECT entry FROM sources WHERE message=? ORDER BY entry",arrayOf(message.toString())).use {
            while (it.moveToNext()) add(it.getString(0))
        }
    }

    /** Called after the current user row commits. Do not use model text as a retrieval query. */
    fun recallForTurn(chat: String, query: String): List<Passage> {
        if (changesTopic(query)) return emptyList()
        if (!isFollowUp(query)) return recall(chat, query)
        val rows = db.rawQuery("""SELECT sequence,role,CASE WHEN role='user' THEN body ELSE '' END
            FROM messages WHERE conversation_id=? ORDER BY sequence DESC LIMIT 3""", arrayOf(chat), signal).use { c ->
            buildList { while (c.moveToNext()) add(Triple(c.getLong(0), c.getString(1), c.getString(2))) }
        }
        if (rows.size != 3 || rows[0].second != "user" || rows[0].third != query ||
            rows[1].second != "assistant" || rows[2].second != "user") return recall(chat, query)
        val message = rows[1].first
        val links = sources(message)
        if (links.isEmpty()) return recall(chat, query)
        // Ambiguous references must not pick a subject or silently search a different entry.
        val id = links.singleOrNull() ?: return emptyList()
        val only = scope(chat)
        if (only != null && only != id) return emptyList()
        val lookup = """SELECT j.revision,j.recall,j.title,e.body,p.part FROM sources s
            JOIN journal j ON s.entry=j.entry AND s.revision=j.revision JOIN entries e ON j.entry=e.id
            LEFT JOIN source_parts p ON p.message=s.message AND p.entry=s.entry
            WHERE s.message=? AND s.entry=?"""
        db.rawQuery(lookup, arrayOf(message.toString(), id), signal).use { c ->
            if (!c.moveToFirst() || (only == null && c.getInt(1) != 1)) return emptyList()
            if (!c.isNull(4)) {
                val part = c.getInt(4)
                val quote = linkedPassage(c.getString(3), part) { signal?.throwIfCanceled() }
                    ?: return emptyList()
                return listOf(Passage(id, c.getLong(0), c.getString(2), quote, part))
            }
        }
        // Before schema 9, links recorded the entry and revision but not the exact passage.
        return recall(chat, rows[2].third, id)
    }

    fun recall(chat: String, query: String, restrictTo: String? = null): List<Passage> {
        val only = scope(chat)
        val words = recallTerms(query)
        if (only == null && words.isEmpty()) return emptyList()
        val best = mutableListOf<Pair<Int, Passage>>()
        val conditions = mutableListOf(if (only == null) "j.recall=1" else "j.entry=?")
        val params = mutableListOf<String>()
        if (only != null) params += only
        if (restrictTo != null) {
            conditions += "j.entry=?"
            params += restrictTo
        }
        // A literal substring is a necessary condition for a token match. Apply it inside
        // SQLCipher first; invitation-only entries never enter this scan for other chats.
        val prefilter = only == null && words.size in 1..12
        if (prefilter) {
            conditions += words.joinToString(" OR ", prefix="(", postfix=")") {
                "(instr(COALESCE(k.title_fold,lower(j.title)),?)>0 OR instr(COALESCE(k.body_fold,lower(e.body)),?)>0)"
            }
            for (word in words) repeat(2) { params += JournalIndex.searchKey(word) }
        }
        val tables = "journal j JOIN entries e ON j.entry=e.id" +
            (if (prefilter) " JOIN journal_order k ON k.entry=j.entry" else "")
        var lastId: String? = null
        var lastDate = 0L
        do {
            signal?.throwIfCanceled()
            val seek = if (lastId == null) "" else " AND j.created<=? AND (j.created<? OR j.entry>?)"
            val args = if (lastId == null) params else params + listOf(lastDate.toString(), lastDate.toString(), requireNotNull(lastId))
            val sql = "SELECT j.entry,j.revision,j.title,e.body,j.created FROM " + tables + " WHERE " +
                conditions.joinToString(" AND ") + seek + " ORDER BY j.created DESC,j.entry LIMIT 24"
            var seen = 0
            db.rawQuery(sql, args.toTypedArray(), signal).use { c ->
                while (c.moveToNext()) {
                    signal?.throwIfCanceled()
                    lastId = c.getString(0)
                    lastDate = c.getLong(4)
                    seen++
                    val title = c.getString(2)
                    val body = c.getString(3)
                    val titleTokens = recallTerms(title)
                    val titleScore = words.count { it in titleTokens }
                    val hit = bestPassage(body, words, only != null || titleScore > 0) { signal?.throwIfCanceled() }
                    if (hit != null) {
                        best += (hit.score + titleScore) to Passage(c.getString(0), c.getLong(1),
                            title.ifBlank { body.lineSequence().first().take(48) }, hit.text, hit.part)
                        best.sortByDescending { it.first }
                        if (best.size > 2) best.removeAt(2)
                    }
                }
            }
        } while (seen == 24 && only == null)
        return best.map { it.second }
    }

    fun requireSources(chat: String, refs: List<Passage>) {
        val only = scope(chat)
        for (p in refs) db.rawQuery("SELECT revision,recall FROM journal WHERE entry=?",arrayOf(p.id)).use {
            check(it.moveToFirst() && it.getLong(0) == p.revision &&
                (if (only != null) only == p.id else it.getInt(1) == 1)) { "Journal source changed" }
        }
    }

    /** Discard every downstream assistant turn which could have used a corrected source. */
    fun invalidate(entry: String) {
        val copies=mutableListOf<String>()
        db.rawQuery("""WITH RECURSIVE affected(id) AS (SELECT copy FROM saved_sources WHERE source=? UNION
            SELECT s.copy FROM saved_sources s JOIN affected a ON s.source=a.id) SELECT id FROM affected""",arrayOf(entry)).use {
            while(it.moveToNext()) copies+=it.getString(0)
        }
        for (id in copies) {
            invalidateReplies(id)
            db.delete("entries","id=?",arrayOf(id))
        }
        invalidateReplies(entry)
        db.delete("plan_origins","entry=?",arrayOf(entry))
        db.delete("org_sets","entry=?",arrayOf(entry))
        db.execSQL("DELETE FROM outlines WHERE entry=?",arrayOf(entry))
        db.execSQL("UPDATE journal SET revision=revision+1 WHERE entry=?",arrayOf(entry))
    }
    private fun invalidateReplies(entry:String) {
        db.execSQL("""DELETE FROM messages WHERE sequence IN (SELECT m.sequence FROM messages m JOIN
            (SELECT prior.conversation_id AS chat,min(prior.sequence) AS first FROM sources s JOIN messages prior ON s.message=prior.sequence
            WHERE s.entry=? GROUP BY prior.conversation_id) affected ON affected.chat=m.conversation_id WHERE m.role='assistant' AND m.sequence>=affected.first)""", arrayOf(entry))
    }

    fun grant(chat: String, entry: String?) {
        val old=scope(chat)
        if (old!=null && old!=entry) {
            db.execSQL("""DELETE FROM messages WHERE conversation_id=? AND role='assistant' AND sequence>=
                (SELECT min(s.message) FROM sources s JOIN messages m ON m.sequence=s.message WHERE s.entry=? AND m.conversation_id=?)""",
                arrayOf(chat,old,chat))
        }
        if (entry == null) db.delete("grants","chat=?",arrayOf(chat))
        else db.execSQL("INSERT OR REPLACE INTO grants(chat,entry) VALUES(?,?)",arrayOf(chat,entry))
    }

    fun policy(entry: String, allow: Boolean) {
        val already=db.rawQuery("SELECT recall,(SELECT count(*) FROM grants WHERE entry=j.entry) FROM journal j WHERE entry=?",arrayOf(entry)).use {
            check(it.moveToFirst())
            (it.getInt(0)==1)==allow && it.getInt(1)==0
        }
        if(already) return
        invalidate(entry)
        db.delete("grants","entry=?",arrayOf(entry))
        db.execSQL("UPDATE journal SET recall=? WHERE entry=?",arrayOf<Any>(if (allow) 1 else 0,entry))
    }

    fun outline(entry: String, revision: Long, value: Outline?) {
        db.rawQuery("SELECT revision FROM journal WHERE entry=?",arrayOf(entry)).use { check(it.moveToFirst() && it.getLong(0)==revision) }
        if (value == null) { db.delete("outlines","entry=?",arrayOf(entry)); return }
        require(value.text.toByteArray().size <= VaultStore.MAX_OUTLINE_BYTES && value.covered in 0..value.total && value.total > 0)
        db.execSQL("INSERT OR REPLACE INTO outlines VALUES(?,?,?,?,?,?)",arrayOf<Any>(entry,revision,value.text,value.covered,value.total,if(value.accepted)1 else 0))
    }

    fun star(entry: String, title: String, day: Long, description: String) {
        require(title.isNotBlank() && title.toByteArray().size <= 512 && description.toByteArray().size <= 4096)
        db.execSQL("""INSERT INTO stars VALUES(?,?,?,?,?) ON CONFLICT(entry) DO UPDATE SET
            title=excluded.title,day=excluded.day,description=excluded.description""", arrayOf<Any>(UUID.randomUUID().toString(),entry,title,day,description))
        JournalIndex.writeStar(db, entry, title, description)
    }
    fun removeStar(entry: String) {
        db.delete("stars","entry=?",arrayOf(entry))
        JournalIndex.writeStar(db, entry, null, null)
    }

    fun preferences(): JournalPrefs {
        val query = """SELECT CASE WHEN theme='Dark' AND EXISTS(SELECT 1 FROM oled_preference)
            THEN 'AMOLED' ELSE theme END,celebration,motion,coalesce(enabled,0)
            FROM journal_preferences LEFT JOIN scroll_feedback USING(slot) WHERE slot=1"""
        return db.rawQuery(query, emptyArray<String>()).use { c ->
            if (c.moveToFirst()) JournalPrefs(c.getString(0), c.getString(1), c.getInt(2) == 1, c.getInt(3) == 1)
            else JournalPrefs()
        }
    }

    fun preferences(p: JournalPrefs) {
        db.execSQL("INSERT OR REPLACE INTO journal_preferences VALUES(1,?,?,?)",
            arrayOf<Any>(if (p.theme=="AMOLED") "Dark" else p.theme, p.celebration, if (p.motion) 1 else 0))
        if (p.theme=="AMOLED") db.execSQL("INSERT OR IGNORE INTO oled_preference VALUES(1)")
        else db.execSQL("DELETE FROM oled_preference")
        db.execSQL("INSERT OR REPLACE INTO scroll_feedback VALUES(1,?)", arrayOf(if (p.scrollHaptics) 1 else 0))
    }

    companion object {
        private val topicChange = Regex("""^\s*(?:change topic|switch topics?|new topic)\b""", RegexOption.IGNORE_CASE)
        private val reference = Regex("""\b(it|its|that|this|those|them|there|they|their|then|same|again)\b""")
        private val resetTopic = Regex("""\b(switch|change|new|different|another|unrelated|instead|forget)\b""")
        internal fun changesTopic(query: String) = topicChange.containsMatchIn(query)
        internal fun isFollowUp(query: String): Boolean {
            val text = query.trim().lowercase(java.util.Locale.ROOT)
            if (text.length > 120 || resetTopic.containsMatchIn(text)) return false
            return (reference.containsMatchIn(text) && !Regex("""\b(this|that) (entry|journal|note)\b""").containsMatchIn(text)) ||
                text.trimEnd('?', '.', '!') in setOf("why", "when", "where", "how", "tell me more", "what material", "what happened next")
        }

        private val word = Regex("[\\p{L}\\p{N}]+")
        private val common = setOf("a","an","the","i","me","my","we","is","it","in","on","to","of","at","what","when","was","did","do","you","and","for","with","about","journal","entry","remember","that")
        private fun terms(text: String) = word.findAll(text.lowercase(java.util.Locale.ROOT)).map { it.value }.filter { it !in common }.toSet()
        // Keep the literal SQL prefilter and the passage scorer aligned for regular past-tense verbs.
        internal fun recallTerms(text: String): Set<String> = buildSet {
            for (term in terms(text)) {
                add(term)
                if (term.length >= 6 && term.endsWith("ed") && term.all { it in 'a'..'z' }) {
                    add(term.dropLast(2))
                }
            }
        }
        /** Preserve every non-whitespace character, including surrogate pairs, across bounded passages. */
        fun passages(text: String, max: Int): List<String> = pieces(text, max).toList()
        // Old links are indices into the original space-first chunks. Use the upper
        // half of the existing part field for sentence-aware chunks, never reinterpret
        // a stored citation. Entry size is capped at 65,536 UTF-8 bytes.
        private const val SENTENCE_PART = 32768
        internal data class Hit(val score: Int, val text: String, val part: Int)
        internal fun linkedPassage(body: String, part: Int, check: () -> Unit = {}): String? =
            pieces(body, 240, part >= SENTENCE_PART).onEach { check() }
                .elementAtOrNull(part % SENTENCE_PART)

        internal fun bestPassage(body: String, words: Set<String>, allowSingle: Boolean,
                                 check: () -> Unit = {}): Hit? {
            var best: Hit? = null
            var multiple = false
            for ((index, piece) in pieces(body, 240, true).withIndex()) {
                check()
                multiple = index > 0
                val tokens = recallTerms(piece)
                val score = words.count { it in tokens } * 2
                if (score > (best?.score ?: -1)) best = Hit(score, piece, SENTENCE_PART + index)
            }
            // A title matches every part equally. Never guess the first part of a long entry.
            return best?.takeIf { it.score > 0 || !multiple && allowSingle }
        }

        private fun pieces(text: String, max: Int, sentences: Boolean = false): Sequence<String> = sequence {
            var start=0
            while (start < text.length) {
                var end=minOf(start+max,text.length)
                if(end < text.length && text[end].isLowSurrogate()) end--
                if(end < text.length) {
                    val boundary = if (sentences) (end - 1 downTo start).firstOrNull { index ->
                        text[index] == '\n' || text[index] in ".?!" && text[index+1].isWhitespace()
                    } else null
                    if (boundary != null) end = boundary + 1 else {
                        val split=text.lastIndexOfAny(charArrayOf('\n','.','?','!',' '),end-1)
                        if(split >= start+max/2) end=split+1
                    }
                }
                val piece=text.substring(start,end).trim()
                if(piece.isNotEmpty()) yield(piece)
                start=end
            }
        }
    }
}
