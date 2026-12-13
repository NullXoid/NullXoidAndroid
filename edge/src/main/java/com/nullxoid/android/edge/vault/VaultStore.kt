package com.nullxoid.android.edge.vault

import android.system.Os
import android.system.OsConstants
import android.os.CancellationSignal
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
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicLong

data class VaultEntry(val id: String, val body: String)
data class VaultMessage(val role: String, val body: String)

/** One worker-side store per app-private vault directory. All record data lives inside SQLCipher. */
class VaultStore(val root: File) {
    private class OpenVault(val directory: File, val key: ByteArray, val db: SQLiteDatabase) {
        fun close() {
            try { db.close() } finally { key.fill(0) }
        }
    }

    private val pointer = File(root, "current")
    private val inUse = mutableSetOf<File>()
    private var active: OpenVault? = null
    private val epoch = AtomicLong()
    private val validations = CopyOnWriteArraySet<CancellationSignal>()
    private var revision = 0L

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

    @Synchronized fun entries(): List<VaultEntry> {
        val result = mutableListOf<VaultEntry>()
        database().rawQuery("SELECT id,body FROM entries ORDER BY modified DESC,id", emptyArray<String>()).use { c ->
            while (c.moveToNext()) result += VaultEntry(c.getString(0), c.getString(1))
        }
        return result
    }

    @Synchronized fun saveEntry(id: String?, body: String): String = writeEntry(id, body, false)

    /** Commit an editor draft and its entry together, including when creating an entry. */
    @Synchronized fun commitEntry(id: String?, body: String): String = writeEntry(id, body, true)

    private fun writeEntry(id: String?, body: String, clearDraft: Boolean): String {
        require(body.isNotBlank() && fits(body, MAX_ENTRY_BYTES))
        val db = database()
        val recordId = id ?: UUID.randomUUID().toString()
        tx(db) {
            if (id == null) {
                check(number(db, "SELECT count(*) FROM entries") < MAX_ENTRIES) { "Entry limit reached" }
                db.execSQL("INSERT INTO entries(id,body,modified) VALUES(?,?,?)",
                    arrayOf<Any>(recordId, body, System.currentTimeMillis()))
            } else {
                db.compileStatement("UPDATE entries SET body=?,modified=? WHERE id=?").use { statement ->
                    statement.bindString(1, body)
                    statement.bindLong(2, System.currentTimeMillis())
                    statement.bindString(3, id)
                    check(statement.executeUpdateDelete() == 1) { "Entry no longer exists" }
                }
            }
            if (clearDraft) db.execSQL("DELETE FROM drafts")
        }
        revision++
        return recordId
    }

    @Synchronized fun deleteEntry(id: String) {
        if (database().delete("entries", "id=?", arrayOf(id)) != 0) revision++
    }

    @Synchronized fun deleteEditedEntry(id: String) {
        val db = database()
        tx(db) {
            db.delete("entries", "id=?", arrayOf(id))
            db.execSQL("DELETE FROM drafts")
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

    /** Copy a quiescent SQLCipher file under the store lock. Provider I/O happens outside it. */
    fun backup(out: OutputStream, secret: ByteArray) {
        val snapshot: File
        val master: ByteArray
        val ticket: Long
        synchronized(this) {
            val vault = checkNotNull(active) { "Vault locked" }
            ticket = epoch.get()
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
            prepareSchema(db, fresh)
            if (validation != null) {
                db.rawQuery("PRAGMA integrity_check(1)", emptyArray<String>(), validation).use {
                    check(it.moveToFirst() && it.getString(0) == "ok") { "Vault integrity failed" }
                }
                db.rawQuery("PRAGMA foreign_key_check", emptyArray<String>(), validation).use {
                    check(!it.moveToFirst()) { "Invalid vault references" }
                }
                validateRecordLimits(db, validation)
            }
            return OpenVault(dir, key, db)
        } catch (error: Throwable) {
            try { opened?.close() } finally { key.fill(0) }
            throw error
        }
    }

    private fun prepareSchema(db: SQLiteDatabase, fresh: Boolean) {
        if (fresh) {
            tx(db) {
                db.execSQL("PRAGMA application_id=$APPLICATION_ID")
                SCHEMA.values.forEach { db.execSQL(it) }
                db.version = 2
            }
        } else {
            check(number(db, "PRAGMA application_id") == APPLICATION_ID.toLong()) { "Unknown database type" }
            when (db.version) {
                1 -> tx(db) {
                    verifySchema(db, mapOf("entries" to ENTRY_SCHEMA))
                    SCHEMA.filterKeys { it != "entries" }.values.forEach { db.execSQL(it) }
                    db.version = 2
                }
                2 -> Unit
                else -> throw IOException("Unsupported vault schema")
            }
        }
        verifySchema(db, SCHEMA)
    }

    private fun verifySchema(db: SQLiteDatabase, expected: Map<String, String>) {
        val found = mutableMapOf<String, String>()
        db.rawQuery("SELECT name,sql FROM sqlite_master WHERE substr(name,1,7) <> 'sqlite_' LIMIT 16",
            emptyArray<String>()).use { c ->
            while (c.moveToNext()) found[c.getString(0)] = c.getString(1)
        }
        check(found == expected) { "Unexpected vault schema" }
    }

    private fun validateRecordLimits(db: SQLiteDatabase, signal: CancellationSignal) {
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
            LIMIT 1
        """.trimIndent()
        db.rawQuery(oversized, emptyArray<String>(), signal).use {
            check(!it.moveToFirst()) { "Unsupported vault records" }
        }
    }

    private fun value(db: SQLiteDatabase, sql: String): String =
        db.rawQuery(sql, emptyArray<String>()).use { c -> check(c.moveToFirst()); c.getString(0) }

    private fun number(db: SQLiteDatabase, sql: String): Long =
        db.rawQuery(sql, emptyArray<String>()).use { c -> check(c.moveToFirst()); c.getLong(0) }

    private inline fun tx(db: SQLiteDatabase, operation: () -> Unit) {
        db.beginTransaction()
        try { operation(); db.setTransactionSuccessful() } finally { db.endTransaction() }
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
        private const val MAX_DB_BYTES = 256L * 1024 * 1024
        private const val MAX_ENTRIES = 256
        const val MAX_ENTRY_BYTES = 65536
        const val MAX_DRAFT_BYTES = 6 * MAX_ENTRY_BYTES + 1024
        const val MAX_ATTACHMENT_BYTES = 8 * 1024 * 1024
        private val GENERATION = Regex("v-[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
        // The library's default corruption handler deletes files. Preserve evidence and recovery options.
        private val PRESERVE_CORRUPTION = DatabaseErrorHandler { _, failure -> throw failure }
        private const val ENTRY_SCHEMA = "CREATE TABLE entries(id TEXT PRIMARY KEY NOT NULL, body TEXT NOT NULL, modified INTEGER NOT NULL)"
        private val SCHEMA = linkedMapOf(
            "entries" to ENTRY_SCHEMA,
            "drafts" to "CREATE TABLE drafts(slot INTEGER PRIMARY KEY CHECK(slot=1),body TEXT NOT NULL)",
            "attachments" to "CREATE TABLE attachments(id TEXT PRIMARY KEY NOT NULL,entry_id TEXT NOT NULL REFERENCES entries(id) ON DELETE CASCADE,name TEXT NOT NULL,payload BLOB NOT NULL)",
            "messages" to "CREATE TABLE messages(sequence INTEGER PRIMARY KEY,conversation_id TEXT NOT NULL,role TEXT NOT NULL CHECK(role IN ('user','assistant')),body TEXT NOT NULL)",
            "settings" to "CREATE TABLE settings(name TEXT PRIMARY KEY NOT NULL CHECK(name='recovery_ack'))",
            "entries_modified" to "CREATE INDEX entries_modified ON entries(modified DESC,id)",
            "attachments_entry" to "CREATE INDEX attachments_entry ON attachments(entry_id)",
            "messages_conversation" to "CREATE INDEX messages_conversation ON messages(conversation_id,sequence)",
        )
    }
}
