package org.aeronavis.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Handler
import android.os.Looper

/** Runs under the test APK's own UID. The shell-only request expires even if the test fails. */
class CompetingAudioReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        if (intent?.getBooleanExtra("request", false) != true) return
        val audio = context?.getSystemService(AudioManager::class.java) ?: return
        val attributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()
        val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(attributes).setOnAudioFocusChangeListener { }.build()
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        // Exercise an actual competing player without introducing audible test content.
        val silence = ByteArray(48000)
        val track: AudioTrack? = AudioTrack.Builder().setAudioAttributes(attributes)
            .setAudioFormat(AudioFormat.Builder().setSampleRate(16000)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
            .setTransferMode(AudioTrack.MODE_STATIC).setBufferSizeInBytes(silence.size).build()
        if (track == null || track.write(silence, 0, silence.size) != silence.size) {
            track?.release()
            audio.abandonAudioFocusRequest(focus)
            return
        }
        track.play()
        resultCode = 1
        val pending = goAsync()
        Handler(Looper.getMainLooper()).postDelayed({
            track.release()
            audio.abandonAudioFocusRequest(focus)
            pending.finish()
        }, 1500)
    }
}
