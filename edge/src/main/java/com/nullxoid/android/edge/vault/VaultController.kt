package com.nullxoid.android.edge.vault

import android.app.Application
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.activity.ComponentActivity
import java.io.File
import java.io.InterruptedIOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONException
import org.json.JSONObject

internal enum class VaultPhase { HIDDEN, CHECKING, NEW, LOCKED, OPEN }
internal enum class BackupStep { NONE, FIRST_BACKUP, SHOW_KEY, VERIFY_KEY, RESTORE_KEY }
internal enum class VaultPicker { IMPORT, EXPORT }
internal data class NoteDraft(val id: String? = null, val body: String = "", val title: String = "") {
    fun encode(): String = if (id == null && body.isEmpty() && title.isEmpty()) "" else
        JSONObject().apply { put("v", 1); put("id", id ?: JSONObject.NULL); put("body", body); put("title",title) }.toString()

    companion object {
        fun decode(encoded: String): NoteDraft {
            if (encoded.isEmpty()) return NoteDraft()
            // A protected draft written by a client without editor metadata is still an editable note.
            val json = try { JSONObject(encoded) } catch (_: JSONException) { null }
            val envelope = json?.takeIf { it.optInt("v") == 1 && it.has("id") && it.opt("body") is String }
            val body = envelope?.getString("body") ?: encoded
            require(fitsNote(body)) { "Unsupported draft size" }
            val id = envelope?.opt("id") as? String
            val title = envelope?.optString("title").orEmpty()
            require(title.toByteArray().size <= 512)
            return NoteDraft(id, body, title)
        }
        fun fitsNote(text: String): Boolean {
            if (text.length > VaultStore.MAX_ENTRY_BYTES) return false
            val bytes = text.toByteArray(Charsets.UTF_8)
            return try { bytes.size <= VaultStore.MAX_ENTRY_BYTES } finally { bytes.fill(0) }
        }
    }
}

internal enum class VaultPrompt(val title: String, val subtitle: String) {
    SETUP("Set up NullXoid vault", "Confirm to protect a new vault on this device."),
    UNLOCK("Unlock NullXoid vault", "Confirm to open your private vault."),
    RECOVERY("Authorize vault recovery", "Confirm to restore an encrypted backup.")
}

internal data class VaultView(
    val phase: VaultPhase = VaultPhase.HIDDEN,
    val epoch: Long = 0,
    val exists: Boolean = false,
    val busy: Boolean = false,
    val prompt: VaultPrompt? = null,
    val original: VaultEntry? = null,
    val journalVersion: Long = 0,
    val draft: NoteDraft = NoteDraft(),
    val preferences: JournalPrefs = JournalPrefs(),
    val draftSaved: Boolean = true,
    val step: BackupStep = BackupStep.NONE,
    val revealedKey: String = "",
    val provider: String = "",
    val needsRecoveryChoice: Boolean = false,
    val message: String = "",
    val timeout: Int = 60,
    val offer: ReturnOffer? = null,
) {
    val dirty: Boolean get() = original?.takeIf { it.id == draft.id }.let { draft.body != it?.body.orEmpty() || draft.title != it?.title.orEmpty() }
}

/** Main-thread lifecycle and UI commands. SQL/Keystore have one serial worker; provider I/O is separate. */
class VaultController(val app: Application, val onLock: () -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private val db = Executors.newSingleThreadExecutor()
    private val files = Executors.newFixedThreadPool(2)
    private val store = VaultStore(File(app.noBackupFilesDir, "vault"))
    internal val searchVersion = store.searchVersion
    private val transfers = File(app.noBackupFilesDir, "vault-transfers")
    private val keys = DeviceKeyring()
    private val keyguard = checkNotNull(app.getSystemService(KeyguardManager::class.java))
    private val prefs = app.getSharedPreferences("vault-policy", 0)
    private var timeout = prefs.getInt("lock-seconds", 60).takeIf { it in listOf(0, 60, 300) } ?: 60
    private val states = MutableStateFlow(VaultView(timeout = timeout))
    internal val state = states.asStateFlow()
    private val isOpen = MutableStateFlow(false)
    val unlocked: StateFlow<Boolean> = isOpen.asStateFlow()
    private val gate = Any()
    @Volatile private var epoch = 0L
    @Volatile private var visible = false
    @Volatile private var authorized = false
    private val planning = MutableStateFlow<PlanningSession?>(null)
    internal val activePlanning = planning.asStateFlow()
    private val returns=ReturnWindow()
    private val expireOffer=Runnable {
        val now=SystemClock.elapsedRealtime()
        returns.expire(now)
        states.value.offer?.let { if(now>=it.expires)states.value=states.value.copy(offer=null) }
    }
    internal var offerReturn:Boolean
        get()=prefs.getBoolean("offer-section",false)
        set(value) {
            prefs.edit().putBoolean("offer-section",value).apply()
            if(!value)forgetReturn()
        }

    internal fun attachTask(task:Int) { if(returns.task(task))forgetReturn() }
    internal fun forgetReturn() {
        main.removeCallbacks(expireOffer)
        returns.clear()
        if(states.value.offer!=null)states.value=states.value.copy(offer=null)
    }
    internal fun registerSection(ticket:Long,key:Any,area:ReturnArea) {
        if(live(ticket) && authorized && isOpen.value && states.value.offer==null)returns.surface(key,area)
    }
    internal fun detachSection(key:Any) = returns.detach(key)

    private fun interrupted() {
        val v=states.value
        returns.interrupt(SystemClock.elapsedRealtime(),offerReturn,calendarCover(),isOpen.value,
            v.offer!=null || v.step!=BackupStep.NONE || v.needsRecoveryChoice || planning.value!=null ||
            (isOpen.value && (v.busy || !v.draftSaved)) || picking!=null || selection!=null || transfer!=null)
        scheduleExpiry(returns.deadline)
    }

    private fun scheduleExpiry(end:Long?) {
        main.removeCallbacks(expireOffer)
        if(end!=null)main.postDelayed(expireOffer,(end-SystemClock.elapsedRealtime()).coerceAtLeast(0L))
    }

    internal fun decideReturn(offer:ReturnOffer,accept:Boolean):ReturnArea? {
        val v=states.value
        if(v.offer!==offer || !live(v.epoch) || !authorized || !isOpen.value || v.phase!=VaultPhase.OPEN ||
            v.step!=BackupStep.NONE || v.needsRecoveryChoice)return null
        forgetReturn()
        return offer.area.takeIf { accept && offerReturn && offer.valid(SystemClock.elapsedRealtime(),calendarCover()) }
    }

    private var existing = false
    private var deadline = 0L
    private val timer = Runnable { checkDeadline() }
    private var auth: PendingAuth? = null
    private var picking: VaultPicker? = null
    private var selection: Pair<VaultPicker, Uri>? = null
    private var target: Uri? = null
    private var exportSecret: ByteArray? = null
    private var transfer: VaultTransfer? = null
    private val draftSlot = AtomicReference<NoteDraft?>()
    private var journalVersion = 0L // main thread only
    private val browseSignals = mutableSetOf<CancellationSignal>()
    private var draftScheduled = false // guarded by draftSlot monitor

    private class PendingAuth(val action: VaultPrompt, val ok: () -> Unit, val discard: () -> Unit) {
        val signal = CancellationSignal()
        var passed = false
    }

    init {
        // Only exports produced by VaultArchive are staged here.
        db.execute {
            transfers.mkdirs()
            transfers.listFiles()?.filter { it.name.startsWith("archive-") }?.forEach { it.delete() }
        }
    }

    fun foreground() {
        if (visible) return
        if (deadline != 0L && SystemClock.elapsedRealtime() >= deadline) autoLock()
        visible = true
        if (keyguard.isDeviceLocked || authorized && !keyguard.isDeviceSecure) {
            if (auth == null) { if(keyguard.isDeviceSecure) autoLock() else lock() }
            return
        }
        if (auth?.passed == true) { resumeAuthentication(); return }
        if (auth != null) {
            states.value = emptyView(if (existing) VaultPhase.LOCKED else VaultPhase.NEW).copy(
                busy = true, prompt = auth?.action)
            return
        }
        states.value = emptyView(VaultPhase.CHECKING)
        if (authorized) {
            interacted()
            refresh(epoch)
        } else {
            discover()
        }
    }

    fun background() {
        if (!visible) return
        interrupted()
        synchronized(gate) { visible = false; epoch++ }
        planning.value?.let(::dismissPlanning)
        cancelReads()
        store.cancelPendingIO()
        isOpen.value = false
        states.value = emptyView(VaultPhase.HIDDEN)
        onLock()
        cancelTransfer()
        forgetBackup()
        if (authorized) {
            if (timeout == 0) autoLock() else armTimer(timeout)
        } else if (auth != null) {
            // The system credential prompt can temporarily cover the activity.
            armTimer(60)
        } else {
            db.execute { store.close() }
        }
    }

    fun screenOff() {
        if(auth!=null || picking!=null || selection!=null)forgetReturn()
        picking = null
        selection = null
        autoLock()
    }

    private fun autoLock() {
        if(auth!=null)forgetReturn() else interrupted()
        lockWithNotice("",automatic=true)
    }

    fun interacted() {
        if (visible && authorized) armTimer(if (timeout == 0) 60 else timeout)
    }

    internal fun setTimeout(seconds: Int) {
        if (!isOpen.value || seconds !in listOf(0, 60, 300)) return
        timeout = seconds
        prefs.edit().putInt("lock-seconds", seconds).apply()
        states.value = states.value.copy(timeout = seconds)
        interacted()
    }

    private fun armTimer(seconds: Int) {
        deadline = SystemClock.elapsedRealtime() + seconds * 1000L
        main.removeCallbacks(timer)
        main.postDelayed(timer, seconds * 1000L)
    }

    private fun checkDeadline() {
        val remaining = deadline - SystemClock.elapsedRealtime()
        if (deadline == 0L) return
        if (remaining > 0) main.postDelayed(timer, remaining) else autoLock()
    }

    fun lock() = lockWithNotice("")

    private fun lockWithNotice(notice: String, automatic:Boolean=false) {
        if(!automatic)forgetReturn()
        synchronized(gate) { epoch++; authorized = false }
        planning.value?.let(::dismissPlanning)
        cancelReads()
        store.cancelPendingIO()
        main.removeCallbacks(timer)
        deadline = 0L
        isOpen.value = false
        states.value = emptyView(if (visible) VaultPhase.LOCKED else VaultPhase.HIDDEN)
        onLock()
        val previous = auth
        auth = null
        previous?.signal?.cancel()
        previous?.discard?.invoke()
        cancelTransfer()
        forgetBackup()
        selection = null
        db.execute { store.close() }
        if (visible) discover(notice)
    }

    private fun emptyView(phase: VaultPhase) =
        VaultView(phase = phase, epoch = epoch, timeout = timeout, exists = existing)

    private fun live(ticket: Long): Boolean =
        ticket == epoch && visible && keyguard.isDeviceSecure && !keyguard.isDeviceLocked

    private fun discover(notice: String = "") {
        val ticket = epoch
        db.execute {
            // A malformed vault should offer recovery rather than a second setup.
            val found = try { store.exists() } catch (_: Exception) { true }
            main.post {
                if (ticket == epoch && visible && !authorized && auth == null) {
                    existing = found
                    states.value = emptyView(if (found) VaultPhase.LOCKED else VaultPhase.NEW).copy(message = notice)
                    consumeSelection()
                }
            }
        }
    }

    internal fun cancelAuthentication() {
        if (auth != null) lockWithNotice("Confirmation canceled. You can try again.")
    }

    private fun authenticate(activity: ComponentActivity, action: VaultPrompt, discard: () -> Unit = {}, ok: () -> Unit) {
        if(action!=VaultPrompt.UNLOCK)forgetReturn()
        if (!visible || auth != null || activity.isFinishing || activity.isDestroyed) { discard(); return }
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        if (!keyguard.isDeviceSecure ||
            app.getSystemService(BiometricManager::class.java)?.canAuthenticate(authenticators) !=
            BiometricManager.BIOMETRIC_SUCCESS) {
            discard()
            forgetReturn()
            message("Enable a secure screen lock on this phone, then try again.")
            return
        }
        val pending = PendingAuth(action, ok, discard)
        auth = pending
        states.value = states.value.copy(busy = true, prompt = action, message = "")
        try {
            val prompt = BiometricPrompt.Builder(activity).setTitle(action.title)
                .setSubtitle(action.subtitle)
                .setAllowedAuthenticators(authenticators).build()
            prompt.authenticate(pending.signal, activity.mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (auth !== pending) return
                    pending.passed = true
                    if (visible) resumeAuthentication()
                }
                override fun onAuthenticationError(code: Int, error: CharSequence) {
                    if (auth !== pending) return
                    auth = null
                    forgetReturn()
                    pending.discard()
                    if (visible) message("Confirmation closed. Try again when you’re ready.")
                }
            })
        } catch (_: Exception) {
            if (auth === pending) { auth = null; forgetReturn(); pending.discard() }
            message("Device authentication is unavailable.")
        }
    }

    private fun resumeAuthentication() {
        val pending = auth ?: return
        if (!pending.passed || !visible || keyguard.isDeviceLocked) return
        auth = null
        main.removeCallbacks(timer)
        deadline = 0L
        pending.ok()
    }

    internal fun unlock(activity: ComponentActivity, create: Boolean) {
        if (states.value.busy || authorized || create == existing) return
        authenticate(activity, if (create) VaultPrompt.SETUP else VaultPrompt.UNLOCK) {
            val ticket = epoch
            states.value = emptyView(if (create) VaultPhase.NEW else VaultPhase.LOCKED).copy(
                busy = true, message = if (create) "Creating vault…" else "Opening vault…")
            db.execute {
                var master: ByteArray? = null
                var wrapper: ByteArray? = null
                try {
                    if (!live(ticket)) return@execute
                    if (create) {
                        check(!store.exists())
                        val fresh = ByteArray(32).also(SecureRandom()::nextBytes)
                        master = fresh
                        wrapper = keys.wrapNew(fresh)
                        if (!live(ticket)) throw InterruptedIOException()
                        store.create(fresh, wrapper)
                    } else {
                        val plain = keys.unwrap(store.wrappedKey())
                        master = plain
                        if (!live(ticket)) throw InterruptedIOException()
                        store.open(plain)
                    }
                    presentOpen(ticket, if (create) BackupStep.FIRST_BACKUP else BackupStep.NONE)
                } catch (_: Exception) {
                    wrapper?.let { retireIfUnused(it) }
                    store.close()
                    failure(ticket, if (create) "Could not create the vault. Check the screen lock and free storage."
                    else "Could not unlock. If the device key changed, restore an encrypted backup.")
                } finally {
                    master?.fill(0)
                }
            }
        }
    }

    private fun presentOpen(ticket: Long, step: BackupStep = BackupStep.NONE, notice: String = "", after: () -> Unit = {}) {
        if (!live(ticket)) return
        val decoded = NoteDraft.decode(store.readDraft())
        val original = decoded.id?.let(store::entry)
        // If a derived entry was revoked, retain the user's unfinished words as a new draft.
        val draft = if (original == null) decoded.copy(id = null) else decoded
        val preferences = store.readJournal { it.preferences() }
        val needsChoice = !store.recoveryAcknowledged()
        val recoveryStep = if (step == BackupStep.NONE && needsChoice)
            BackupStep.FIRST_BACKUP else step
        main.post {
            if (live(ticket)) {
                existing = true
                val offer=if(!authorized || !isOpen.value)returns.take(SystemClock.elapsedRealtime(),
                    offerReturn && recoveryStep==BackupStep.NONE && !needsChoice && selection==null && picking==null,
                    calendarCover()) else states.value.offer
                // Handler delays pause during deep sleep. Rebase against elapsed time on each open.
                scheduleExpiry(offer?.expires)
                authorized = true
                isOpen.value = true
                states.value = emptyView(VaultPhase.OPEN).copy(original = original, draft = draft, journalVersion = ++journalVersion, step = recoveryStep,
                    preferences = preferences, needsRecoveryChoice = needsChoice, message = notice, offer=offer)
                interacted()
                consumeSelection()
                after()
            }
        }
    }

    private fun refresh(ticket: Long) {
        db.execute {
            if (!live(ticket) || !authorized) return@execute
            try { presentOpen(ticket) }
            catch (_: Exception) {
                main.post { if (live(ticket)) lockWithNotice("The vault could not be read.") }
            }
        }
    }

    private fun failure(ticket: Long, text: String) {
        main.post { if (live(ticket)) { forgetReturn(); message(text) } }
    }

    private fun message(text: String) {
        states.value = states.value.copy(busy = false, prompt = null, message = text)
    }

    internal fun draft(id: String?, text: String, title: String = states.value.original?.takeIf { it.id == id }?.title.orEmpty()) {
        if (!isOpen.value || states.value.busy || !NoteDraft.fitsNote(text) || title.toByteArray().size > 512) return
        interacted()
        val value = NoteDraft(id, text, title)
        states.value = states.value.copy(original = states.value.original?.takeIf { it.id == id }, draft = value, draftSaved = false, message = "")
        synchronized(draftSlot) {
            draftSlot.set(value)
            if (draftScheduled) return
            draftScheduled = true
        }
        val ticket = epoch
        db.execute {
            while (true) {
                val next = synchronized(draftSlot) {
                    draftSlot.getAndSet(null).also { if (it == null) draftScheduled = false }
                } ?: break
                // Accepted edits are committed to the encrypted DB before a queued close.
                try { store.saveDraft(next.encode()); main.post { if (live(ticket) && states.value.draft == next) states.value=states.value.copy(draftSaved=true) } }
                catch (_: Exception) { failure(ticket, "Draft could not be saved.") }
            }
        }
    }

    /** Resolve details before editing. The screen invokes this on the main thread after the read. */
    internal fun beginEditing(original: VaultEntry?): Boolean {
        val v = states.value
        if (!isOpen.value || v.busy || v.dirty && v.draft.id != original?.id) return false
        if (!v.dirty) {
            states.value = v.copy(original = original)
            draft(original?.id, original?.body.orEmpty(), original?.title.orEmpty())
        }
        return true
    }

    private fun cancelReads() {
        val active = synchronized(browseSignals) { browseSignals.toList() }
        active.forEach { it.cancel() }
    }

    /** A dismissed picker, superseded drag or locked vault cancels the SQLite work as well as delivery. */
    internal suspend fun <T> readForScreen(read: (VaultStore, CancellationSignal) -> T): T =
        suspendCancellableCoroutine { waiting ->
            val ticket = epoch
            val signal = CancellationSignal()
            synchronized(browseSignals) { browseSignals.add(signal) }
            waiting.invokeOnCancellation { signal.cancel() }
            db.execute {
                val result = runCatching {
                    if (!live(ticket) || !authorized || !waiting.isActive) throw CancellationException()
                    signal.throwIfCanceled()
                    read(store, signal)
                }
                synchronized(browseSignals) { browseSignals.remove(signal) }
                main.post {
                    if (!waiting.isActive || !live(ticket) || !isOpen.value || signal.isCanceled) waiting.cancel()
                    else result.fold({ waiting.resume(it) }, { waiting.resumeWithException(it) })
                }
            }
        }

    internal fun persistChatDraft(id:String, body:String, done:(Boolean)->Unit) {
        if(!isOpen.value) {done(false);return}
        val ticket=epoch
        // A previously accepted edit is ordered before lock/close and restore on this serial worker.
        db.execute {
            val ok=try { store.chatDraft(id,body) { it() }; true } catch (_:Exception) { false }
            main.post { if(live(ticket) && isOpen.value) done(ok) }
        }
    }

    internal fun commitEntry(after: () -> Unit = {}) {
        val value = states.value.draft
        if (value.body.isBlank()) return
        change("✓ Saved locally", after) { store.commitEntry(value.id, value.body, value.title) }
    }

    internal fun deleteEntry(id: String) { change("Entry deleted.") { store.deleteEditedEntry(id) } }

    internal fun journalChange(notice: String, after: () -> Unit = {}, operation: (JournalData) -> Unit) {
        change(notice, after) { store.journalWrite(operation) }
    }
    internal fun refreshJournal(notice: String) { change(notice) {} }

    internal fun changeOrganization(view: com.nullxoid.android.edge.organize.Review,
                                    change: com.nullxoid.android.edge.organize.Change,
                                    permit: (() -> Unit) -> Unit, done: (Boolean) -> Unit) {
        if (!isOpen.value || states.value.busy) { done(false); return }
        val ticket = epoch
        withUnlockedStore({ active ->
            active.changeOrganization(view,change) { commit ->
                synchronized(gate) {
                    check(ticket == epoch && authorized)
                    permit(commit)
                }
            }
        }) { ok -> if (ticket == epoch && authorized) done(ok) }
    }

    internal fun changeMemory(view: com.nullxoid.android.edge.memory.MemorySnapshot,
                              change: com.nullxoid.android.edge.memory.MemoryChange, original: PlanSource?, done: (Boolean) -> Unit) {
        if (!isOpen.value || states.value.busy) { done(false); return }
        val ticket = epoch
        withUnlockedStore({ active ->
            active.changeMemory(view,change,original) { commit ->
                synchronized(gate) {
                    check(ticket == epoch && authorized)
                    commit()
                }
            }
        }) { ok -> if (ticket == epoch && authorized) done(ok) }
    }

    internal fun planFrom(source: PlanSource) = beginPlanning(Planning(epoch,source))
    private fun calendarCover()=app.getSharedPreferences("appearance",0).getBoolean("coverCalendar",false)
    internal fun move(item: PlanItem) = beginPlanning(Moving(epoch,item,calendarCover()))

    internal suspend fun confirmMove(session: Moving,review: MoveReview,overlap: Boolean) {
        readForScreen { active,signal ->
            check(session.epoch==epoch && planning.value===session)
            active.confirmMove(session,review,overlap,signal) { commit ->
                check(live(session.epoch) && calendarCover()==session.coverSetting)
                synchronized(gate) {
                    check(visible && authorized && session.epoch==epoch && planning.value===session)
                    commit()
                }
            }
        }
        if(session.epoch==epoch && isOpen.value)
            states.value=states.value.copy(journalVersion=++journalVersion)
    }

    internal fun askOnce(item: PlanItem) = beginPlanning(Asking(epoch,OnceItem(item)))

    private fun beginPlanning(session: PlanningSession) {
        if (!isOpen.value || states.value.busy || planning.value != null || !live(session.epoch)) return
        planning.value = session
    }

    internal fun dismissPlanning(session: PlanningSession) {
        synchronized(gate) {
            session.close()
            if (planning.value === session) planning.value = null
        }
    }

    internal suspend fun <T> planningRead(session: PlanningSession, read: (PlanningData) -> T): T =
        readForScreen { active,signal ->
            check(session.active() && session.epoch == epoch && planning.value === session)
            active.readPlanning(signal,read)
        }.also { check(session.active() && planning.value === session) }

    internal suspend fun useOnce(session: Asking, review: Disclosure): String =
        readForScreen { active,signal ->
            check(session.epoch == epoch && planning.value === session)
            active.answerOnce(session,review,signal)
        }.also { check(session.active() && planning.value === session) }

    internal suspend fun confirmPlan(session: Planning, review: PlanPreview, overlap: Boolean) {
        readForScreen { active,signal ->
            check(session.epoch == epoch && planning.value === session)
            active.confirmPlan(session,review,overlap,signal) { commit ->
                check(live(session.epoch))
                synchronized(gate) {
                    check(visible && authorized && session.epoch == epoch && planning.value === session)
                    commit()
                }
            }
        }
        // Refresh calendar readers without resetting either editor or reloading a draft from disk.
        if (session.epoch == epoch && isOpen.value)
            states.value = states.value.copy(journalVersion = ++journalVersion)
    }

    internal fun calendarWrite(notice: String, after: () -> Unit = {}, operation: (Connections) -> Unit) {
        val ticket = epoch
        val covered=calendarCover()
        val zone=java.time.ZoneId.systemDefault()
        val today=java.time.LocalDate.now(zone)
        change(notice, after) {
            store.updateCalendar(operation) { commit ->
                check(covered==calendarCover() && zone==java.time.ZoneId.systemDefault() && today==java.time.LocalDate.now())
                synchronized(gate) { check(visible && ticket == epoch && authorized); commit() }
            }
        }
    }

    internal fun saveVoice(text: String, buffer: ByteArray?, after: () -> Unit) {
        if(!isOpen.value || states.value.busy) return
        val ticket=epoch
        // Give the worker its own bounded copy so disposal cannot race the database write.
        val copy=buffer?.copyOf()
        states.value=states.value.copy(busy=true,message="")
        db.execute {
            try {
                if (!live(ticket)) return@execute
                store.writeVoice(text,copy) { commit ->
                    synchronized(gate) { check(ticket==epoch && authorized && visible); commit() }
                }
                presentOpen(ticket,notice="Voice note saved privately.",after=after)
            } catch (_: Exception) {
                failure(ticket,"Voice note could not be saved. Check available storage and try again.")
            } finally { copy?.fill(0) }
        }
    }

    internal fun saveReflection(title: String, body: String, after: () -> Unit) {
        val ticket = epoch
        change("Reflection saved privately in Journal.", after) {
            store.writeReflection(title,body) { commit ->
                synchronized(gate) { check(ticket == epoch && authorized); commit() }
            }
        }
    }

    internal fun changePlan(item: PlanItem, delete: Boolean, after: () -> Unit) {
        val ticket = epoch
        val kind = if (item.task) "Task" else "Activity"
        change(if (delete) "$kind deleted." else "$kind saved in the vault.", after) {
            store.writePlan(item, delete) { commit ->
                synchronized(gate) {
                    check(ticket == epoch && authorized)
                    commit()
                }
            }
        }
    }

    private fun change(notice: String, after: () -> Unit = {}, operation: () -> Unit) {
        if (!isOpen.value || states.value.busy) return
        val ticket = epoch
        states.value = states.value.copy(busy = true, message = "")
        db.execute {
            if (!live(ticket)) return@execute
            try { operation(); presentOpen(ticket, notice = notice, after = after) }
            catch (_: JournalFullException) { failure(ticket, "Journal capacity reached. Your draft is still here. Free space in the journal before saving.") }
            catch (_: Exception) { failure(ticket, "The change could not be saved. Your draft is still available.") }
        }
    }

    /** Caller supplies a short DB operation. A lock invalidates unscheduled work and the result. */
    internal fun withUnlockedStore(operation: (VaultStore) -> Unit, done: (Boolean) -> Unit) {
        if (!isOpen.value) { done(false); return }
        val ticket = epoch
        db.execute {
            val success = try {
                if (!live(ticket) || !authorized) false else { operation(store); true }
            } catch (_: Exception) { false }
            main.post { done(success && live(ticket) && isOpen.value) }
        }
    }

    internal fun continueWithoutBackup() {
        change("") { store.acknowledgeRecovery() }
    }

    internal fun preparePicker(kind: VaultPicker): Boolean {
        if (states.value.busy || picking != null || kind == VaultPicker.EXPORT && !isOpen.value) return false
        forgetBackup()
        selection = null
        forgetReturn()
        picking = kind
        return true
    }

    internal fun pickerUnavailable(kind: VaultPicker) {
        if (picking == kind) {
            picking = null
            message("No document provider is available.")
        }
    }

    internal fun picked(kind: VaultPicker, uri: Uri?) {
        if (picking != kind) return
        picking = null
        if (uri?.scheme != "content") return
        selection = kind to uri
        if (visible) consumeSelection()
    }

    private fun consumeSelection() {
        val (kind, uri) = selection ?: return
        if (states.value.phase in listOf(VaultPhase.HIDDEN, VaultPhase.CHECKING)) return
        if (kind == VaultPicker.EXPORT && !isOpen.value) {
            // An immediate-background policy locks while DocumentsUI is on top. Keep only the
            // owner-selected output URI so a fresh unlock can complete the export.
            message("Unlock the vault to continue this backup.")
            return
        }
        selection = null
        target = uri
        if (kind == VaultPicker.IMPORT) {
            states.value = states.value.copy(step = BackupStep.RESTORE_KEY, provider = uri.authority.orEmpty(), message = "")
        } else {
            val secret = VaultArchive.newSecret()
            exportSecret = secret
            states.value = states.value.copy(step = BackupStep.SHOW_KEY, revealedKey = VaultArchive.formatSecret(secret),
                provider = uri.authority.orEmpty(), message = "")
        }
    }

    internal fun recordedKey() {
        if (isOpen.value && exportSecret != null) {
            states.value = states.value.copy(step = BackupStep.VERIFY_KEY, revealedKey = "", message = "")
        }
    }

    private fun forgetBackup() {
        exportSecret?.fill(0)
        exportSecret = null
        target = null
    }

    internal fun dismissBackup() {
        forgetBackup()
        val next = if (isOpen.value && states.value.needsRecoveryChoice) BackupStep.FIRST_BACKUP else BackupStep.NONE
        states.value = states.value.copy(step = next, revealedKey = "", provider = "", message = "")
    }

    internal fun export(typed: String) {
        if (!isOpen.value || states.value.busy || states.value.step != BackupStep.VERIFY_KEY) return
        val secret = exportSecret ?: return
        val confirmation = try { VaultArchive.parseSecret(typed) } catch (_: Exception) { null }
        val matches = confirmation != null && MessageDigest.isEqual(secret, confirmation)
        confirmation?.fill(0)
        if (!matches) { message("The recovery key did not match. Check your saved copy."); return }
        val uri = target ?: return
        val copy = secret.copyOf()
        dismissBackup()
        val ticket = epoch
        val job = VaultTransfer()
        transfer = job
        states.value = states.value.copy(busy = true)
        db.execute {
            var stage: File? = null
            try {
                check(live(ticket))
                val temp = temporaryArchive()
                stage = temp
                temp.outputStream().use { store.backup(it, copy) }
                if (!live(ticket)) throw InterruptedIOException()
                files.execute {
                    try {
                        job.write(app, uri, temp) { live(ticket) }
                        db.execute {
                            if (live(ticket)) {
                                // Export already succeeded even if the user's local acknowledgement cannot be saved.
                                val acknowledged = runCatching { store.acknowledgeRecovery() }.isSuccess
                                main.post {
                                    if (transfer === job && live(ticket)) {
                                        transfer = null
                                        val choice = states.value.needsRecoveryChoice && !acknowledged
                                        states.value = states.value.copy(busy = false, needsRecoveryChoice = choice,
                                            step = if (choice) BackupStep.FIRST_BACKUP else BackupStep.NONE,
                                            message = "Encrypted backup saved.")
                                    }
                                }
                            }
                        }
                    } catch (_: Exception) {
                        completeTransfer(ticket, job, "Export did not finish. Choose a new destination and retry.")
                    } finally { temp.delete() }
                }
                stage = null // The transfer worker now owns the file.
            } catch (_: Exception) {
                completeTransfer(ticket, job, "The encrypted backup could not be created.")
            } finally { stage?.delete(); copy.fill(0) }
        }
    }

    internal fun restore(activity: ComponentActivity, typed: String) {
        if (states.value.busy || states.value.step != BackupStep.RESTORE_KEY) return
        val uri = target ?: return
        val secret = try { VaultArchive.parseSecret(typed) } catch (_: Exception) {
            message("Enter the recovery key supplied when this backup was created."); return
        }
        // Close any prior session before the credential prompt covers the activity. A cancelled
        // import leaves that vault available for a normal unlock, including under immediate lock.
        lock()
        authenticate(activity, VaultPrompt.RECOVERY, { secret.fill(0) }) {
            restoreFromProvider(uri, secret)
        }
    }

    private fun restoreFromProvider(uri: Uri, secret: ByteArray) {
        val ticket = synchronized(gate) { ++epoch }
        states.value = emptyView(if (existing) VaultPhase.LOCKED else VaultPhase.NEW).copy(
            busy = true, message = "Restoring vault…")
        isOpen.value = false
        onLock()
        val job = VaultTransfer()
        transfer = job
        // Drain previously accepted drafts. The store's restore then runs on a separate worker so
        // a stalled document provider cannot hold a queued privacy lock or database close hostage.
        db.execute { files.execute {
            var freshWrapper: ByteArray? = null
            var pending: DeviceKeyring.PendingWrap? = null
            var published = false
            val oldWrapper = try { if (store.exists()) store.wrappedKey() else null } catch (_: Exception) { null }
            try {
                check(live(ticket))
                val wrapping = keys.prepareWrap()
                pending = wrapping
                job.read(app, uri, { live(ticket) }) { source ->
                    store.restore(source, secret, { newKey ->
                        check(live(ticket))
                        wrapping.seal(newKey).also { freshWrapper = it }
                    }, { promote ->
                        synchronized(gate) {
                            check(live(ticket))
                            promote()
                            published = true
                        }
                    })
                }
                oldWrapper?.let { retireIfUnused(it) }
                runCatching { if (live(ticket)) store.acknowledgeRecovery() }
                presentOpen(ticket, notice = "Backup restored. This phone now protects the vault.")
            } catch (_: Exception) {
                if (published) {
                    main.post {
                        if (live(ticket)) {
                            existing = true
                            lockWithNotice("The backup was restored, but this vault could not be read. Unlock it or recover another backup.")
                        }
                    }
                } else {
                    failure(ticket, if (existing) "Restore failed. The existing vault was kept. Check the recovery key and backup file."
                        else "Restore failed. Check the recovery key and backup file.")
                }
            } finally {
                if (freshWrapper == null) runCatching { pending?.discard?.invoke() }
                else freshWrapper?.let(::retireIfUnused)
                secret.fill(0)
                main.post { if (transfer === job) transfer = null }
            }
        } }
    }

    private fun retireIfUnused(wrapper: ByteArray) {
        // A failed directory fsync can retain an earlier complete generation alongside the active one.
        // Keep the key when inspection is inconclusive or any recoverable generation references it.
        try { if (!store.retainsWrapper(wrapper)) keys.retire(wrapper) } catch (_: Exception) { }
    }

    private fun temporaryArchive(): File {
        check(transfers.exists() || transfers.mkdirs())
        return File.createTempFile("archive-", ".tmp", transfers)
    }

    private fun completeTransfer(ticket: Long, job: VaultTransfer, notice: String) {
        main.post { if (transfer === job) { transfer = null; if (live(ticket)) message(notice) } }
    }

    private fun cancelTransfer() {
        val job = transfer ?: return
        transfer = null
        job.cancel()
    }

    companion object { const val MAX_NOTE_CHARS = VaultStore.MAX_ENTRY_BYTES }
}
