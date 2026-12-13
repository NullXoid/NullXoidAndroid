package com.nullxoid.android.edge.vault

import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.util.UUID

data class Star(val id: String, val title: String, val day: Long, val description: String)
data class Outline(val text: String, val covered: Int, val total: Int, val accepted: Boolean)
data class VaultEntry(val id: String, val body: String, val title: String = "", val date: Long = 0,
    val revision: Long = 1, val recall: Boolean = false, val star: Star? = null, val outline: Outline? = null, val conversations:List<Long> = emptyList())
data class Passage(val id: String, val revision: Long, val title: String, val text: String)
data class JournalPrefs(val theme: String = "System", val celebration: String = "Gentle", val motion: Boolean = true)

internal val journalSchema = linkedMapOf(
    "journal" to "CREATE TABLE journal(entry TEXT PRIMARY KEY NOT NULL REFERENCES entries(id) ON DELETE CASCADE,title TEXT NOT NULL,created INTEGER NOT NULL,revision INTEGER NOT NULL CHECK(revision>0),recall INTEGER NOT NULL CHECK(recall IN (0,1)))",
    "grants" to "CREATE TABLE grants(chat TEXT PRIMARY KEY NOT NULL REFERENCES chats(conversation_id) ON DELETE CASCADE,entry TEXT NOT NULL REFERENCES entries(id) ON DELETE CASCADE)",
    "outlines" to "CREATE TABLE outlines(entry TEXT PRIMARY KEY NOT NULL REFERENCES entries(id) ON DELETE CASCADE,revision INTEGER NOT NULL,body TEXT NOT NULL,covered INTEGER NOT NULL,total INTEGER NOT NULL,accepted INTEGER NOT NULL CHECK(accepted IN (0,1)))",
    "stars" to "CREATE TABLE stars(id TEXT PRIMARY KEY NOT NULL,entry TEXT NOT NULL UNIQUE REFERENCES entries(id) ON DELETE CASCADE,title TEXT NOT NULL,day INTEGER NOT NULL,description TEXT NOT NULL)",
    "sources" to "CREATE TABLE sources(message INTEGER NOT NULL REFERENCES messages(sequence) ON DELETE CASCADE,entry TEXT NOT NULL REFERENCES entries(id) ON DELETE CASCADE,revision INTEGER NOT NULL,PRIMARY KEY(message,entry))",
    "journal_preferences" to "CREATE TABLE journal_preferences(slot INTEGER PRIMARY KEY CHECK(slot=1),theme TEXT NOT NULL CHECK(theme IN ('System','Light','Dark')),celebration TEXT NOT NULL CHECK(celebration IN ('Quiet','Gentle','Celebratory')),motion INTEGER NOT NULL CHECK(motion IN (0,1)))"
)

internal val copySchema = mapOf("saved_sources" to "CREATE TABLE saved_sources(copy TEXT NOT NULL REFERENCES entries(id) ON DELETE CASCADE,source TEXT NOT NULL REFERENCES entries(id) ON DELETE CASCADE,PRIMARY KEY(copy,source),CHECK(copy<>source))",
    "reply_status" to "CREATE TABLE reply_status(message INTEGER PRIMARY KEY REFERENCES messages(sequence) ON DELETE CASCADE,omitted INTEGER NOT NULL CHECK(omitted IN (0,1)),limited INTEGER NOT NULL CHECK(limited IN (0,1)))")

internal class JournalData(private val db: SQLiteDatabase) {
    fun entries(): List<VaultEntry> = buildList {
        val shares=mutableMapOf<String,MutableList<Long>>()
        db.rawQuery("SELECT g.entry,c.number FROM grants g JOIN chats c ON c.conversation_id=g.chat ORDER BY c.number",emptyArray<String>()).use { c ->
            while(c.moveToNext()) shares.getOrPut(c.getString(0)){mutableListOf()}.add(c.getLong(1))
        }
        db.rawQuery("""SELECT e.id,e.body,j.title,j.created,j.revision,j.recall,s.id,s.title,s.day,s.description,
            o.body,o.covered,o.total,o.accepted FROM entries e JOIN journal j ON j.entry=e.id
            LEFT JOIN stars s ON s.entry=e.id LEFT JOIN outlines o ON o.entry=e.id ORDER BY j.created DESC,e.id""",
            emptyArray<String>()).use { c -> while (c.moveToNext()) add(VaultEntry(c.getString(0), c.getString(1),
            c.getString(2), c.getLong(3), c.getLong(4), c.getInt(5)==1,
            if (c.isNull(6)) null else Star(c.getString(6),c.getString(7),c.getLong(8),c.getString(9)),
            if (c.isNull(10)) null else Outline(c.getString(10),c.getInt(11),c.getInt(12),c.getInt(13)==1), shares[c.getString(0)].orEmpty())) }
    }

    fun scope(chat: String): String? = db.rawQuery("SELECT entry FROM grants WHERE chat=?",arrayOf(chat)).use {
        if (it.moveToFirst()) it.getString(0) else null
    }

    fun sources(message: Long): List<String> = buildList {
        db.rawQuery("SELECT entry FROM sources WHERE message=? ORDER BY entry",arrayOf(message.toString())).use {
            while (it.moveToNext()) add(it.getString(0))
        }
    }

    fun recall(chat: String, query: String): List<Passage> {
        val only = scope(chat)
        val args = if (only == null) emptyArray() else arrayOf(only)
        val where = if (only == null) "j.recall=1" else "e.id=?"
        val words = terms(query)
        val best = mutableListOf<Pair<Int, Passage>>()
        db.rawQuery("SELECT e.id,j.revision,j.title,e.body FROM entries e JOIN journal j ON e.id=j.entry WHERE "+where+
            " ORDER BY j.created DESC,e.id",args).use { c ->
            while (c.moveToNext()) {
                val title = c.getString(2)
                val body = c.getString(3)
                val titleWords = terms(title)
                var score = -1
                var hit = ""
                for (piece in passages(body, 240)) {
                    val tokens = terms(piece)
                    val weight = words.count { it in tokens } * 2 + words.count { it in titleWords }
                    if (weight > score) { score = weight; hit = piece }
                }
                if (hit.isNotBlank() && (score > 0 || only != null)) {
                    best += score to Passage(c.getString(0),c.getLong(1),title.ifBlank { body.lineSequence().first().take(48) },hit)
                    best.sortByDescending { it.first }
                    if (best.size > 2) best.removeAt(2)
                }
            }
        }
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
    }
    fun removeStar(entry: String) { db.delete("stars","entry=?",arrayOf(entry)) }

    fun preferences(): JournalPrefs = db.rawQuery("SELECT theme,celebration,motion FROM journal_preferences WHERE slot=1",
        emptyArray<String>()).use { if(it.moveToFirst()) JournalPrefs(it.getString(0),it.getString(1),it.getInt(2)==1) else JournalPrefs() }
    fun preferences(p: JournalPrefs) { db.execSQL("INSERT OR REPLACE INTO journal_preferences VALUES(1,?,?,?)",
        arrayOf<Any>(p.theme,p.celebration,if(p.motion)1 else 0)) }

    companion object {
        private val word = Regex("[\\p{L}\\p{N}]+")
        private val common = setOf("a","an","the","i","me","my","we","is","it","in","on","to","of","at","what","when","was","did","do","you","and","for","with","about","journal","entry","remember","that")
        private fun terms(text: String) = word.findAll(text.lowercase(java.util.Locale.ROOT)).map { it.value }.filter { it !in common }.toSet()
        /** Preserve every non-whitespace character, including surrogate pairs, across bounded passages. */
        fun passages(text: String, max: Int): List<String> = buildList {
            var start=0
            while (start < text.length) {
                var end=minOf(start+max,text.length)
                if(end < text.length && text[end].isLowSurrogate()) end--
                if(end < text.length) {
                    val split=text.lastIndexOfAny(charArrayOf('\n','.','?','!',' '),end-1)
                    if(split >= start+max/2) end=split+1
                }
                val piece=text.substring(start,end).trim()
                if(piece.isNotEmpty()) add(piece)
                start=end
            }
        }
    }
}
