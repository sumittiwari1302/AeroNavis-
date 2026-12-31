package org.aeronavis.app

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.media.*
import android.net.*
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.*
import com.aeronavis.core.voice.*
import kotlinx.coroutines.*

@Composable
internal fun VoiceQuery(gateway: VoiceGateway, language: VoiceLanguage?, search: (String) -> Long) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    var note by remember { mutableStateOf("") }
    var transcript by remember { mutableStateOf<String?>(null) }
    val bridge = remember(gateway,search) {
        VoiceDestinationSearchBridge(gateway.recognition, VoiceNavigationCoordinator(null)) {
            query -> search(query)
        }
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (!granted) note = "Microphone permission denied. Type a destination."
        else if (!context.online()) note = "Offline. Search by typing."
        else if (job == null) job = scope.launch {
            try {
                note = "Listening for four seconds…"
                val bytes = withContext(Dispatchers.IO) { recordQuery() }
                ensureActive()
                if (!context.online()) {
                    note = "Offline. Search by typing."
                    return@launch
                }
                note = "Transcribing…"
                val result = runInterruptible(Dispatchers.IO) {
                    bridge.transcribeForConfirmation(bytes, language ?: VoiceLanguage.EN_IN)
                }
                transcript = (result as? VoiceSearchOutcome.ReadyForConfirmation)?.transcript
                note = if (transcript == null) "Voice unavailable. Type a destination." else "Check the destination before searching."
            } catch (_: TimeoutCancellationException) {
                note = "Recording timed out. Type a destination."
            } catch (cancel: CancellationException) {
                note = "Cancelled"
                throw cancel
            } catch (_: Exception) {
                note = "Voice unavailable. Type a destination."
            } finally { job = null }
        }
    }
    DisposableEffect(context) {
        val lifecycle = (context as? LifecycleOwner)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                job?.cancel()
                transcript = null
            }
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer); job?.cancel() }
    }
    if (job != null) TextButton({ job?.cancel() }) { Text("Cancel voice request") }
    else TextButton({
        transcript = null
        if (context.online()) permission.launch(Manifest.permission.RECORD_AUDIO)
        else note = "Offline. Search by typing."
    }) { Text("Record and send a 4-second destination to Sarvam") }
    if (note.isNotBlank()) Text(note)
    transcript?.let { value ->
        OutlinedTextField(value, { transcript = it }, label = { Text("Destination transcript") })
        Button({
            if (bridge.confirmAndSearch(value) is VoiceSearchOutcome.SearchSubmitted) {
                transcript = null
                note = ""
            } else note = "Enter a valid destination."
        }) { Text("Confirm and search offline") }
    }
}

@SuppressLint("MissingPermission") // Activity result grants RECORD_AUDIO before dispatch.
private suspend fun recordQuery(): ByteArray = withTimeout(6000) {
    val min = AudioRecord.getMinBufferSize(16000,AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT)
    require(min > 0)
    val mic = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION,16000,
        AudioFormat.CHANNEL_IN_MONO,AudioFormat.ENCODING_PCM_16BIT,maxOf(min,8192))
    try {
        mic.startRecording()
        val pcm = ByteArray(4*32000)
        var i = 0
        while (i < pcm.size) {
            ensureActive()
            val n = mic.read(pcm,i,pcm.size-i,AudioRecord.READ_NON_BLOCKING)
            check(n >= 0)
            if (n == 0) delay(15)
            i += n
        }
        PcmClip.encode(pcm)
    } finally {
        mic.release()
    }
}
