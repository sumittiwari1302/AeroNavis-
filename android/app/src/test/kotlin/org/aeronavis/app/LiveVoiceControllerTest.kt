package org.aeronavis.app

import com.aeronavis.core.voice.VoiceLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveVoiceControllerTest {
    @Test
    fun skipsSarvamGuidanceCallsForEnglishOrOffline() {
        val controller = LiveVoiceController()
        assertEquals("https://aeronavis.onrender.com", BuildConfig.SARVAM_PROXY_BASE_URL)
        assertFalse(controller.shouldCallSarvamForGuidance(VoiceLanguage.EN_IN, isOnline = true))
        assertFalse(controller.shouldCallSarvamForGuidance(VoiceLanguage.HI_IN, isOnline = false))
        assertTrue(controller.shouldCallSarvamForGuidance(VoiceLanguage.HI_IN, isOnline = true))
    }
}
