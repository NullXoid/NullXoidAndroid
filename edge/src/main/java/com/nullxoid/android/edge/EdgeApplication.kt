package com.nullxoid.android.edge

import android.app.Application
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import com.nullxoid.android.edge.vault.VaultController
import com.nullxoid.android.models.shared.ModelCatalog
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal data class ModelStatus(
    val installed: Set<String> = emptySet(),
    val copying: String? = null,
    val requesting: String? = null,
    val deleting: String? = null,
    val percent: Int = 0,
    val message: String = "",
)

private class ImportRequest {
    val cancelled = AtomicBoolean()
    val openSignal = CancellationSignal()
    val input = AtomicReference<InputStream?>()
}

class EdgeApplication : Application() {
    internal val vault: VaultController by lazy { VaultController(this, ::revokeInference) }
    private val chatDelegate = lazy { PrivateChat(vault, session) }
    internal val chat: PrivateChat by chatDelegate
    private val trialDelegate=lazy { ModelTrial(vault,session) { turnMetrics.value } }
    internal val trial:ModelTrial by trialDelegate
    private val organizerDelegate = lazy { JournalOrganizer(vault,session) }
    internal val organizer: JournalOrganizer by organizerDelegate
    internal fun invalidateJournalWork() {
        if (organizerDelegate.isInitialized()) organizer.cancel()
        if (chatDelegate.isInitialized()) chat.hide()
    }
    private val handoff by lazy { ModelHandoff(this) }
    internal val store by lazy { ModelStore(File(noBackupFilesDir, "models")) }
    private val sessionState = MutableStateFlow<InferenceSession.View?>(null)
    internal val state = sessionState.asStateFlow()
    @Volatile internal var contextProfile = ContextProfile.BASELINE
        private set
    internal val turnMetrics = MutableStateFlow<TurnMetrics?>(null)
    internal fun setContext(profile: ContextProfile) {
        if (session.view().phase != InferenceSession.Phase.EMPTY) return
        contextProfile = profile
        turnMetrics.value = null
    }
    internal val session: InferenceSession by lazy {
        val native = LiteRtBackend(store, { contextProfile }) { if (vault.unlocked.value) turnMetrics.value = it }
        InferenceSession(
            { model ->
                try { native.open(model) }
                catch (invalid: ModelStore.InvalidImport) { throw invalid } // Pre-load digest verification.
                catch (failure: Throwable) {
                    store.retainAfterFailedNativeOpen()
                    throw failure
                }
            }, Executors.newSingleThreadExecutor(),
            Executors.newSingleThreadScheduledExecutor(), 5000L,
        ) { sessionState.value = it }
    }
    private val modelStatus = MutableStateFlow(ModelStatus())
    internal val models = modelStatus.asStateFlow()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Selection and completion update this on the main thread.
    private var request: ImportRequest? = null

    private fun revokeInference() {
        if(trialDelegate.isInitialized()) trial.reset()
        invalidateJournalWork()
        turnMetrics.value = null
        session.select(null)
    }

    override fun onCreate() {
        super.onCreate()
        val screenOff = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == Intent.ACTION_SCREEN_OFF) vault.screenOff()
            }
        }
        val filter = IntentFilter(Intent.ACTION_SCREEN_OFF)
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(screenOff, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(screenOff, filter)
        }
        sessionState.value = session.view()
        io.launch {
            try {
                store.discardInterruptedCopies()
                refreshModels()
            } catch (_: IOException) {
                modelStatus.update { it.copy(message = "Model storage is unavailable.") }
            }
        }
    }

    private fun refreshModels() {
        val installed = ModelStore.CATALOG.filter(store::installed).map { it.sha256 }.toSet()
        modelStatus.update { it.copy(installed = installed) }
    }

    internal fun selectModel(model: ModelStore.Model?) {
        if (model != null && (models.value.deleting != null || !store.installed(model))) return
        if (organizerDelegate.isInitialized()) organizer.cancel()
        if(trialDelegate.isInitialized()) trial.reset()
        if (chatDelegate.isInitialized()) chat.cancelTurn()
        session.select(model?.let(store::file))
    }

    internal fun downloadModel(model: ModelStore.Model, launch: (Intent) -> Unit) {
        val status = models.value
        if (request != null || status.deleting != null || status.requesting != null) return
        val artifact = ModelCatalog.byDigest(model.sha256) ?: return
        try {
            val intent = handoff.begin(artifact)
            modelStatus.update { it.copy(requesting = model.sha256, message = "") }
            launch(intent)
        } catch (failure: Exception) {
            handoff.cancel()
            val notice = if (failure is IOException) failure.message else null
            modelStatus.update { it.copy(requesting = null, message = notice ?: "Could not open NullXoid Models.") }
        }
    }

    internal fun downloadResult(code: Int, data: Intent?) {
        modelStatus.update { it.copy(requesting = null) }
        try {
            val (artifact, uri) = handoff.consume(code, data)
            val selected = ModelStore.CATALOG.single { it.sha256 == artifact.sha256 }
            importModel(selected, uri)
        } catch (failure: Exception) {
            val notice = if (failure is IOException) failure.message else null
            modelStatus.update { it.copy(message = notice ?: "Unable to verify this model handoff.") }
        }
    }

    internal fun deleteModel(model: ModelStore.Model) {
        val status = models.value
        if (request != null || status.requesting != null || status.deleting != null) return
        if (!ModelStore.canDelete(session.view())) {
            modelStatus.update { it.copy(message = "Unload the current model before deleting a model.") }
            return
        }
        modelStatus.update { it.copy(deleting = model.sha256, message = "") }
        io.launch {
            val notice = try {
                store.delete(model, session)
                "Removed ${model.title} from Edge."
            } catch (invalid: ModelStore.InvalidImport) {
                invalid.message ?: "Restart Edge before deleting this model."
            } catch (_: Exception) { "Could not remove the model. Wait for unloading to finish and retry." }
            refreshModels()
            withContext(Dispatchers.Main.immediate) {
                modelStatus.update { it.copy(deleting = null, message = notice) }
            }
        }
    }

    internal fun importModel(model: ModelStore.Model, uri: Uri) {
        if (request != null || models.value.deleting != null || models.value.requesting != null) return
        if (uri.scheme != "content") {
            modelStatus.update { it.copy(message = "Choose a file in the Android document picker.") }
            return
        }
        val job = ImportRequest()
        request = job
        modelStatus.update { it.copy(copying = model.sha256, percent = 0, message = "") }
        io.launch {
            val outcome = try {
                val descriptor = contentResolver.openFileDescriptor(uri, "r", job.openSignal)
                    ?: throw IOException("Unavailable selection")
                ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { input ->
                    job.input.set(input)
                    store.install(model, input, job.cancelled::get) { bytes ->
                        val percent = (bytes * 100 / model.bytes).toInt()
                        if (modelStatus.value.percent != percent) {
                            modelStatus.update { it.copy(percent = percent) }
                        }
                    }
                }
                "Verified and installed ${model.title}."
            } catch (error: ModelStore.InvalidImport) {
                error.message ?: "This file could not be verified."
            } catch (_: SecurityException) {
                "The document provider denied access. Choose the file again."
            } catch (_: Exception) {
                if (job.cancelled.get()) "Import cancelled."
                else "Import failed. Check the selected model, file access and free storage."
            } finally {
                job.input.set(null)
            }
            refreshModels()
            withContext(Dispatchers.Main.immediate) {
                request = null
                modelStatus.update { it.copy(copying = null, percent = 0, message = outcome) }
            }
        }
    }

    internal fun cancelImport() {
        val job = request ?: return
        job.cancelled.set(true)
        io.launch {
            try {
                job.openSignal.cancel()
            } finally {
                try { job.input.get()?.close() } catch (_: IOException) { }
            }
        }
    }
}
