@file:JvmName("DebugVoiceAccess")

package org.aeronavis.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.Composable

internal fun Context.online(): Boolean {
    val manager = getSystemService(ConnectivityManager::class.java) ?: return false
    return manager.getNetworkCapabilities(manager.activeNetwork)
        ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
}

@Composable
internal fun GatewayCredential(proxy: String, token: String, update: (String) -> Unit) {
    androidx.compose.material3.OutlinedTextField(
        value = token, onValueChange = { if (it.length <= 512) update(it) },
        label = { androidx.compose.material3.Text("Gateway session token for $proxy") },
        singleLine = true,
        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation()
    )
}
