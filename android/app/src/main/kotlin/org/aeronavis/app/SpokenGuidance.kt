package org.aeronavis.app

import android.media.*
import android.os.SystemClock
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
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
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, _ ->
            active = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); tts.shutdown() }
    }
    val state by journey.collectAsState()
    val key = state.route?.requestId?.let { it to state.announcementIndex }
    val approvedText = state.instruction
    LaunchedEffect(active, key, state.stage, approvedText) {
        val owner = trips.activeTrip(journey.value.tripId) ?: return@LaunchedEffect
        if (!active || key == null || !owner.canAnnounce(key)) return@LaunchedEffect
        fun valid() = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED) &&
            owner.currentAnnouncement(key) && journey.value.instruction == approvedText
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
            // Spoken directions must stop on duck requests as well as full focus loss.
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener { change ->
                if (change < 0) task.cancel()
            }.build()
        var track: AudioTrack? = null
        try {
            if (samples == null && withTimeoutOrNull(1500) { ready.await() } != true) return@LaunchedEffect
            if (!owner.canAnnounce(key) || !valid() || manager.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED)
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
                owner.playbackStarted(key)
                val end = SystemClock.elapsedRealtime() + samples.size / 32L + 100
                while (valid() && SystemClock.elapsedRealtime() < end) delay(50)
            } else {
                val locale = Locale.forLanguageTag(language.code.replace("od-", "or-"))
                val voice = tts.voices?.filter {
                    !it.isNetworkConnectionRequired && it.locale.language == locale.language &&
                        TextToSpeech.Engine.KEY_FEATURE_NOT_INSTALLED !in it.features.orEmpty()
                }?.maxByOrNull { if (it.locale.country == locale.country) 1 else 0 }
                    ?: return@LaunchedEffect
                if (tts.setVoice(voice) != TextToSpeech.SUCCESS || !valid()) return@LaunchedEffect
                tts.setAudioAttributes(attributes)
                // Queue acceptance does not mean the engine started speaking. Use a
                // distinct ID per attempt so late callbacks cannot acknowledge another cue.
                val token = java.util.UUID.randomUUID().toString()
                val started = CompletableDeferred<Boolean>()
                val ended = CompletableDeferred<Unit>()
                val progress = object : UtteranceProgressListener() {
                    override fun onStart(id: String?) {
                        if (id == token) started.complete(true)
                    }
                    override fun onDone(id: String?) {
                        if (id == token) {
                            started.complete(false)
                            ended.complete(Unit)
                        }
                    }
                    override fun onError(id: String?) = onDone(id)
                    override fun onStop(id: String?, interrupted: Boolean) = onDone(id)
                }
                if (tts.setOnUtteranceProgressListener(progress) != TextToSpeech.SUCCESS ||
                    !valid() || tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, token) != TextToSpeech.SUCCESS)
                    return@LaunchedEffect
                withTimeoutOrNull(3000) {
                    while (!started.isCompleted && valid()) delay(25)
                }
                if (!started.isCompleted || !started.await() || !valid()) return@LaunchedEffect
                owner.playbackStarted(key)
                withTimeoutOrNull(30000) { while (!ended.isCompleted && valid()) delay(50) }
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
