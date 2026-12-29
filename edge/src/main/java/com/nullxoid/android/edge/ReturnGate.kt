package com.nullxoid.android.edge

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.nullxoid.android.edge.vault.*

/** A page may advertise a section only while it is settled and has no sensitive overlay.
 * The controller receives a token and enum, never a lambda capturing the composition. */
internal val LocalReturnController = compositionLocalOf<VaultController?> { null }

@Composable
internal fun Returnable(area:ReturnArea, eligible:Boolean=true) {
    val controller=LocalReturnController.current ?: return
    if(!eligible)return
    val epoch=controller.state.value.epoch
    DisposableEffect(controller,epoch,area) {
        val token=Any()
        controller.registerSection(epoch,token,area)
        onDispose { controller.detachSection(token) }
    }
}

@Composable
internal fun ReturnPreference(controller:VaultController) {
    var enabled by remember(controller) { mutableStateOf(controller.offerReturn) }
    Text("Navigation",style=MaterialTheme.typography.titleLarge)
    Row(Modifier.fillMaxWidth().heightIn(min=56.dp).toggleable(enabled,role=Role.Switch) {
        controller.offerReturn=it
        enabled=it
    },verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end=12.dp)) {
            Text("Offer to return after unlock")
            Text("Keep a section shortcut in memory for up to five minutes. Lock vault clears it.",
                style=MaterialTheme.typography.bodyMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(enabled,null)
    }
}

/** Mount this *instead of* the private shell. No outgoing transition or model feedback. */
@Composable
internal fun VaultGate(offer:ReturnOffer?, phase:VaultPhase, decide:(Boolean)->Unit, content:@Composable ColumnScope.()->Unit) {
    val locked=phase==VaultPhase.LOCKED
    BackHandler(enabled=offer!=null) { decide(false) }
    Surface(Modifier.fillMaxSize().semantics { paneTitle=if(offer==null)"Vault" else "Welcome back" }) {
        Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal=22.dp,vertical=18.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(14.dp,Alignment.CenterVertically)) {
            Text(if(offer==null)"NullXoid Edge" else "Vault unlocked",
                color=MaterialTheme.colorScheme.primary,style=MaterialTheme.typography.labelLarge)
            Box(Modifier.testTag("screens").semantics { stateDescription=when(phase) {
                VaultPhase.LOCKED -> "Vault locked"
                VaultPhase.OPEN -> "Vault unlocked"
                else -> "Vault"
            } }) {
                NullXoidOrb(if(locked) OrbState.LOCKED else OrbState.EMPTY,false,58.dp)
            }
            Column(Modifier.widthIn(max=440.dp).fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(10.dp),
                horizontalAlignment=Alignment.CenterHorizontally) {
                if(offer==null)content() else {
                    PageHeading("Welcome back")
                    Text("Only the section was kept.",textAlign=TextAlign.Center)
                    Button({decide(true)},Modifier.fillMaxWidth().heightIn(min=48.dp)) {
                        Text("Continue to "+offer.area.label,textAlign=TextAlign.Center)
                    }
                    OutlinedButton({decide(false)},Modifier.fillMaxWidth().heightIn(min=48.dp)) { Text("Start in Calendar") }
                }
            }
        }
    }
}
