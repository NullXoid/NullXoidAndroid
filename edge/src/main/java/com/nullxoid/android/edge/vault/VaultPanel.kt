package com.nullxoid.android.edge.vault

import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

internal class VaultDocuments(val export: () -> Unit, val restore: () -> Unit)

@Composable
internal fun rememberVaultDocuments(controller: VaultController, openVault: () -> Unit): VaultDocuments {
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) {
        controller.picked(VaultPicker.EXPORT, it)
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) {
        controller.picked(VaultPicker.IMPORT, it)
    }
    val exportFile = {
        if (controller.preparePicker(VaultPicker.EXPORT)) {
            openVault()
            val date = LocalDateTime.now().format(DateTimeFormatter.ofPattern("uuuuMMdd-HHmmss"))
            try { export.launch("NullXoid-vault-$date.nxvault") }
            catch (_: android.content.ActivityNotFoundException) { controller.pickerUnavailable(VaultPicker.EXPORT) }
        }
    }
    val importFile = {
        if (controller.preparePicker(VaultPicker.IMPORT)) {
            openVault()
            try { importLauncher.launch(arrayOf("*/*")) }
            catch (_: android.content.ActivityNotFoundException) { controller.pickerUnavailable(VaultPicker.IMPORT) }
        }
    }
    return VaultDocuments(exportFile, importFile)
}

@Composable
internal fun VaultPanel(
    activity: ComponentActivity,
    controller: VaultController,
    view: VaultView,
    documents: VaultDocuments,
    vaultScreen: Boolean,
    openVault: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (view.phase != VaultPhase.OPEN && view.busy) {
            TextButton(onClick = controller::lock) { Text("Cancel") }
        }
        if (view.busy || view.phase == VaultPhase.CHECKING) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (view.message.isNotEmpty()) Text(view.message, style = MaterialTheme.typography.bodyMedium)
        key(view.epoch, view.phase, view.step) {
            when {
                view.phase == VaultPhase.HIDDEN || view.phase == VaultPhase.CHECKING -> Unit
                view.step != BackupStep.NONE -> {
                    if (vaultScreen || view.step == BackupStep.FIRST_BACKUP) {
                        RecoveryView(activity, controller, view, documents.export)
                    } else {
                        Button(onClick = openVault) { Text("Continue recovery in Vault") }
                    }
                }
                view.phase == VaultPhase.OPEN -> {
                    if (vaultScreen) VaultOptions(controller, view, documents) else content()
                }
                else -> {
                    val create = view.phase == VaultPhase.NEW
                    Text(if (create) "Protect entries with this phone’s screen lock. An encrypted backup and its recovery key let you move them to another phone."
                        else "Unlock with this phone’s screen lock or strong biometric.")
                    Button(enabled = !view.busy, onClick = { controller.unlock(activity, create) }) {
                        Text(if (create) "Set up vault" else "Unlock vault")
                    }
                    OutlinedButton(enabled = !view.busy, onClick = documents.restore) { Text("Restore encrypted backup") }
                }
            }
        }
    }
}

@Composable
private fun RecoveryView(activity: ComponentActivity, controller: VaultController, view: VaultView, exportFile: () -> Unit) {
    var typed by remember { mutableStateOf("") }
    var confirmReplace by remember { mutableStateOf(false) }
    when (view.step) {
        BackupStep.NONE -> Unit
        BackupStep.FIRST_BACKUP -> {
            Text("If you lose access to this phone, you need both an encrypted backup and its recovery key. NullXoid cannot reset a lost key.")
            Button(enabled = !view.busy, onClick = exportFile) { Text("Create encrypted backup") }
            TextButton(enabled = !view.busy, onClick = controller::continueWithoutBackup) { Text("Continue without a backup") }
        }
        BackupStep.SHOW_KEY -> {
            Text("Save this recovery key separately from your backup. You will need to enter it once to check your copy.")
            Text(view.revealedKey, style = MaterialTheme.typography.titleMedium)
            Text("The encrypted archive will be written to ${view.provider}. The provider may sync it to the cloud.")
            Button(onClick = controller::recordedKey) { Text("I saved the recovery key") }
            TextButton(onClick = controller::dismissBackup) { Text("Cancel backup") }
        }
        BackupStep.VERIFY_KEY, BackupStep.RESTORE_KEY -> {
            val restoring = view.step == BackupStep.RESTORE_KEY
            Text(if (restoring) "Enter the recovery key for the archive selected from ${view.provider}."
                else "Enter the recovery key from your saved copy to create this backup.")
            PrivateField("Recovery key", typed, secret = true, enabled = !view.busy) { typed = it }
            Button(enabled = !view.busy && typed.isNotBlank(), onClick = {
                when {
                    restoring && view.exists -> confirmReplace = true
                    restoring -> { controller.restore(activity, typed); typed = "" }
                    else -> { controller.export(typed); typed = "" }
                }
            }) { Text(if (restoring) "Restore vault" else "Verify and save backup") }
            TextButton(enabled = !view.busy, onClick = controller::dismissBackup) { Text("Cancel") }
            if (confirmReplace) {
                Confirm("Replace the current vault?", "A successful restore replaces this installation’s entries and drafts with the selected backup. A failed restore keeps the current vault.",
                    "Replace vault", onCancel = { confirmReplace = false }) {
                    confirmReplace = false
                    controller.restore(activity, typed)
                    typed = ""
                }
            }
        }
    }
}

@Composable
internal fun JournalEntries(controller: VaultController, view: VaultView) {
    var pending by remember { mutableStateOf<NoteDraft?>(null) }
    var delete by remember { mutableStateOf(false) }
    var shown by remember { mutableIntStateOf(12) }
    val select: (NoteDraft) -> Unit = { next ->
        if (view.dirty && view.draft != next) pending = next else controller.draft(next.id, next.body)
    }
    PrivateField(if (view.draft.id == null) "New journal entry" else "Edit journal entry", view.draft.body,
        secret = false, enabled = !view.busy, maxUtf8Bytes = VaultStore.MAX_ENTRY_BYTES) { controller.draft(view.draft.id, it) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Button(enabled = !view.busy && view.draft.body.isNotBlank(), onClick = controller::commitEntry) { Text("Save entry") }
        if (view.draft.id != null || view.draft.body.isNotEmpty()) {
            TextButton(enabled = !view.busy, onClick = { select(NoteDraft()) }) {
                Text(if (view.draft.id != null) "New entry" else "Discard draft")
            }
        }
    }
    if (view.draft.id != null) {
        TextButton(enabled = !view.busy, onClick = { delete = true }) { Text("Delete entry") }
    }
    if (view.entries.isNotEmpty()) {
        Text("Saved entries", style = MaterialTheme.typography.titleMedium)
        for (entry in view.entries.take(shown)) {
            val title = entry.body.trimStart().lineSequence().firstOrNull().orEmpty().take(100)
            OutlinedButton(enabled = !view.busy, onClick = { select(NoteDraft(entry.id, entry.body)) }) { Text(title) }
        }
        if (shown < view.entries.size) TextButton(onClick = { shown += 12 }) { Text("Show more entries") }
    }
    pending?.let { next ->
        Confirm("Discard unsaved edits?", "Your saved entries will stay in the vault.", "Discard edits",
            onCancel = { pending = null }) {
            pending = null
            controller.draft(next.id, next.body)
        }
    }
    if (delete) Confirm("Delete this entry?", "Its attachments will also be deleted. Earlier backups may contain a copy.", "Delete entry",
        onCancel = { delete = false }) {
        delete = false
        view.draft.id?.let(controller::deleteEntry)
    }
}

@Composable
private fun VaultOptions(controller: VaultController, view: VaultView, documents: VaultDocuments) {
    var menu by remember { mutableStateOf(false) }
    OutlinedButton(enabled = !view.busy, onClick = documents.export) { Text("Create encrypted backup") }
    OutlinedButton(enabled = !view.busy, onClick = documents.restore) { Text("Restore encrypted backup") }
    Column {
        TextButton(enabled = !view.busy, onClick = { menu = true }) { Text("Auto-lock · ${timeoutName(view.timeout)}") }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            for (seconds in listOf(0, 60, 300)) {
                DropdownMenuItem(text = { Text(timeoutName(seconds)) }, onClick = { menu = false; controller.setTimeout(seconds) })
            }
        }
    }
}

private fun timeoutName(seconds: Int) = when (seconds) {
    0 -> "Immediately on leaving"
    300 -> "5 minutes"
    else -> "1 minute"
}

@Composable
private fun Confirm(title: String, detail: String, action: String, onCancel: () -> Unit, onConfirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(title) },
        text = { Text(detail) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(action) } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } },
        properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn)
    )
}
