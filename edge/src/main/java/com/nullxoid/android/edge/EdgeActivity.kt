package com.nullxoid.android.edge

import android.os.Bundle
import android.os.Process
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.VaultPanel
import com.nullxoid.android.ui.theme.NullXoidTheme

class EdgeActivity : ComponentActivity() {
    private val edge get() = application as EdgeApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            NullXoidTheme {
                EdgeScreen(this, edge) {
                    finishAndRemoveTask()
                    // User-selected recovery after an unacknowledged native operation.
                    Process.killProcess(Process.myPid())
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        edge.vault.foreground()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        edge.vault.interacted()
    }

    override fun onStop() {
        edge.vault.background()
        edge.session.select(null)
        super.onStop()
    }
}

@Composable
private fun EdgeScreen(activity: ComponentActivity, edge: EdgeApplication, closeStalledProcess: () -> Unit) {
    val session by edge.state.collectAsState()
    val models by edge.models.collectAsState()
    val state = session ?: return
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val model = ModelStore.CATALOG.find { it.sha256 == picking }
        picking = null
        if (model != null && uri != null) edge.importModel(model, uri)
    }
    val stalled = state.phase == InferenceSession.Phase.STALLED

    Scaffold { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("NullXoid Edge", style = MaterialTheme.typography.headlineLarge)
            VaultPanel(activity, edge.vault)
            HorizontalDivider()
            Text("Models", style = MaterialTheme.typography.titleLarge)
            for (model in ModelStore.CATALOG) {
                val installed = model.sha256 in models.installed
                val selected = edge.store.file(model) == state.selected
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(model.title, style = MaterialTheme.typography.titleMedium)
                    Text("${model.filename} · ${model.bytes / 1_000_000} MB")
                    when {
                        models.copying == model.sha256 -> {
                            Text(if (models.percent == 100) "Verifying the private copy…" else "Importing · ${models.percent}%")
                            OutlinedButton(onClick = edge::cancelImport) { Text("Cancel import") }
                        }
                        installed -> OutlinedButton(
                            enabled = !stalled && !selected,
                            onClick = { edge.session.select(edge.store.file(model)) },
                        ) { Text(if (selected) "Selected" else "Load on CPU") }
                        else -> OutlinedButton(
                            enabled = !stalled && models.copying == null && picking == null,
                            onClick = {
                                picking = model.sha256
                                picker.launch(arrayOf("*/*"))
                            },
                        ) { Text("Import model file") }
                    }
                }
            }
            if (models.message.isNotEmpty()) Text(models.message)
            HorizontalDivider()
            Text("Local inference", style = MaterialTheme.typography.titleLarge)
            val status = when (state.phase) {
                InferenceSession.Phase.EMPTY -> "Choose and load a model to run a sample."
                InferenceSession.Phase.LOADING -> "Verifying and loading the model…"
                InferenceSession.Phase.READY -> "Ready on CPU"
                InferenceSession.Phase.GENERATING -> "Generating…"
                InferenceSession.Phase.STOPPING -> "Waiting for generation to stop…"
                InferenceSession.Phase.UNLOADING -> "Unloading…"
                InferenceSession.Phase.FAILED, InferenceSession.Phase.STALLED -> state.error
            }
            Text(status)
            if (stalled) {
                Button(onClick = closeStalledProcess) { Text("Close prototype") }
            } else {
                for (sample in InferenceSession.Sample.values()) {
                    OutlinedButton(
                        onClick = { edge.session.run(sample) },
                        enabled = state.phase == InferenceSession.Phase.READY,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(sample.prompt) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Button(
                        onClick = edge.session::stop,
                        enabled = state.phase == InferenceSession.Phase.GENERATING,
                    ) { Text("Stop") }
                    OutlinedButton(
                        onClick = { edge.session.select(null) },
                        enabled = state.selected != null,
                    ) { Text("Unload") }
                }
            }
            if (state.text.isNotEmpty()) Text(state.text, style = MaterialTheme.typography.bodyLarge)
        }
    }
}
