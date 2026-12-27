package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.Destination
import com.nullxoid.android.edge.vault.PlanSource
import android.os.Bundle
import android.os.Process
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import kotlinx.coroutines.CancellationException
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.VaultPanel
import com.nullxoid.android.edge.vault.VaultPhase
import com.nullxoid.android.edge.vault.rememberVaultDocuments
import com.nullxoid.android.models.shared.ModelCatalog

class EdgeActivity : ComponentActivity() {
    private val edge get() = application as EdgeApplication

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val protection by edge.vault.state.collectAsState()
            JournalTheme(protection.preferences) {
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
        super.onStop()
    }
}

private data class EditRequest(val id: String?, val origin: EdgePage)

@Composable
private fun EdgeScreen(activity: ComponentActivity, edge: EdgeApplication, closeStalledProcess: () -> Unit) {
    val vault by edge.vault.state.collectAsState()
    val session by edge.state.collectAsState()
    val models by edge.models.collectAsState()
    val state = session ?: return
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    var removing by remember(vault.epoch) { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val model = ModelStore.CATALOG.find { it.sha256 == picking }
        picking = null
        if (model != null && uri != null) edge.importModel(model, uri)
    }
    val downloader = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        edge.downloadResult(result.resultCode, result.data)
    }
    val stalled = state.phase == InferenceSession.Phase.STALLED
    val canManage = !stalled && picking == null && models.copying == null &&
        models.requesting == null && models.deleting == null

    val removingModel = ModelStore.CATALOG.find { it.sha256 == removing }
    if (removingModel != null) {
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Delete ${removingModel.title} from Edge?") },
            text = { Text("You can download or import this model again.") },
            confirmButton = {
                Button(enabled = canManage && ModelStore.canDelete(state), onClick = {
                    removing = null
                    edge.deleteModel(removingModel)
                }) { Text("Delete model") }
            },
            dismissButton = { OutlinedButton(onClick = { removing = null }) { Text("Keep model") } },
        )
    }

    val pager = rememberPagerState { 2 }
    // A dock choice on the locked screen must never select the first private frame.
    val open = vault.phase == VaultPhase.OPEN
    var utility by remember(vault.epoch,open) { mutableStateOf<EdgePage?>(EdgePage.CALENDAR) }
    var selectedDay by remember(vault.epoch) { mutableStateOf(java.time.LocalDate.now()) }
    var showTimer by remember(vault.epoch) { mutableStateOf(false) }
    var memorySource by remember(vault.epoch) { mutableStateOf<PlanSource?>(null) }
    var editor by remember(vault.epoch) { mutableStateOf(false) }
    val browsing = remember(vault.epoch) { BrowserSession() }
    val searching = remember(vault.epoch) { SearchSession() }
    var memoryMatch by remember(vault.epoch) { mutableStateOf<String?>(null) }
    var calendarTab by remember(vault.epoch) { mutableStateOf(0) }
    var request by remember(vault.epoch) { mutableStateOf<EditRequest?>(null) }
    var deferred by remember(vault.epoch) { mutableStateOf<EditRequest?>(null) }
    var returnPage by remember(vault.epoch) { mutableStateOf(EdgePage.JOURNAL) }
    var openError by remember(vault.epoch) { mutableStateOf(false) }
    // These state holders are replaced on lock. Give the dock and chooser a new callback
    // with the same lifetime, even when the pager and the visible page haven't changed.
    val navigate: (EdgePage) -> Unit = remember(vault.epoch, open, pager) {
        { dest: EdgePage ->
            request = null
            memorySource = null
            memoryMatch = null
            calendarTab = 0
            if (dest == EdgePage.MEMORY) edge.chat.hide()
            if (dest==EdgePage.CALENDAR) editor=false
            when (dest) {
                EdgePage.JOURNAL, EdgePage.DISCUSS -> {
                    utility = null
                    pager.requestScrollToPage(dest.ordinal)
                }
                EdgePage.SEARCH, EdgePage.CALENDAR, EdgePage.MEMORY, EdgePage.SETTINGS -> utility = dest
            }
        }
    }
    LaunchedEffect(vault.epoch,vault.phase) { if(vault.phase==VaultPhase.LOCKED || vault.phase==VaultPhase.NEW) {
        editor=false
        utility=EdgePage.CALENDAR
        pager.requestScrollToPage(0)
    } }
    val openVault = { navigate(EdgePage.SETTINGS) }
    val documents = rememberVaultDocuments(edge.vault, openVault)
    fun edit(id: String?, from: EdgePage) {
        val wanted = EditRequest(id, from)
        if (vault.dirty && vault.draft.id != id) deferred = wanted else request = wanted
    }
    fun closeEditor() {
        editor = false
        navigate(returnPage)
        returnPage = EdgePage.JOURNAL
    }
    LaunchedEffect(request, vault.epoch) {
        val target = request ?: return@LaunchedEffect
        try {
            val entry = target.id?.let { id -> edge.vault.readForScreen { store, _ -> store.entry(id) } }
            if (target.id != null && entry == null) openError = true
            else if (edge.vault.beginEditing(entry)) {
                returnPage = target.origin
                editor = true
                navigate(EdgePage.JOURNAL)
            } else if (edge.vault.state.value.dirty) deferred = target
        } catch (stop: CancellationException) { throw stop }
        catch (_: Exception) { openError = true }
        request = null
    }
    val waiting = deferred
    var triedSaving by remember(waiting) { mutableStateOf(false) }
    if (waiting != null) AlertDialog(onDismissRequest = { deferred = null },
        title = { Text("Save your open draft?") },
        text = { Text(if (triedSaving && !vault.busy && vault.message.isNotEmpty()) vault.message
            else "You have unfinished writing. Save it to open the selected entry, or return to your draft.") },
        confirmButton = { TextButton(enabled = !vault.busy && vault.draft.body.isNotBlank(), onClick = {
            edge.invalidateJournalWork()
            triedSaving = true
            edge.vault.commitEntry { if (deferred == waiting) { deferred = null; request = waiting } }
        }) { Text("Save and open") } },
        dismissButton = { TextButton(onClick = { deferred = null; returnPage = EdgePage.JOURNAL; editor = true; navigate(EdgePage.JOURNAL) }) { Text("Resume draft") } })
    if (openError) AlertDialog(onDismissRequest = { openError = false },
        title = { Text("This entry is unavailable") }, confirmButton = { TextButton(onClick = { openError = false }) { Text("Close") } })
    val chat = edge.chat.state.collectAsState()
    var organizing by remember(vault.epoch) { mutableStateOf<OrganizeTarget?>(null) }
    val organization = edge.organizer.state.collectAsState()
    val trial = edge.trial.state.collectAsState()
    val processing by remember {
        androidx.compose.runtime.derivedStateOf {
            chat.value.phase in listOf(ChatPhase.SENDING, ChatPhase.GENERATING, ChatPhase.SAVING) ||
                organization.value.active || trial.value.running
        }
    }
    val status = orbState(open, state.phase, state.stopped, processing)
    FieldShell(edge.vault, vault, { day -> selectedDay=day; editor=false; navigate(EdgePage.CALENDAR) },
        { showTimer=true; editor=false; navigate(EdgePage.CALENDAR) }) {
    NavigationFeedback(vault.epoch, open, vault.preferences) { milestone ->
    if (open && vault.allowsChat()) organizing?.let { target ->
        ThoughtDialog(edge,target,state.phase,{ original ->
            organizing = null
            navigate(EdgePage.MEMORY)
            memorySource = original
        }) { organizing=null }
    }
    if (open && vault.allowsChat()) PlanningPanel(edge.vault) { day ->
        organizing = null
        selectedDay = day
        showTimer = false
        navigate(EdgePage.CALENDAR)
    }
    var connections by remember(vault.epoch) { mutableStateOf<com.nullxoid.android.edge.vault.CardAnchor?>(null) }
    if (open && vault.allowsChat()) connections?.let { anchor ->
        ConnectedCards(anchor,edge.vault,vault,{connections=null},
            journal={ id -> connections=null; edit(id,EdgePage.CALENDAR) },
            calendar={ day ->
                connections=null
                selectedDay=day
                showTimer=false
                navigate(EdgePage.CALENDAR)
            },
            memory={ id -> connections=null; navigate(EdgePage.MEMORY); memoryMatch=id })
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalCards provides { connections=it }) {
    EdgeNavigation(pager, utility, navigate, { utility = null }, vault.epoch, open, edge.vault::lock, status, milestone) { page ->
        if (page != EdgePage.SETTINGS) {
            if(!vault.allowsChat()) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=12.dp)) {
                    Text(page.title,style=MaterialTheme.typography.headlineLarge)
                    VaultPanel(activity,edge.vault,vault,documents,false,openVault) {}
                }
            } else when(page) {
                EdgePage.JOURNAL -> if (editor) JournalEditor(edge, vault, if (returnPage == EdgePage.JOURNAL) "Journal home" else "Back to ${returnPage.title}", ::closeEditor,
                    { id -> edge.chat.useEntry(id); navigate(EdgePage.DISCUSS) },
                    { id,rev -> organizing=OrganizeTarget.Entry(id,rev) })
                    else JournalBrowser(edge.vault, vault, browsing, false, { edit(it, EdgePage.JOURNAL) }, {
                        returnPage = EdgePage.JOURNAL; editor = true
                    })
                EdgePage.DISCUSS -> PrivateChatPanel(edge.chat, edge.vault, state.phase, { edit(it, EdgePage.DISCUSS) }, openVault, { ref ->
                    navigate(EdgePage.MEMORY)
                    memorySource = ref
                }, { id -> organizing=OrganizeTarget.Chat(id) })
                EdgePage.MEMORY -> key(vault.epoch,memoryMatch) {
                    MemoryCenter(edge.vault, memorySource, memoryMatch) { memorySource = null }
                }
                EdgePage.SEARCH -> VaultSearchPage(edge.vault,vault,searching,{edit(it,EdgePage.SEARCH)}) { hit,target,done ->
                    when (target) {
                        is Destination.Entry -> { edit(target.id,EdgePage.SEARCH); done(true) }
                        is Destination.Conversation -> edge.chat.openResult(hit,target) { ok ->
                            if (ok) navigate(EdgePage.DISCUSS)
                            done(ok)
                        }
                        is Destination.Calendar -> {
                            navigate(EdgePage.CALENDAR)
                            selectedDay=target.day
                            showTimer=false
                            calendarTab=target.tab
                            done(true)
                        }
                        is Destination.Memory -> {
                            navigate(EdgePage.MEMORY)
                            memoryMatch=target.id
                            done(true)
                        }
                    }
                }
                EdgePage.CALENDAR -> key(vault.epoch,selectedDay) {
                    CalendarPage(edge.vault,vault,selectedDay,showTimer,calendarTab) { showTimer=false }
                }
            }
            return@EdgeNavigation
        }
        Text("Vault and recovery",style=MaterialTheme.typography.titleLarge)
        VaultPanel(activity,edge.vault,vault,documents,true,openVault) {}
        if(vault.allowsChat()) { ClockSettings(); VoiceSettings(); JournalSettings(edge,vault) }
        HorizontalDivider()
        Text("Models",style=MaterialTheme.typography.titleLarge)
        for (model in ModelStore.CATALOG) {
            val installed = model.sha256 in models.installed
            val selected = edge.store.file(model) == state.selected
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(model.title, style = MaterialTheme.typography.titleMedium)
                if (model.id == ModelCatalog.RECOMMENDED_ID) {
                    Text("Recommended for chat · Start with Conservative",
                        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
                }
                Text(when (model.id) {
                    GEMMA_4_E2B -> "Experimental · 1,024 tokens minimum · text only"
                    QWEN_3_INT4 -> "Experimental · 1,024 tokens minimum · thinking off"
                    "gemma-3-270m-q8" -> "Experimental · topic changes can be unreliable"
                    else -> "Experimental · compact text model"
                })
                if (selected) {
                    val active = model.effectiveProfile(edge.contextProfile)
                    Text("${active.title} · ${active.context} context / ${active.output} output",
                        style = MaterialTheme.typography.labelMedium)
                }
                Text("${model.filename} · ${model.bytes / 1_000_000} MB")
                when {
                    models.copying == model.sha256 -> {
                        Text(if (models.percent == 100) "Verifying the private copy…" else "Importing · ${models.percent}%")
                        OutlinedButton(onClick = edge::cancelImport) { Text("Cancel import") }
                    }
                    installed -> {
                        OutlinedButton(
                            enabled = !stalled && models.deleting == null && !selected,
                            onClick = { edge.selectModel(model) },
                        ) { Text(if (selected) "Selected" else "Load on CPU") }
                        OutlinedButton(
                            enabled = canManage && ModelStore.canDelete(state),
                            onClick = { removing = model.sha256 },
                        ) { Text("Delete model") }
                    }
                    else -> {
                        OutlinedButton(enabled = canManage, onClick = {
                            edge.downloadModel(model) { downloader.launch(it) }
                        }) { Text("Download with NullXoid Models") }
                        OutlinedButton(enabled = canManage, onClick = {
                            picking = model.sha256
                            picker.launch(arrayOf("*/*"))
                        }) { Text("Import model file") }
                    }
                }
            }
        }
        if (models.message.isNotEmpty()) Text(models.message)
        HorizontalDivider()
        LocalInference(edge, state, closeStalledProcess)
    }
    }
    }
    }
}

@Composable
private fun LocalInference(edge: EdgeApplication, state: InferenceSession.View, closeStalledProcess: () -> Unit) {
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
    if (state.phase == InferenceSession.Phase.STALLED) {
        Button(onClick = closeStalledProcess) { Text("Close Edge") }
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
                onClick = { edge.selectModel(null) },
                enabled = state.selected != null,
            ) { Text("Unload") }
        }
    }
    if (state.text.isNotEmpty()) Text(state.text, style = MaterialTheme.typography.bodyLarge)
}
