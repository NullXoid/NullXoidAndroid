package com.nullxoid.android.edge.vault

import android.app.KeyguardManager
import android.content.Context
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import net.zetetic.database.sqlcipher.SQLiteDatabase
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.LinkOption
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory

/**
 * Run with checks/vault-device-check.sh. Each named test runs in its own instrumentation
 * invocation. Transfer files exist only in the private data of an isolated synthetic test app.
 */
@RunWith(AndroidJUnit4::class)
class VaultDeviceChecks {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext.also {
        check(it.packageName == "com.nullxoid.android.edge.testbuild") { "Disposable test ID required" }
    }
    private val root get() = File(context.noBackupFilesDir, "ci-vault")
    private val transfer get() = File(context.filesDir, "ci-transfer").apply { mkdirs() }
    private val archive get() = File(transfer, "backup")
    private val secretFile get() = File(transfer, "secret")

    private class Content(secret: ByteArray) {
        private val token = MessageDigest.getInstance("SHA-256").digest(secret)
            .joinToString("") { "%02x".format(it.toInt() and 255) }
        fun marker(kind: String) = "edge-fixture-$kind-$token"
        val initial = marker("before-edit")
        val entry = marker("edited")
        val deleted = marker("deleted")
        val draft = marker("draft")
        val attachmentName = marker("filename")
        val attachment = marker("attachment").toByteArray()
        val conversation = marker("thread")
        val message = marker("message")
        val later = marker("after-restore")
        val migration = marker("migration")
        fun markers() = listOf(initial, entry, deleted, draft, attachmentName,
            marker("attachment"), conversation, message, later, migration)
    }

    private fun randomKey() = ByteArray(32).also(SecureRandom()::nextBytes)

    private fun rejected(reason: String, operation: () -> Unit) {
        try {
            operation()
        } catch (_: Exception) {
            return
        }
        throw AssertionError("Device check failed: $reason")
    }

    private fun open(store: VaultStore, ring: DeviceKeyring) {
        val master = ring.unwrap(store.wrappedKey())
        try { store.open(master) } finally { master.fill(0) }
    }

    private fun populate(store: VaultStore, content: Content) {
        val id = store.saveEntry(null, content.initial)
        check(store.entries().single { it.id == id }.body == content.initial)
        check(store.saveEntry(id, content.entry) == id)
        val deleted = store.saveEntry(null, content.deleted)
        store.deleteEntry(deleted)
        store.saveDraft(content.draft)
        val attachment = store.addAttachment(id, content.attachmentName, content.attachment)
        // Keep the random attachment ID inside the encrypted backup too.
        store.saveEntry(null, "attachment-reference=$attachment")
        store.appendMessage(content.conversation, "user", content.message)
        store.acknowledgeRecovery()
    }

    private fun checkRecords(store: VaultStore, content: Content, expectLater: Boolean = false) {
        val entries = store.entries()
        check(entries.count { it.body == content.entry } == 1)
        check(entries.none { it.body == content.initial || it.body == content.deleted })
        check(entries.any { it.body == content.later } == expectLater)
        check(store.readDraft() == content.draft)
        val ref = entries.single { it.body.startsWith("attachment-reference=") }
            .body.removePrefix("attachment-reference=")
        check(store.attachment(ref).contentEquals(content.attachment))
        check(store.messages(content.conversation) == listOf(content.message))
        check(store.recoveryAcknowledged())
    }

    @Test fun prepareArchive() {
        val store = VaultStore(root)
        check(!store.exists())
        val ring = DeviceKeyring()
        val master = randomKey()
        val secret = VaultArchive.newSecret()
        try {
            val content = Content(secret)
            val keyPatterns = listOf(master, secret, VaultArchive.formatSecret(secret).toByteArray())
            val wrapper = ring.wrapNew(master)
            val appKeys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val key = appKeys.getKey(ring.alias(wrapper), null) as SecretKey
            val info = SecretKeyFactory.getInstance(key.algorithm, "AndroidKeyStore")
                .getKeySpec(key, KeyInfo::class.java) as KeyInfo
            check(info.isUserAuthenticationRequired && info.userAuthenticationValidityDurationSeconds == 60)
            check(info.userAuthenticationType ==
                (KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL))
            store.create(master, wrapper)
            check(wrapper.contentEquals(store.wrappedKey()))
            populate(store, content)
            checkRecords(store, content)
            archive.outputStream().use { destination ->
                var observed = false
                fun observeSnapshot() {
                    if (observed) return
                    check(root.listFiles().orEmpty().any { it.name.startsWith("snapshot-") && it.length() > 0 })
                    scanPrivateFiles(content, keyPatterns)
                    observed = true
                }
                store.backup(object : OutputStream() {
                    override fun write(value: Int) { observeSnapshot(); destination.write(value) }
                    override fun write(bytes: ByteArray, offset: Int, count: Int) {
                        observeSnapshot()
                        destination.write(bytes, offset, count)
                    }
                }, secret)
                check(observed)
            }
            check(archive.length() > 0)
            scanPrivateFiles(content, keyPatterns)
            rejected("broken destination accepted") {
                store.backup(object : OutputStream() {
                    override fun write(value: Int) { throw IOException("Test provider closed") }
                }, secret)
            }
            check(root.listFiles().orEmpty().none { it.name.startsWith("snapshot-") })
            checkRecords(store, content)
            store.close()
            rejected("access after store close") { store.entries() }
            rejected("draft after store close") { store.readDraft() }
            // This file represents the synthetic human-held recovery secret at test boundaries.
            // It is transferred over the local emulator pipe, never an argument or CI output.
            secretFile.writeBytes(secret)
        } finally {
            master.fill(0)
            secret.fill(0)
            store.close()
        }
    }

    @Test fun deviceLockBlocksWrappingKey() {
        val guard = requireNotNull(context.getSystemService(KeyguardManager::class.java))
        check(guard.isDeviceSecure && guard.isDeviceLocked)
        val store = VaultStore(root)
        try {
            val wrapped = store.wrappedKey()
            rejected("device lock allowed unwrapping") { DeviceKeyring().unwrap(wrapped) }
            rejected("device lock revealed private records") { store.entries() }
            check(wrapped.contentEquals(store.wrappedKey()))
        } finally {
            store.close()
        }
    }

    @Test fun reopenAndLoseDeviceWrapper() {
        val secret = secretFile.readBytes()
        val store = VaultStore(root)
        try {
            val ring = DeviceKeyring()
            val content = Content(secret)
            rejected("fresh process accessed a locked database") { store.entries() }
            open(store, ring)
            checkRecords(store, content)
            store.close()
            val wrapped = store.wrappedKey()
            ring.retire(wrapped)
            rejected("deleted device key still opened the wrapper") { ring.unwrap(wrapped) }
            rejected("missing device key exposed a record") { store.entries() }
            check(store.exists() && store.wrappedKey().contentEquals(wrapped))
            scanPrivateFiles(content)
        } finally {
            secret.fill(0)
            store.close()
        }
    }

    @Test fun recoverAfterFreshInstall() {
        val store = VaultStore(root)
        check(!store.exists())
        val appKeys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        check(appKeys.aliases().toList().none { it.startsWith("nullxoid.edge.vault.") })
        val secret = secretFile.readBytes()
        try {
            val content = Content(secret)
            val ring = DeviceKeyring()
            archive.inputStream().use { input ->
                store.restore(input, secret, { master ->
                    check(!store.exists() && root.listFiles().orEmpty().any {
                        it.isDirectory && File(it, "vault.db").length() > 0
                    })
                    scanPrivateFiles(content, listOf(master))
                    ring.wrapNew(master)
                })
            }
            checkRecords(store, content)
            store.close()
            open(store, ring)
            val goodWrapper = store.wrappedKey()
            val liveFiles = root.list()!!.toSet()
            store.saveEntry(null, content.later)
            val bytes = archive.readBytes()
            fun invalid(input: ByteArray, recovery: ByteArray) {
                rejected("invalid archive accepted") {
                    store.restore(ByteArrayInputStream(input), recovery, ring::wrapNew)
                }
                check(store.wrappedKey().contentEquals(goodWrapper))
                check(root.list()!!.toSet() == liveFiles)
                checkRecords(store, content, expectLater = true)
            }
            val wrong = VaultArchive.newSecret()
            try { invalid(bytes, wrong) } finally { wrong.fill(0) }
            val changed = bytes.clone()
            changed[changed.size / 2] = (changed[changed.size / 2].toInt() xor 1).toByte()
            invalid(changed, secret)
            invalid(bytes.copyOf(bytes.size - 7), secret)
            invalid(bytes + 0x7f.toByte(), secret)
            var stagedKey: ByteArray? = null
            try {
                rejected("cancelled restore committed") {
                    archive.inputStream().use {
                        store.restore(it, secret, { key -> ring.wrapNew(key).also { stagedKey = it } }) {
                            throw IllegalStateException("test lock happened before commit")
                        }
                    }
                }
            } finally {
                stagedKey?.let(ring::retire)
            }
            check(store.wrappedKey().contentEquals(goodWrapper))
            check(root.list()!!.toSet() == liveFiles)
            checkRecords(store, content, expectLater = true)
            var lockedDuringRead = false
            archive.inputStream().use { source ->
                val interrupted = object : FilterInputStream(source) {
                    private fun lockWhileReading() {
                        if (!lockedDuringRead) {
                            lockedDuringRead = true
                            store.close()
                        }
                    }
                    override fun read(): Int = super.read().also { lockWhileReading() }
                    override fun read(bytes: ByteArray, offset: Int, count: Int): Int =
                        super.read(bytes, offset, count).also { lockWhileReading() }
                }
                rejected("lock during streamed import replaced the vault") {
                    store.restore(interrupted, secret, ring::wrapNew)
                }
            }
            check(lockedDuringRead && store.wrappedKey().contentEquals(goodWrapper))
            check(root.list()!!.toSet() == liveFiles)
            rejected("interrupted import left the vault open") { store.entries() }
            open(store, ring)
            checkRecords(store, content, expectLater = true)
            scanPrivateFiles(content)
        } finally {
            secret.fill(0)
            store.close()
        }
    }

    @Test fun reopenRestoredAfterProcessDeath() {
        val store = VaultStore(root)
        val secret = secretFile.readBytes()
        try {
            val content = Content(secret)
            rejected("restored fresh process accessed locked draft") { store.readDraft() }
            open(store, DeviceKeyring())
            checkRecords(store, content, expectLater = true)
            store.close()
            scanPrivateFiles(content)
        } finally {
            store.close()
            secret.fill(0)
        }
    }

    @Test fun migrateRealV1AndRejectCorruptDatabase() {
        val secret = secretFile.readBytes()
        val content = Content(secret)
        val migrationRoot = File(context.noBackupFilesDir, "ci-schema")
        val store = VaultStore(migrationRoot)
        val ring = DeviceKeyring()
        val master = randomKey()
        try {
            store.create(master, ring.wrapNew(master))
            val id = store.saveEntry(null, content.migration)
            store.close()
            val generation = File(migrationRoot, "current").readText().trim()
            val database = File(File(migrationRoot, generation), "vault.db")
            check(database.isFile && database.canonicalFile.parentFile?.parentFile == migrationRoot.canonicalFile)
            val flags = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            SQLiteDatabase.openDatabase(database.path, master, null, flags, null, null).use { legacy ->
                // Deliberately materialize the real v1 table layout in this isolated fixture.
                legacy.execSQL("DROP INDEX entries_modified")
                for (name in listOf("drafts", "attachments", "messages", "settings")) {
                    legacy.execSQL("DROP TABLE $name")
                }
                legacy.execSQL("PRAGMA user_version=1")
                legacy.rawQuery("PRAGMA journal_mode=DELETE", emptyArray<String>()).use {
                    check(it.moveToFirst() && it.getString(0).equals("delete", ignoreCase = true))
                }
                legacy.beginTransaction()
                try {
                    legacy.execSQL("UPDATE entries SET body=? WHERE id=?", arrayOf(content.draft, id))
                    check(File(database.path + "-journal").isFile) { "Rollback journal was not observed" }
                    scanPrivateFiles(content)
                } finally {
                    legacy.endTransaction() // rolls back the synthetic draft
                }
            }
            open(store, ring)
            check(store.entries().single { it.id == id }.body == content.migration)
            store.saveDraft(content.draft)
            store.appendMessage(content.conversation, "user", content.message)
            store.close()
            open(store, ring)
            check(store.readDraft() == content.draft)
            check(store.messages(content.conversation) == listOf(content.message))
            store.close()
            RandomAccessFile(database, "rw").use { file ->
                val original = file.read()
                check(original >= 0)
                file.seek(0)
                file.write(original xor 1)
            }
            val damaged = MessageDigest.getInstance("SHA-256").digest(database.readBytes())
            rejected("corrupt database opened") { open(store, ring) }
            check(store.exists() && database.isFile)
            check(damaged.contentEquals(MessageDigest.getInstance("SHA-256").digest(database.readBytes())))
            rejected("corrupt database fell back to readable storage") { store.entries() }
            scanPrivateFiles(content)
        } finally {
            store.close()
            master.fill(0)
            secret.fill(0)
        }
    }

    @Test fun nativePromptAndScreenLock() {
        val secret = secretFile.readBytes()
        val credential = File(transfer, "credential")
        try {
            val content = Content(secret)
            verifyPromptAndLock(context, credential, content.entry, content.draft)
            scanPrivateFiles(content)
        } finally {
            secret.fill(0)
            credential.delete()
        }
    }

    /** Scan actual sampled file bytes, including files spanning two read buffers. */
    private fun scanPrivateFiles(content: Content, privateKeys: List<ByteArray> = emptyList()) {
        val markers = content.markers()
        val needles = markers.flatMap { marker ->
            listOf(Charsets.UTF_8, Charsets.UTF_16LE, Charsets.UTF_16BE).map {
                marker.toByteArray(it).toString(Charsets.ISO_8859_1)
            }
        } + privateKeys.flatMap { value ->
            listOf(value, Base64.getEncoder().encode(value)).map { it.toString(Charsets.ISO_8859_1) }
        }
        val overlap = needles.maxOf { it.length } - 1
        val buffer = ByteArray(65536)
        Files.walk(context.dataDir.toPath()).use { paths ->
            val regular = paths.iterator()
            while (regular.hasNext()) {
                val path = regular.next()
                check(markers.none(path.toString()::contains)) { "Plaintext detected in private path name" }
                if (!Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) continue
                path.toFile().inputStream().use { input ->
                    var tail = ""
                    while (true) {
                        val size = input.read(buffer)
                        if (size < 0) break
                        check(size > 0)
                        val block = tail + String(buffer, 0, size, Charsets.ISO_8859_1)
                        check(needles.none(block::contains)) { "Plaintext detected in private file scan" }
                        tail = block.takeLast(overlap)
                    }
                }
            }
        }
    }
}
