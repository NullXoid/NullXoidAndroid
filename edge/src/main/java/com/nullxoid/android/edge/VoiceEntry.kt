package com.nullxoid.android.edge

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.*
import android.speech.SpeechRecognizer
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.nullxoid.android.edge.vault.*
import kotlinx.coroutines.*

private const val RATE=16000
private const val CHANNEL=AudioFormat.CHANNEL_IN_MONO
private const val PCM=AudioFormat.ENCODING_PCM_16BIT
private const val SHORTCUT="voiceShortcut"

@Composable internal fun VoiceSettings() {
    val context=LocalContext.current
    val prefs=context.getSharedPreferences("appearance",Context.MODE_PRIVATE)
    var visible by remember { mutableStateOf(prefs.getBoolean(SHORTCUT,false)) }
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text("Voice shortcut on Journal home",Modifier.weight(1f))
        Switch(visible,{ visible=it; prefs.edit().putBoolean(SHORTCUT,it).apply() },
            Modifier.semantics {contentDescription="Show voice shortcut"})
    }
    val offered=remember { runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false) }
    Text(if(offered) "On-device speech is advertised. Provider privacy has not been verified."
        else "No on-device speech service detected.")
    Text("Private voice notes use the vault recorder. Automatic transcription is disabled.")
}

@Composable internal fun VoiceShortcut(controller: VaultController,view: VaultView) {
    if(LocalContext.current.getSharedPreferences("appearance",Context.MODE_PRIVATE).getBoolean(SHORTCUT,false))
        VoiceAction(controller,view)
}

@Composable internal fun VoiceAction(controller: VaultController,view: VaultView) {
    var open by remember(view.epoch){ mutableStateOf(false) }
    OutlinedButton({open=true},enabled=!view.busy) { Text("Voice note") }
    if(open) RecorderSheet(controller,view) { open=false }
}

// Single owner on the main thread. Non-blocking reads keep pause, lock and disposal synchronous.
private class Capture {
    private var source: AudioRecord?=null
    val memory=ByteArray(VaultStore.VOICE_BYTES)
    var size by mutableIntStateOf(0)
        private set
    var active by mutableStateOf(false)
        private set
    val full get()=size==memory.size

    @SuppressLint("MissingPermission")
    fun begin() {
        check(!full && source==null)
        val minimum=AudioRecord.getMinBufferSize(RATE,CHANNEL,PCM)
        check(minimum>0)
        val r=AudioRecord(MediaRecorder.AudioSource.MIC,RATE,CHANNEL,PCM,maxOf(minimum,32000))
        source=r
        try {
            check(r.state==AudioRecord.STATE_INITIALIZED)
            r.startRecording()
            check(r.recordingState==AudioRecord.RECORDSTATE_RECORDING)
            active=true
        } catch(failure: Exception) { pause();throw failure }
    }

    fun poll() {
        val r=source ?: return
        check(r.recordingState==AudioRecord.RECORDSTATE_RECORDING && r.activeRecordingConfiguration?.isClientSilenced!=true)
        val count=r.read(memory,size,minOf(8192,memory.size-size),AudioRecord.READ_NON_BLOCKING)
        check(count>=0 && count%2==0)
        size+=count
        if(full) pause()
    }
    fun pause(){
        val r=source
        source=null
        active=false
        if(r!=null) {
            runCatching { r.stop() }
            r.release()
        }
    }
    fun clear(){
        pause()
        memory.fill(0)
        size=0
    }
}

private enum class SaveMode(val label: String) { SOUND("Audio only"), BOTH("Audio and text"), TEXT("Text only") }

@Composable private fun RecorderSheet(controller: VaultController,v: VaultView,close: () -> Unit) {
    val context=LocalContext.current
    val owner=androidx.lifecycle.compose.LocalLifecycleOwner.current
    val capture=remember { Capture() }
    var text by remember { mutableStateOf("") }
    var mode by remember { mutableStateOf(SaveMode.SOUND) }
    var review by remember { mutableStateOf(false) }
    var confirm by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf("") }
    var requested by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED) }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        requested=false
        allowed=granted
        notice=if(granted) "Permission granted. Tap Record to begin." else "Microphone unavailable. You can still write in Journal."
    }
    DisposableEffect(capture) {
        val observer=LifecycleEventObserver { _,event ->
            if(event==Lifecycle.Event.ON_PAUSE && capture.active) {
                capture.pause()
                notice="Recording paused on interruption."
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer);capture.clear() }
    }
    LaunchedEffect(capture.active) {
        while(capture.active) {
            try { capture.poll() }
            catch(_: Exception) { capture.pause();notice="Recording interrupted. Review what was captured." }
            if(capture.full) { review=true;notice="Four-minute limit reached." }
            delay(40)
        }
    }
    fun cancel() {
        if(v.busy)return
        capture.pause()
        if(capture.size>0 || text.isNotBlank()) confirm=true else close()
    }
    CalendarSheet("Voice note",::cancel) {
        Text("Saves a separate private entry. Your current draft stays intact. Unsaved audio is cleared on lock or leaving Edge.")
        Text(if(capture.active)"Recording • Microphone on" else if(review)"Review" else if(capture.size>0)"Paused" else "Ready",
            Modifier.semantics { liveRegion=LiveRegionMode.Polite },color=MaterialTheme.colorScheme.primary,
            style=MaterialTheme.typography.titleLarge)
        Text(timerText(capture.size*1000L/(RATE*2))+" / 00:04:00 · "+(capture.size/1024)+" KiB")
        if(notice.isNotEmpty()) Text(notice)
        if(!review) {
            if(capture.active) Button({capture.pause()}) { Text("Pause") }
            else Button({
                if(!allowed) { requested=true;permission.launch(Manifest.permission.RECORD_AUDIO) }
                else try {
                    notice=""
                    capture.begin()
                } catch(_: Exception) { notice="Could not open the microphone. Check permission or another active recorder." }
            },enabled=!requested && !v.busy && !capture.full) {
                Text(if(!allowed)"Allow microphone" else if(capture.size==0)"Record" else "Resume")
            }
            OutlinedButton({capture.pause();review=true},enabled=capture.size>0){Text("Stop and review")}
        } else {
            PlayAudio(capture.memory,capture.size)
            Text("Automatic transcription is off. You can type or correct your own transcript here.")
            CalendarChoice("Keep",mode.label,!v.busy) { dismiss ->
                for(option in SaveMode.entries) TextButton({mode=option;dismiss()}){Text(option.label)}
            }
            if(mode!=SaveMode.SOUND) PrivateField("Your transcript",text,false,!v.busy,VaultStore.MAX_ENTRY_BYTES,4){text=it}
            if(mode==SaveMode.TEXT) Text("Only the text will be kept. Audio will be discarded.")
            if(mode==SaveMode.SOUND && text.isNotBlank()) Text("Audio only will discard the text you entered.")
            val withAudio=mode!=SaveMode.TEXT
            val space=remember(mode,capture.size) { !withAudio || controller.app.filesDir.usableSpace>capture.size*3L+1048576 }
            if(!space) Text("Low storage. Free space or choose Text only.")
            Button({
                val copy=if(withAudio) capture.memory.copyOf(capture.size) else null
                try {
                    controller.saveVoice(if(mode==SaveMode.SOUND)"Private audio recording" else text.trim(),copy) { close() }
                } finally { copy?.fill(0) }
            },enabled=!v.busy && space && (mode==SaveMode.SOUND || text.isNotBlank())) {Text("Save private entry")}
            if(v.message.isNotBlank()) Text(v.message)
        }
        TextButton(::cancel,enabled=!v.busy){Text("Cancel")}
    }
    if(confirm) ConfirmCalendar("Discard this recording and note?","Discard",{confirm=false}){capture.clear();close()}
}

@Composable internal fun VoicePlayback(controller: VaultController,entry: String) {
    var id by remember(entry){mutableStateOf<String?>(null)}
    var open by remember(entry){mutableStateOf(false)}
    LaunchedEffect(entry) {
        try { id=controller.readForScreen { store,_ -> store.voiceId(entry) } }
        catch(stop: CancellationException){throw stop}
        catch(_: Exception){id=null}
    }
    val ref=id ?: return
    if(!open) OutlinedButton({open=true}){Text("Listen to voice note")}
    else {
        var bytes by remember(ref){mutableStateOf<ByteArray?>(null)}
        var error by remember(ref){mutableStateOf(false)}
        LaunchedEffect(ref) {
            try { bytes=controller.readForScreen { store,_ -> store.attachment(ref) } }
            catch(stop: CancellationException){throw stop}
            catch(_: Exception){error=true}
        }
        DisposableEffect(ref){ onDispose { bytes?.fill(0) } }
        if(error) Text("Cannot open audio.")
        bytes?.let { PlayAudio(it,it.size) }
        TextButton({open=false}){Text("Close audio")}
    }
}

@Composable private fun PlayAudio(buffer: ByteArray,size: Int) {
    var playing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var track by remember { mutableStateOf<AudioTrack?>(null) }
    val owner=androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer=LifecycleEventObserver { _,event ->
            if(event==Lifecycle.Event.ON_PAUSE) { playing=false;runCatching { track?.pause() } }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer);runCatching { track?.pause() } }
    }
    LaunchedEffect(playing) {
        if(!playing)return@LaunchedEffect
        try {
            val sink=AudioTrack.Builder().setTransferMode(AudioTrack.MODE_STREAM)
                .setAudioFormat(AudioFormat.Builder().setEncoding(PCM).setSampleRate(RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(maxOf(16384,AudioTrack.getMinBufferSize(RATE,AudioFormat.CHANNEL_OUT_MONO,PCM))).build()
            track=sink
            try {
                sink.play()
                var sent=0
                withTimeout(size*1000L/(RATE*2)+7000) {
                    while(sent<size) {
                        val count=sink.write(buffer,sent,minOf(size-sent,8192),AudioTrack.WRITE_NON_BLOCKING)
                        check(count>=0)
                        sent+=count
                        delay(15)
                    }
                    while(sink.playbackHeadPosition<size/2) delay(25)
                }
            } finally { sink.release();track=null }
        } catch(_: TimeoutCancellationException) { failed=true }
          catch(stop: CancellationException){throw stop}
          catch(_: Exception){failed=true}
        playing=false
    }
    OutlinedButton({failed=false;playing=!playing}) {Text(if(playing)"Stop playback" else "Play audio")}
    if(failed) Text("Playback interrupted.")
}
