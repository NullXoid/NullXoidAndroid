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
    val percent: Int = 0,
    val message: String = "",
)

private class ImportRequest {
    val cancelled = AtomicBoolean()
    val openSignal = CancellationSignal()
    val input = AtomicReference<InputStream?>()
}

class EdgeApplication : Application() {
    internal val vault by lazy { VaultController(this) { session.select(null) } }
    internal val store by lazy { ModelStore(File(noBackupFilesDir, "models")) }
    private val sessionState = MutableStateFlow<InferenceSession.View?>(null)
    internal val state = sessionState.asStateFlow()
    internal val session by lazy {
        InferenceSession(
            LiteRtBackend(store), Executors.newSingleThreadExecutor(),
            Executors.newSingleThreadScheduledExecutor(), 5000L,
        ) { sessionState.value = it }
    }
    private val modelStatus = MutableStateFlow(ModelStatus())
    internal val models = modelStatus.asStateFlow()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    // Selection and completion update this on the main thread.
    private var request: ImportRequest? = null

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

    internal fun importModel(model: ModelStore.Model, uri: Uri) {
        if (request != null) return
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
