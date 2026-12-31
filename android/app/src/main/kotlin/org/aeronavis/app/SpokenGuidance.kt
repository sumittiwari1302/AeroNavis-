package org.aeronavis.app

import android.media.*
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.*
import com.aeronavis.core.voice.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.StateFlow
import org.aeronavis.app.trip.coordinator.*
import java.util.Locale

/** Foreground guidance only. A new step or a pause cancels the previous utterance. */
@Composable
internal fun SpokenGuidance(journey: StateFlow<Journey>, client: BulbulClient? = null, online: () -> Boolean = { false }) {
    val context = LocalContext.current
    val lifecycle = (context as? LifecycleOwner)?.lifecycle ?: return
    val manager = context.getSystemService(AudioManager::class.java) ?: return
    val attributes = remember { AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build() }
    val ready = remember { CompletableDeferred<Boolean>() }
    val tts = remember { TextToSpeech(context.applicationContext) { ready.complete(it == TextToSpeech.SUCCESS) } }
    var active by remember { mutableStateOf(lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) }
    var last by remember(journey) { mutableStateOf<Pair<Long,Int>?>(null) }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            active = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); tts.shutdown() }
    }
    val state by journey.collectAsState()
    val key = state.route?.requestId?.let { it to state.announcementIndex }
    LaunchedEffect(active,key,state.stage) {
        if (!active || key == null || key == last || state.stage != Stage.GUIDING) return@LaunchedEffect
        fun valid(): Boolean {
            val current = journey.value
            val time = current.lastReliableNs ?: return false
            return current.stage == Stage.GUIDING && current.route?.requestId == key.first &&
                current.announcementIndex == key.second && SystemClock.elapsedRealtimeNanos()-time in 0 until 3_000_000_000L
        }
        if (client != null && online()) {
            withTimeoutOrNull(900) {
                while (valid() && journey.value.translation == null) delay(50)
            }
        }
        if (!valid()) return@LaunchedEffect
        val cue = journey.value
        val language = cue.translation?.targetLanguage ?: VoiceLanguage.EN_IN
        val text = cue.translation?.translatedText ?: cue.instruction ?: return@LaunchedEffect
        val samples = if (client == null || !online()) null else try {
            runInterruptible(Dispatchers.IO) { client.synthesize(text,language) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) { null }
        val task = coroutineContext.job
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(attributes)
            .setOnAudioFocusChangeListener { if (it < 0) task.cancel() }.build()
        var track: AudioTrack? = null
        try {
            if (samples == null && withTimeoutOrNull(1500) { ready.await() } != true) return@LaunchedEffect
            if (!valid() || manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
                return@LaunchedEffect
            if (samples != null) {
                val pcm = AudioTrack.Builder().setAudioAttributes(attributes)
                    .setAudioFormat(AudioFormat.Builder().setSampleRate(16000)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(samples.size).build()
                track = pcm
                if (pcm.write(samples,0,samples.size) != samples.size || !valid()) return@LaunchedEffect
                pcm.play()
                last = key
                delay(samples.size / 32L + 100)
            } else {
                val voice = tts.voices?.firstOrNull { !it.isNetworkConnectionRequired &&
                    it.locale.language == Locale.forLanguageTag(language.code.replace("od-","or-")).language }
                    ?: return@LaunchedEffect
                if (tts.setVoice(voice) != TextToSpeech.SUCCESS || !valid()) return@LaunchedEffect
                tts.setAudioAttributes(attributes)
                if (tts.speak(text,TextToSpeech.QUEUE_FLUSH,null,key.toString()) == TextToSpeech.SUCCESS) {
                    last = key
                    delay(250)
                    withTimeoutOrNull(30000) { while (tts.isSpeaking) delay(100) }
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: RuntimeException) {
            // Focus or output device lost. The visual cue remains authoritative.
        } finally {
            track?.release()
            tts.stop()
            manager.abandonAudioFocusRequest(focus)
        }
    }
}
