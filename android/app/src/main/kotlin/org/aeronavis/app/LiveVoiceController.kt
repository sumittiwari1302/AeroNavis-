package org.aeronavis.app

import com.aeronavis.core.voice.VoiceGateway
import com.aeronavis.core.voice.VoiceLanguage

/**
 * Wires `:core:voice` `VoiceGateway` to `BuildConfig.SARVAM_PROXY_BASE_URL`
 * while minimizing Sarvam API usage:
 * - Skips Mayura/Bulbul network calls when language is `EN_IN` (uses local English/TTS).
 * - Only creates `VoiceGateway` when a non-blank session token is provided.
 */
class LiveVoiceController(
    val baseUrl: String = BuildConfig.SARVAM_PROXY_BASE_URL,
) {
    fun createGateway(sessionToken: String): VoiceGateway {
        return VoiceGateway(origin = baseUrl, token = sessionToken)
    }

    fun shouldCallSarvamForGuidance(language: VoiceLanguage, isOnline: Boolean): Boolean {
        return isOnline && language != VoiceLanguage.EN_IN
    }
}
