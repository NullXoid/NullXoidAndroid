package com.nullxoid.android.edge.vault

import android.app.KeyguardManager
import android.content.Context
import android.os.CancellationSignal
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nullxoid.android.edge.EdgeApplication
import com.nullxoid.android.edge.memory.*
import com.nullxoid.android.edge.organize.*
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
import java.time.LocalDate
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
        val chat = store.chatPage()
        store.chatDraft(chat.id, content.message) { it() }
        store.sendChatDraft(chat.id, content.message) { it() }
        store.saveChatAnswer(chat.id, content.entry) { it() }
        store.chatDraft(chat.id, content.draft) { it() }
        store.acknowledgeRecovery()
        val marker = store.commitEntry(null,content.migration,"Synthetic milestone")
        store.journalWrite {
            it.policy(marker,true)
            it.star(marker,content.migration,1700000000000L,"Verified synthetic record")
            it.outline(marker,2,Outline(content.migration,1,1,true))
            it.preferences(JournalPrefs("Light","Quiet",false))
        }
        store.saveDraft(content.draft)
    }

    private fun checkV2Records(store: VaultStore, content: Content, expectLater: Boolean = false) {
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

    private fun checkRecords(store: VaultStore, content: Content, expectLater: Boolean = false) {
        checkV2Records(store, content, expectLater)
        val milestone=store.entries().single { it.title=="Synthetic milestone" }
        check(milestone.star?.title==content.migration && milestone.star?.day==1700000000000L)
        check(milestone.recall && milestone.outline==Outline(content.migration,1,1,true))
        check(store.readJournal { it.preferences() }==JournalPrefs("Light","Quiet",false))
        val chat = store.chatPage()
        check(chat.draft == content.draft && chat.messages ==
            listOf(VaultMessage("user", content.message), VaultMessage("assistant", content.entry)))
    }

    // This instrumentation file also compiles against the unmodified 0.6.0 app in CI.
    // PlanItem equality on the candidate checks that legacy rows gained no time or links.
    private val plannerDay = LocalDate.of(2026, 4, 15)
    private val legacyTask = PlanItem(plannerDay, "Enclosure", task=true, id="fixture-task")
    private val legacyActivity = PlanItem(plannerDay, "Measure", start=540, end=600,
        done=true, id="fixture-activity")
    private val originalThought = "Maybe we should try cedar. What about pine?"

    private fun populateSchema12(store: VaultStore) {
        val id = store.saveEntry(null,originalThought) // must leave the independent draft intact
        val source = Source.Entry(id,1)
        fun read() = store.readOrganization(source,OutputMode.SUMMARY)
        fun write(change: Change) = store.changeOrganization(read(),change) { it() }
        val cards = ReviewPlan.excerpts(read().input)
        check(cards.size == 2)
        write(Change.Stage(cards,cards.size))
        write(Change.Decide(setOf(1,2),Choice.KEEP))
        write(Change.Accept)
        write(Change.Reopen)
        write(Change.Edit(1,unclassified,"Check the cedar sample"))
        fun memory(change: MemoryChange) = store.changeMemory(store.memorySnapshot(),change) { it() }
        memory(MemoryChange.Switch(true))
        val fact = Proposal("project_code","HARBOR-573",MemorySource.Manual,MemoryScope.AllChats)
        memory(MemoryChange.Save(fact,Category.PROJECTS,Approval.SAVE_ACROSS_CHATS,null))
        store.writePlan(legacyTask,false) { it() }
        store.writePlan(legacyActivity,false) { it() }
    }

    private fun verifySchema12Records(store: VaultStore, restored: Boolean) {
        val entries = store.entries()
        check(entries.single { it.recall }.title == "Synthetic milestone")
        val original = entries.single { it.body == originalThought }
        check(!original.recall)
        val view = store.readOrganization(Source.Entry(original.id,1),OutputMode.SUMMARY)
        check(view.input.bodies.single() == originalThought)
        val saved = checkNotNull(view.saved)
        val draft = checkNotNull(view.draft)
        check(saved.kept == 2 && saved.remaining == 0 && saved.cards.first().wording == null)
        check(draft.remaining == 1 && draft.cards.first().wording == "Check the cedar sample")
        val memory = store.memorySnapshot()
        // Restore pauses memory until fresh consent. An in-place upgrade preserves the switch.
        check(memory.enabled == !restored)
        val item = memory.items.single()
        check(item.category == Category.PROJECTS && item.revision.fact.value == "HARBOR-573")
        check(item.revision.fact.scope == MemoryScope.AllChats && item.revision.fact.origin == MemorySource.Manual)
        val match = store.memoryForTurn(memory.chat,"What is my project code?")
        if (restored) check(match == null) else check(match?.second?.revision?.fact?.value == "HARBOR-573")
        val plans = store.agenda(plannerDay,CancellationSignal()).items
        check(plans.size == 2 && plans.toSet() == setOf(legacyTask.copy(revision=1),legacyActivity.copy(revision=1)))
    }

    /** Only runs immediately after an in-place update on a disposable emulator. */
    @Test fun upgradeExistingV2WithoutRestore() = verifyInstalledUpgrade(2)
    @Test fun upgradeExistingV3WithoutRestore() = verifyInstalledUpgrade(3)
    @Test fun upgradeExistingV5WithoutRestore() = verifyInstalledUpgrade(5)
    @Test fun upgradeExistingV7WithoutRestore() = verifyInstalledUpgrade(7)
    @Test fun upgradeExistingV16WithoutRestore() = verifyInstalledUpgrade(16)
    @Test fun upgradeExistingV15WithoutRestore() = verifyInstalledUpgrade(15)
    @Test fun upgradeExistingV14WithoutRestore() = verifyInstalledUpgrade(14)
    @Test fun upgradeExistingV13WithoutRestore() = verifyInstalledUpgrade(13)
    @Test fun upgradeExistingV12WithoutRestore() = verifyInstalledUpgrade(12)
    private fun verifyInstalledUpgrade(version:Int) {
        val store = VaultStore(root)
        check(store.exists() && !archive.exists())
        val secret = secretFile.readBytes() // derive expected canaries from the original M2 fixture
        val ring = DeviceKeyring()
        val wrapped = store.wrappedKey()
        val originalAlias = ring.alias(wrapped)
        val keystore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        check(keystore.containsAlias(originalAlias))
        val master = ring.unwrap(wrapped)
        try {
            val dir = File(root, File(root, "current").readText().trim())
            val database = File(dir, "vault.db")
            fun schemaVersion(): Int {
                val key = master.clone()
                return try {
                    val flags = SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
                    SQLiteDatabase.openDatabase(database.path, key, null, flags, null, null).use { it.version }
                } finally { key.fill(0) }
            }
            check(schemaVersion() == version) { "Unexpected original schema" }
            rejected("upgraded process opened without authenticating") { store.entries() }
            store.open(master)
            val content = Content(secret)
            if (version >= 5) checkRecords(store, content) else checkV2Records(store, content)
            val migrated = store.chatPage()
            if(version==2) check(migrated.id == content.conversation && migrated.draft.isEmpty() &&
                migrated.messages == listOf(VaultMessage("user", content.message)))
            else if(version==3) check(migrated.draft==content.draft && migrated.messages==listOf(VaultMessage("user",content.message),VaultMessage("assistant",content.entry)))
            if (version < 5) check(store.entries().all { !it.recall && it.date>0 })

            if (version in 12..13) verifySchema12Records(store,restored=false)
            else {
                val memory = store.memorySnapshot()
                check(!memory.enabled && memory.items.isEmpty()) { "Upgrade must leave memory off and empty" }
            }
            store.close()
            check(schemaVersion() == 16) { "Upgrade did not reach the climb schema" }
            check(store.wrappedKey().contentEquals(wrapped)) { "Upgrade changed the vault wrapper" }
            check(keystore.containsAlias(originalAlias) && ring.alias(store.wrappedKey()) == originalAlias)
            open(store, ring)
            if (version in 12..13) {
                checkRecords(store, content)
                verifySchema12Records(store,restored=false)
            } else if (version == 14) {
                checkRecords(store, content)
                val signal = android.os.CancellationSignal()
                val stamp = store.beginSearch(signal)
                val hits = store.search(stamp,signal) {
                    it.batch(SearchText(content.message),SearchSource.MESSAGE,null,3).hits
                }
                check(hits.isNotEmpty())
            } else checkV2Records(store, content)
            scanPrivateFiles(content, listOf(master))
        } finally {
            store.close()
            master.fill(0)
            secret.fill(0)
        }
    }

    @Test fun prepareArchive() = writeFixtureArchive(false)
    @Test fun prepareSchema12Archive() {
        check(context.packageManager.getPackageInfo(context.packageName,0).longVersionCode == 19L)
        writeFixtureArchive(true)
    }
    private fun writeFixtureArchive(schema12: Boolean) {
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
            if (schema12) {
                populateSchema12(store)
                verifySchema12Records(store,restored=false)
            }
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

    @Test fun recoverAfterFreshInstall() = recoverFixture(false)
    @Test fun recoverSchema12AfterFreshInstall() = recoverFixture(true)
    private fun recoverFixture(schema12: Boolean) {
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
            if (schema12) verifySchema12Records(store,restored=true)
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

    @Test fun reopenRestoredAfterProcessDeath() = reopenRestored(false)
    @Test fun reopenRestoredSchema12AfterProcessDeath() = reopenRestored(true)
    private fun reopenRestored(schema12: Boolean) {
        val store = VaultStore(root)
        val secret = secretFile.readBytes()
        try {
            val content = Content(secret)
            rejected("restored fresh process accessed locked draft") { store.readDraft() }
            open(store, DeviceKeyring())
            checkRecords(store, content, expectLater = true)
            if (schema12) verifySchema12Records(store,restored=true)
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
                dropBrowseSchema(legacy)
                (journalSchema + copySchema).keys.reversed().forEach { legacy.execSQL("DROP TABLE $it") }
                legacy.execSQL("DROP INDEX entries_modified")
                for (name in listOf("drafts", "attachments", "messages", "settings", "chats")) {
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

    @Test fun recoverV2ConversationsAndRejectRevokedWrites() {
        val secret = secretFile.readBytes()
        val master = randomKey()
        val content = Content(secret)
        val legacyRoot = File(context.noBackupFilesDir, "ci-v2")
        val store = VaultStore(legacyRoot)
        val target = VaultStore(File(context.noBackupFilesDir, "ci-v2-restored"))
        try {
            val ring = DeviceKeyring()
            store.create(master, ring.wrapNew(master))
            store.appendMessage(content.conversation, "user", content.message)
            store.appendMessage(content.message, "user", content.initial)
            store.saveDraft(content.draft)
            store.close()
            val dir = File(legacyRoot, File(legacyRoot, "current").readText().trim())
            val database = File(dir, "vault.db")
            val flags = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS
            SQLiteDatabase.openDatabase(database.path, master, null, flags, null, null).use { db ->
                dropBrowseSchema(db)
                (journalSchema + copySchema).keys.reversed().forEach { db.execSQL("DROP TABLE $it") }
                db.execSQL("DROP TABLE chats")
                db.execSQL("PRAGMA user_version=2")
            }
            // Export a genuine encrypted v2 file without opening/upgrading it in a newer store.
            val backup = File(context.noBackupFilesDir, "ci-v2-archive")
            backup.outputStream().use { VaultArchive.write(it, secret, master, database) }
            backup.inputStream().use { target.restore(it, secret, ring::wrapNew) }
            check(target.readDraft() == content.draft)
            val newer = target.chatPage()
            check(newer.id == content.message && newer.messages == listOf(VaultMessage("user", content.initial)))
            target.selectChat(requireNotNull(newer.previous))
            val older = target.chatPage()
            check(older.id == content.conversation && older.messages == listOf(VaultMessage("user", content.message)))
            target.chatDraft(older.id, content.draft) { it() }
            target.selectChat(newer.number)
            check(target.chatPage().draft.isEmpty())
            target.selectChat(older.number)
            check(target.chatPage().draft == content.draft)
            rejected("mismatched chat draft sent") { target.sendChatDraft(older.id, content.entry) { it() } }
            rejected("revoked private send committed") {
                target.sendChatDraft(older.id, content.draft) { throw IllegalStateException("test lock") }
            }
            check(target.chatPage().let { it.draft == content.draft && it.messages == older.messages })
            target.sendChatDraft(older.id, content.draft) { it() }
            rejected("duplicate send committed") { target.sendChatDraft(older.id, content.draft) { it() } }
            rejected("revoked model callback committed") {
                target.saveChatAnswer(older.id, content.entry) { throw IllegalStateException("test lock") }
            }
            check(target.chatPage().let { it.draft.isEmpty() && it.total == 2 })
            target.saveChatAnswer(older.id, content.entry) { it() }
            target.close()
            open(target, ring)
            check(target.chatPage().messages == older.messages +
                listOf(VaultMessage("user", content.draft), VaultMessage("assistant", content.entry)))
            scanPrivateFiles(content, listOf(master))
        } finally {
            store.close()
            target.close()
            master.fill(0)
            secret.fill(0)
        }
    }

    @Test fun upgradePrototypeV3WithOriginalKey() {
        val dir=File(context.noBackupFilesDir,"v3-journal-check")
        val store=VaultStore(dir)
        val ring=DeviceKeyring()
        val key=randomKey()
        try {
            store.create(key,ring.wrapNew(key))
            val id=store.saveEntry(null,"Existing encrypted journal text")
            val chat=store.chatPage().id
            store.appendMessage(chat,"user","Old conversation")
            store.saveDraft(NoteDraft(id,"Original protected draft").encode())
            store.acknowledgeRecovery()
            val wrapper=store.wrappedKey()
            store.close()
            val database=File(File(dir,File(dir,"current").readText()),"vault.db")
            SQLiteDatabase.openDatabase(database.path,key,null,SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS,null,null).use { v3 ->
                dropBrowseSchema(v3)
                (journalSchema+copySchema).keys.reversed().forEach { v3.execSQL("DROP TABLE $it") }
                v3.version=3
            }
            open(store,ring)
            check(store.wrappedKey().contentEquals(wrapper))
            val e=store.entries().single()
            check(e.id==id && e.body=="Existing encrypted journal text" && e.title.isEmpty() && !e.recall && e.date>0L)
            check(store.chatPage().id==chat && store.messages(chat)==listOf("Old conversation"))
            check(NoteDraft.decode(store.readDraft()).body=="Original protected draft")
            check(store.readJournal {it.recall(chat,"encrypted")}.isEmpty())
        } finally {store.close();key.fill(0)}
    }

    @Test fun journalPermissionsCorrectionsAndMilestones() {
        val store=VaultStore(File(context.noBackupFilesDir,"ci-journal"))
        val key=randomKey()
        val ring=DeviceKeyring()
        try {
            store.create(key,ring.wrapNew(key))
            val longText="Beginning of the footbridge. "+"First walk. ".repeat(1000)+"MIDDLE cedar. "+
                "Second walk. ".repeat(1000)+"END finished bridge."
            val id=store.commitEntry(null,longText,"Cedar walk")
            val secret=store.commitEntry(null,"Private footbridge material is gold","Closed notebook")
            val chat=store.chatPage().id
            fun hits(q:String)=store.readJournal { it.recall(chat,q) }
            check(hits("footbridge").isEmpty())
            store.journalWrite { it.grant(chat,id) }
            check(store.entries().single { it.id==id }.conversations==listOf(1L))
            val scoped=hits("finished")
            check(scoped.single().id==id && "END" in scoped.single().text)
            store.newChat()
            val second=store.chatPage().id
            check(store.readJournal { it.recall(second,"footbridge") }.isEmpty())
            store.selectChat(1)
            store.saveChatAnswer(chat,"The bridge is complete.",scoped) { it() }
            val answer=store.chatPage().messages.last()
            check(answer.sources==listOf(id) && store.modelHistory(chat).isEmpty())
            store.saveAnswerAsEntry(chat,answer)
            store.journalWrite { it.star(id,"Finished bridge",1700000000000L,"First crossing") }
            val starId=store.entries().single { it.id==id }.star!!.id
            store.journalWrite { it.star(id,"Bridge ready",1710000000000L,"Edited");it.outline(id,1,Outline("Draft",2,2,false)) }
            check(store.entries().single { it.id==id }.star!!.id==starId)
            store.commitEntry(id,"Changed material to birch.","Corrected bridge")
            check(store.chatPage().messages.isEmpty() && store.entries().none { it.body==answer.body })
            check(store.entries().single { it.id==id }.outline==null)
            rejected("stale answer after correction") {store.saveChatAnswer(chat,"stale",scoped) {it()}}
            rejected("stale organization after correction") {store.journalWrite {it.outline(id,1,Outline("stale",1,1,false))}}
            store.journalWrite { it.policy(id,true) }
            check(store.readJournal { it.recall(second,"birch") }.single().id==id)
            check(hits("footbridge").none { it.id==secret })
            val fresh=hits("birch")
            store.saveChatAnswer(chat,"Birch.",fresh) {it()}
            store.journalWrite { it.policy(id,false);it.removeStar(id) }
            check(hits("birch").isEmpty() && store.chatPage().messages.isEmpty() && store.entries().single {it.id==id}.conversations.isEmpty())
            rejected("revoked result") {store.saveChatAnswer(chat,"stale",fresh) {it()}}
            store.journalWrite { it.grant(chat,id) }
            store.saveChatAnswer(chat,"Birch again.",hits("birch")) {it()}
            store.journalWrite { it.grant(chat,null) }
            check(store.chatPage().messages.isEmpty())
            store.deleteEntry(id)
            check(store.entries().none { it.id==id } && store.entries().any { it.id==secret })
            rejected("deleted entry recreated by background job") {store.journalWrite {it.outline(id,1,Outline("late",1,1,false))}}
            val reading=Reading(Source.Entry("fixture",1),listOf(longText))
            val parts=Ranges.plan(reading).map(reading::quote)
            check(parts.first().startsWith("Beginning") && parts.any{"MIDDLE" in it} && "END" in parts.last())
            check(parts.joinToString("")==longText)
            check(!ThoughtRules.allowed("Maybe I should build it.",Tag(Label.DECISION,Stance.STATED)))
            check(!ThoughtRules.allowed("I hope we finished it.",Tag(Label.REPORTED,Stance.STATED)))
            check(ThoughtRules.allowed("I finished the bridge.",Tag(Label.REPORTED,Stance.STATED)))
            check(com.nullxoid.android.edge.journalMarkdown("**strong** [read](https://example.invalid)").text=="strong read")
        } finally { store.close();key.fill(0) }
    }

    private fun checkOrganizationWithControlledModel(app:EdgeApplication) {
        val instrument=InstrumentationRegistry.getInstrumentation()
        val source = screenRead(app.vault) { store ->
            val row = store.browse(android.os.CancellationSignal()) { it.page(BrowseQuery(search = "A bridge for the garden"), 0, 1).single() }
            requireNotNull(store.entry(row.id))
        }
        val thread=java.util.concurrent.Executors.newSingleThreadExecutor()
        val timer=java.util.concurrent.Executors.newSingleThreadScheduledExecutor()
        val fail=java.util.concurrent.atomic.AtomicBoolean(false)
        val session=com.nullxoid.android.edge.InferenceSession({ object:com.nullxoid.android.edge.InferenceSession.Engine {
            override fun newTurn()=object:com.nullxoid.android.edge.InferenceSession.Turn {
                override fun start(prompt:String,out:com.nullxoid.android.edge.InferenceSession.Output) {
                    if(fail.get()) {out.ended(true);return}
                    val n=org.json.JSONArray(prompt).length()
                    out.text((1..n).joinToString("\n") { "$it REPORTED STATED" })
                    out.ended(false)
                }
                override fun close() {}
                override fun cancel() {}
            }
            override fun close() {}
        } },thread,timer,5000) {}
        fun waitFor(predicate:()->Boolean) {
            val end=android.os.SystemClock.elapsedRealtime()+10000
            while(!predicate()) {check(android.os.SystemClock.elapsedRealtime()<end);Thread.sleep(25)}
        }
        val organizer=com.nullxoid.android.edge.JournalOrganizer(app.vault,session)
        try {
            session.select(File(context.cacheDir,"synthetic-test-double"))
            waitFor {session.view().phase==com.nullxoid.android.edge.InferenceSession.Phase.READY}
            fun view()=screenRead(app.vault) { it.readOrganization(Source.Entry(source.id,source.revision),OutputMode.GROUP) }
            val initial=view()
            instrument.runOnMainSync {organizer.start(initial,true)}
            waitFor {!organizer.state.value.active}
            val actual=view()
            val draft=checkNotNull(actual.draft)
            check(draft.total==3 && draft.fallback==2 && draft.remaining==3)
            check(draft.cards.first().tag.label==Label.REPORTED)
            check(actual.input.quote(draft.cards.last().span).startsWith("Maybe I should"))
            fail.set(true)
            instrument.runOnMainSync {organizer.start(actual,true)}
            waitFor {organizer.state.value.notice.contains("Stopped after")}
            check(view().draft!!.stamp==draft.stamp && screenRead(app.vault) { it.entry(source.id) }==source)
        } finally {
            instrument.runOnMainSync {organizer.cancel()}
            session.select(null)
            thread.shutdown();thread.awaitTermination(10,java.util.concurrent.TimeUnit.SECONDS);timer.shutdownNow()
        }
    }

    @Test fun climbScreens() {
        check(context.packageName=="com.nullxoid.android.edge.testbuild")
        check(android.os.Build.SUPPORTED_ABIS.first()=="x86_64")
        verifyPromptAndLock(context,File(transfer,"credential"),"Unused note","Fictional draft",climb=true)
    }

    @Test fun navigationScreens() {
        check(context.packageName=="com.nullxoid.android.edge.testbuild")
        check(android.os.Build.SUPPORTED_ABIS.first()=="x86_64")
        verifyPromptAndLock(context,File(transfer,"credential"),"Unused note","Fictional draft",navigation=true)
    }

    @Test fun continuityAndUniverse() {
        check(context.packageName=="com.nullxoid.android.edge.testbuild")
        check(android.os.Build.SUPPORTED_ABIS.first()=="x86_64")
        verifyPromptAndLock(context,File(transfer,"credential"),"Unused note","Fictional draft",continuity=true)
    }

    @Test fun fieldLaunchAndLock() {
        check(context.packageName=="com.nullxoid.android.edge.testbuild")
        check(android.os.Build.SUPPORTED_ABIS.first()=="x86_64")
        verifyPromptAndLock(context, File(transfer,"credential"),"Unused note","Fictional unsent note",fieldOnly=true)
    }

    @Test fun nativePromptAndScreenLock() {
        val secret = secretFile.readBytes()
        val credential = File(transfer, "credential")
        try {
            val content = Content(secret)
            val chat = (context.applicationContext as EdgeApplication).chat
            val probe = ScreenChatProbe(
                empty = { chat.state.value.let { it.page == null && it.draft.isEmpty() && it.stream.isEmpty() } },
                ready = { chat.state.value.let { it.page != null && it.draftSaved } },
                draft = content.later,
                saved = { chat.state.value.let { it.draftSaved && it.draft == content.later } },
                seed = { db ->
                    seedBrowsingJournal(db)
                    val walks=listOf("A quiet street","Blue hour","Rain on the roof","A new sketch","By the water","The long way home",
                        "Cloud study","An early start","Old tools","Window light","First frost","The path through the trees")
                    for(title in walks) db.commitEntry(null,"I took the time to notice how the light changed on my walk.",title)
                    db.commitEntry(null,"Maybe I should take a shorter route next time. I want to leave more room for sketching.","Along the river")
                    val id=db.commitEntry(null,"I finished the little footbridge today. The cedar boards stayed dry after the rain. Maybe I should add a handrail next spring.","A bridge for the garden")
                    val conversation=db.chatPage()
                    db.journalWrite { it.star(id,"Finished the garden bridge",java.time.LocalDate.of(2017,1,15).atTime(12,0).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli(),"An afternoon in the garden"); it.grant(conversation.id,id) }
                    db.appendMessage(conversation.id,"user","Which material did I use for the bridge?")
                    val refs=db.readJournal { it.recall(conversation.id,"material cedar bridge") }
                    db.saveChatAnswer(conversation.id,"Your entry mentions **cedar boards**. The handrail was still an idea.",refs){it()}
                },
                refresh = { (context.applicationContext as EdgeApplication).vault.refreshJournal("") },
                verifyOrganization = { checkOrganizationWithControlledModel(context.applicationContext as EdgeApplication) },
                capture = ::captureSyntheticScreen
            )
            verifyPromptAndLock(context, credential, content.entry, content.draft, probe)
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
