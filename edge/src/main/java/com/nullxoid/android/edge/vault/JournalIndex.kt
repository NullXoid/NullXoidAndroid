package com.nullxoid.android.edge.vault

import android.icu.lang.UCharacter
import android.icu.util.VersionInfo
import android.os.Build
import android.os.CancellationSignal
import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.text.Normalizer
import java.util.Locale

/** These are vault schema objects. Never place a title, search key or position in preferences. */
internal val browseSchema = linkedMapOf(
    "journal_index_format" to "CREATE TABLE journal_index_format(slot INTEGER PRIMARY KEY CHECK(slot=1),format TEXT NOT NULL)",
    "journal_order" to "CREATE TABLE journal_order(entry TEXT PRIMARY KEY NOT NULL REFERENCES journal(entry) ON DELETE CASCADE,section INTEGER NOT NULL CHECK(section BETWEEN 0 AND 28),sort_key TEXT NOT NULL,title_fold TEXT,body_fold TEXT,star_fold TEXT,description_fold TEXT)",
    "journal_created" to "CREATE INDEX journal_created ON journal(created DESC,entry)",
    "journal_alphabet" to "CREATE INDEX journal_alphabet ON journal_order(section,sort_key,entry)",
    "stars_day" to "CREATE INDEX stars_day ON stars(day,entry)",
    "grants_entry" to "CREATE INDEX grants_entry ON grants(entry)",
    "journal_future" to "CREATE INDEX journal_future ON journal(created DESC,entry) WHERE recall=1",
    "sources_entry" to "CREATE INDEX sources_entry ON sources(entry,message)",
    "saved_sources_source" to "CREATE INDEX saved_sources_source ON saved_sources(source,copy)"
)

internal data class TitleOrder(val section: Int, val key: String)

/** Version-one ordering policy, introduced with the schema 6 browsing indexes. SQLite BINARY compares the normalized UTF-8 key, then stable ID. */
internal object JournalIndex {
    // Android supplies the Unicode normalization and casing tables. A device update or
    // portable restore onto a different version must derive keys using the receiving platform.
    private val currentFormat = "1/${Build.VERSION.SDK_INT}/${VersionInfo.ICU_VERSION}/${UCharacter.getUnicodeVersion()}"
    private val knownFormat = Regex("""1/[0-9]{1,6}/[0-9]{1,4}(?:[.][0-9]{1,4}){1,3}/[0-9]{1,4}(?:[.][0-9]{1,4}){1,3}""")

    fun recordFormat(db: SQLiteDatabase) {
        db.execSQL("INSERT OR REPLACE INTO journal_index_format VALUES(1,?)", arrayOf(currentFormat))
    }

    fun needsRebuild(db: SQLiteDatabase, signal: CancellationSignal): Boolean =
        db.rawQuery("""SELECT format FROM journal_index_format WHERE slot=1 AND typeof(format)='text'
            AND length(CAST(format AS BLOB))<=64""", emptyArray<String>(), signal).use { c ->
            check(c.moveToFirst()) { "Missing journal index format" }
            val saved = c.getString(0)
            check(knownFormat.matches(saved)) { "Unknown journal index format" }
            saved != currentFormat
        }

    fun titleOrder(title: String): TitleOrder {
        val trimmed = title.trim { it.isWhitespace() || Character.isSpaceChar(it) }
        if (trimmed.isEmpty()) return TitleOrder(28, "")
        val decomposed = Normalizer.normalize(trimmed, Normalizer.Form.NFKD).lowercase(Locale.ROOT)
        val key = buildString {
            var latin = false
            var index = 0
            while (index < decomposed.length) {
                val cp = decomposed.codePointAt(index)
                index += Character.charCount(cp)
                val mark = when (Character.getType(cp)) {
                    Character.NON_SPACING_MARK.toInt(), Character.COMBINING_SPACING_MARK.toInt(),
                    Character.ENCLOSING_MARK.toInt() -> true
                    else -> false
                }
                if (!(latin && mark)) appendCodePoint(cp)
                if (!mark) latin = Character.UnicodeScript.of(cp) == Character.UnicodeScript.LATIN
            }
        }
        val first = key.codePointAt(0)
        val section = when {
            first in 'a'.code..'z'.code -> first - 'a'.code
            Character.isDigit(first) -> 26
            else -> 27
        }
        return TitleOrder(section, key)
    }

    // Comparable to String.equalsIgnoreCase: Unicode simple folding preserves accents and
    // never inserts a word boundary. Search treats %, _, and SQL punctuation as ordinary text.
    private fun fold(cp: Int) = Character.toLowerCase(Character.toUpperCase(cp))

    fun searchKey(text: String): String = buildString(text.length) {
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            appendCodePoint(fold(cp))
            i += Character.charCount(cp)
        }
    }

    // SQLCipher's built-in lower() handles ASCII. Store a folded copy only for fields that
    // need Unicode casing beyond that. The optional copies have the same encryption as originals.
    private fun unicodeFold(text: String?): String? {
        if (text == null) return null
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            if (cp > 127 && fold(cp) != cp) return searchKey(text)
            i += Character.charCount(cp)
        }
        return null
    }

    fun writeEntry(db: SQLiteDatabase, id: String, title: String, body: String) {
        val order = titleOrder(title)
        db.execSQL("""INSERT INTO journal_order(entry,section,sort_key,title_fold,body_fold) VALUES(?,?,?,?,?)
            ON CONFLICT(entry) DO UPDATE SET section=excluded.section,sort_key=excluded.sort_key,
                title_fold=excluded.title_fold,body_fold=excluded.body_fold""",
            arrayOf<Any?>(id, order.section, order.key, unicodeFold(title), unicodeFold(body)))
    }

    fun writeStar(db: SQLiteDatabase, id: String, title: String?, description: String?) {
        db.execSQL("UPDATE journal_order SET star_fold=?,description_fold=? WHERE entry=?",
            arrayOf(unicodeFold(title), unicodeFold(description), id))
    }

    /**
     * Only migration and authenticated archive validation read the corpus here. Use keyset
     * batches, release each cursor, and check cancellation while rebuilding or comparing keys.
     * Normal vault opening at the current schema reads just the small sqlite_master contract.
     */
    fun walk(db: SQLiteDatabase, signal: CancellationSignal, rebuild: Boolean) {
        var after = ""
        val extra = if (rebuild) "" else ",o.entry,o.section,o.sort_key,o.title_fold,o.body_fold,o.star_fold,o.description_fold"
        val related = if (rebuild) "" else " LEFT JOIN journal_order o ON o.entry=j.entry"
        val sql = """SELECT j.entry,j.title,e.body,s.title,s.description$extra
            FROM journal j JOIN entries e ON e.id=j.entry LEFT JOIN stars s ON s.entry=j.entry$related
            WHERE j.entry>? ORDER BY j.entry LIMIT 16"""
        while (true) {
            signal.throwIfCanceled()
            var seen = 0
            db.rawQuery(sql, arrayOf(after), signal).use { c ->
                while (c.moveToNext()) {
                    signal.throwIfCanceled()
                    val id = c.getString(0)
                    val title = c.getString(1)
                    val body = c.getString(2)
                    val milestone = if (c.isNull(3)) null else c.getString(3)
                    val description = if (c.isNull(4)) null else c.getString(4)
                    if (rebuild) {
                        writeEntry(db, id, title, body)
                        if (milestone != null) writeStar(db, id, milestone, description)
                    } else {
                        val order = titleOrder(title)
                        val valid = !c.isNull(5) && c.getInt(6) == order.section && c.getString(7) == order.key &&
                            c.getString(8) == unicodeFold(title) && c.getString(9) == unicodeFold(body) &&
                            c.getString(10) == unicodeFold(milestone) && c.getString(11) == unicodeFold(description)
                        check(valid) { "Journal index differs from the saved records" }
                    }
                    after = id
                    seen++
                }
            }
            if (seen < 16) break
        }
    }
}
