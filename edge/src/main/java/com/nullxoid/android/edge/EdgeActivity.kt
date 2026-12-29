package com.nullxoid.android.edge

import com.nullxoid.android.edge.vault.Destination
import com.nullxoid.android.edge.vault.PlanSource
import com.nullxoid.android.edge.vault.PlanTarget
import com.nullxoid.android.edge.vault.CardAnchor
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
        edge.vault.attachTask(taskId)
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
        if(isFinishing)edge.vault.forgetReturn()
        super.onStop()
    }
}

private data class EditRequest(val id: String?, val origin: EdgePage, val star: String?, val cards: CardAnchor?)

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

    // Recreate every private navigation owner on revocation, including a grace-period refresh.
    val open = vault.allowsChat()
    val visits = remember(vault.epoch,vault.phase==VaultPhase.OPEN) { EdgeVisits() }
    var connections by visits::cards
    var memorySource by visits::source
    var memoryMatch by visits::memory
    val editor = visits.editor
    val browsing = visits.browsing
    val searching = visits.searching
    var showTimer by remember(visits) { mutableStateOf(false) }
    var request by remember(visits) { mutableStateOf<EditRequest?>(null) }
    var deferred by remember(visits) { mutableStateOf<EditRequest?>(null) }
    var openError by remember(visits) { mutableStateOf(false) }
    val serial=visits.instance
    val ticket=vault.epoch
    fun current() = edge.vault.state.value.epoch==ticket && visits.instance==serial
    fun leaving() {
        request=null
        showTimer=false
    }
    fun follow(dest: EdgePage) {
        if(!current())return
        leaving()
        if(dest==EdgePage.MEMORY)edge.chat.hide()
        visits.follow(dest)
    }
    fun visitCalendar(target: Destination.Calendar, timer: Boolean=false) {
        if(!current())return
        follow(EdgePage.CALENDAR)
        visits.calendar=CalendarVisit(target.day,target.tab,target.plan,target.climb)
        showTimer=timer
    }
    // A local function reference can compare equal to the handler from a previous visit.
    // Give BackHandler a distinct callback whenever the route serial changes.
    val goBack: () -> Unit = remember(visits,serial) {
        { if(current()) { leaving(); visits.back() } }
    }
    val choose: (EdgePage)->Unit = { dest ->
        if(current() && visits.choose(dest)) {
            leaving()
            if(dest==EdgePage.MEMORY)edge.chat.hide()
        }
    }
    val openVault: () -> Unit = { if(visits.page!=EdgePage.SETTINGS)follow(EdgePage.SETTINGS) }
    val documents = rememberVaultDocuments(edge.vault, openVault)
    if(vault.phase==VaultPhase.HIDDEN)return
    if(vault.offer!=null || (!open && visits.page!=EdgePage.SETTINGS)) {
        VaultGate(vault.offer, vault.phase, decide={ accept ->
            vault.offer?.let { offer ->
                val area=edge.vault.decideReturn(offer,accept)
                if(area!=null)visits.resume(area)
            }
        }) {
            if(vault.phase==VaultPhase.LOCKED && vault.step==com.nullxoid.android.edge.vault.BackupStep.NONE)
                PageHeading("Vault locked")
            VaultPanel(activity,edge.vault,vault,documents,false,openVault) {}
            if(vault.phase==VaultPhase.OPEN) TextButton(onClick=edge.vault::lock) { Text("Lock vault") }
            if(!vault.busy && vault.step==com.nullxoid.android.edge.vault.BackupStep.NONE)
                TextButton(onClick=openVault) { Text("Settings") }
        }
        return
    }
    fun edit(id: String?, from: EdgePage, cards: CardAnchor?=null, linkedStar:String?=null) {
        if(!current() || request!=null)return
        val star=if(from==EdgePage.JOURNAL && id!=null) browsing.universe?.takeIf { it.detail }?.selected else null
        val wanted = EditRequest(id, from, linkedStar ?: star, cards)
        if (vault.dirty && vault.draft.id != id) deferred = wanted else request = wanted
    }
    fun resumeDraft() {
        if(!current())return
        deferred=null
        visits.follow(EdgePage.JOURNAL,edit=true)
    }
    LaunchedEffect(request, visits) {
        val target = request ?: return@LaunchedEffect
        try {
            val entry = target.id?.let { id -> edge.vault.readForScreen { store, _ -> store.entry(id) } }
            if(!current() || request!==target || visits.page!=target.origin)return@LaunchedEffect
            if (target.id != null && (entry == null || (target.star!=null && entry.star?.id!=target.star))) openError = true
            else if (edge.vault.beginEditing(entry)) {
                visits.follow(EdgePage.JOURNAL,edit=true,anchor=target.cards)
            } else if (edge.vault.state.value.dirty) deferred = target
        } catch (stop: CancellationException) { throw stop }
        catch (_: Exception) { if(current()) openError = true }
        finally { if(request===target) request=null }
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
            edge.vault.commitEntry { if (current() && deferred === waiting) { deferred = null; request = waiting } }
        }) { Text("Save and open") } },
        dismissButton = { TextButton(onClick = { resumeDraft() }) { Text("Resume draft") } })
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
    FieldShell(edge.vault, vault, { day -> visitCalendar(Destination.Calendar(day)) },
        { visitCalendar(Destination.Calendar(java.time.LocalDate.now(),1),true) }) {
    NavigationFeedback(vault.epoch, open, vault.preferences) { milestone ->
    if (open && vault.allowsChat()) organizing?.let { target ->
        ThoughtDialog(edge,target,state.phase,{ original ->
            organizing = null
            follow(EdgePage.MEMORY)
            memorySource = original
        }) { organizing=null }
    }
    if (open && vault.allowsChat()) PlanningPanel(edge.vault, moved={ item ->
        visits.calendar=CalendarVisit(item.day,target=PlanTarget(item.id,item.revision))
    }) { day ->
        organizing = null
        visitCalendar(Destination.Calendar(day))
    }
    if (open && vault.allowsChat()) connections?.let { anchor ->
        ConnectedCards(anchor,edge.vault,vault,{connections=null},
            journal={ id -> connections=null; edit(id,visits.page,anchor) },
            calendar={ plan ->
                visitCalendar(Destination.Calendar(plan.day,plan=PlanTarget(plan.id,plan.revision)))
            },
            memory={ id -> follow(EdgePage.MEMORY); memoryMatch=id })
    }
    val allowReturn=open && !status.busy && !processing && request==null && deferred==null &&
        !editor && !openError && connections==null && organizing==null && removing==null && canManage &&
        !vault.busy && vault.draftSaved
    androidx.compose.runtime.CompositionLocalProvider(LocalReturnController provides edge.vault.takeIf{allowReturn},
        LocalCards provides { connections=it },
        LocalClimbRoute provides { visitCalendar(it) }, LocalClimbEntry provides { linked -> edit(linked?.entry,EdgePage.CALENDAR,linkedStar=linked?.id) }) {
    EdgeNavigation(choose, goBack, visits, vault.epoch, open, edge.vault::lock, status, milestone, canSwipe=allowReturn) { page ->
        if (page != EdgePage.SETTINGS) {
            if(!vault.allowsChat()) {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(vertical=12.dp)) {
                    Text(page.title,style=MaterialTheme.typography.headlineLarge)
                    VaultPanel(activity,edge.vault,vault,documents,false,openVault) {}
                }
            } else when(page) {
                EdgePage.JOURNAL -> if (editor) JournalEditor(edge, vault, when {
                        visits.parent!=EdgePage.JOURNAL -> "Back to ${visits.parent.title}"
                        browsing.universe?.detail==true -> "Back to milestone"
                        else -> "Journal home"
                    }, goBack,
                    { id -> edge.chat.useEntry(id); follow(EdgePage.DISCUSS) },
                    { id,rev -> organizing=OrganizeTarget.Entry(id,rev) })
                    else JournalBrowser(edge.vault, vault, browsing, false, { edit(it, EdgePage.JOURNAL) }, {
                        resumeDraft()
                    })
                EdgePage.DISCUSS -> PrivateChatPanel(edge.chat, edge.vault, state.phase, { edit(it, EdgePage.DISCUSS) }, openVault, { ref ->
                    follow(EdgePage.MEMORY)
                    memorySource = ref
                }, { id -> organizing=OrganizeTarget.Chat(id) },visits)
                EdgePage.MEMORY -> key(vault.epoch,memoryMatch) {
                    MemoryCenter(edge.vault, memorySource, memoryMatch) { memorySource = null }
                }
                EdgePage.SEARCH -> VaultSearchPage(edge.vault,vault,searching,{edit(it,EdgePage.SEARCH)}) { hit,target,done ->
                    when (target) {
                        is Destination.Entry -> { edit(target.id,EdgePage.SEARCH); done(true) }
                        is Destination.Conversation -> edge.chat.openResult(hit,target) { ok ->
                            if (ok && current() && visits.page==EdgePage.SEARCH) follow(EdgePage.DISCUSS)
                            done(ok)
                        }
                        is Destination.Calendar -> {
                            visitCalendar(target)
                            done(true)
                        }
                        is Destination.Memory -> {
                            follow(EdgePage.MEMORY)
                            memoryMatch=target.id
                            done(true)
                        }
                    }
                }
                EdgePage.CALENDAR -> key(vault.epoch,visits.calendar) {
                    CalendarPage(edge.vault,vault,visits.calendar,showTimer) { showTimer=false }
                }
            }
            return@EdgeNavigation
        }
        Text("Vault and recovery",style=MaterialTheme.typography.titleLarge)
        VaultPanel(activity,edge.vault,vault,documents,true,openVault) {}
        if(vault.allowsChat()) { ReturnPreference(edge.vault); ClockSettings(); VoiceSettings(); JournalSettings(edge,vault) }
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
