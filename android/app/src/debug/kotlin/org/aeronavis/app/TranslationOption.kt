package org.aeronavis.app

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.aeronavis.core.voice.VoiceGateway
import com.aeronavis.core.voice.VoiceLanguage
import com.aeronavis.core.voice.VoiceNavigationCoordinator
import org.aeronavis.app.trip.coordinator.TripTranslation
import java.util.Locale

internal fun deviceTranslationLanguage(): VoiceLanguage? {
    if (BuildConfig.VOICE_PROXY_ORIGIN.isBlank()) return null
    val language = Locale.getDefault().language
    val code = if (language == "or") "od-IN" else "$language-IN"
    return VoiceLanguage.entries.firstOrNull { it != VoiceLanguage.EN_IN && it.code == code }
}

@Composable
internal fun TranslationOption(language: VoiceLanguage, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
        .toggleable(enabled, role = Role.Checkbox, onValueChange = change),
        verticalAlignment = Alignment.CenterVertically) {
        Checkbox(enabled, onCheckedChange = null)
        Text("Send turn instructions to Sarvam via AeroNavis for ${language.displayName} translation on this trip. Offline guidance stays in English.")
    }
}

internal fun Application.tripTranslation(language: VoiceLanguage, gateway: VoiceGateway): TripTranslation? {
    val translator = gateway.translation
    val connectivity = getSystemService(ConnectivityManager::class.java) ?: return null
    return TripTranslation(VoiceNavigationCoordinator(null, translator = translator), language) {
        connectivity.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
    }
}
