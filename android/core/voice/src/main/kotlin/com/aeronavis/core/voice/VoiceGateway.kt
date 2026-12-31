package com.aeronavis.core.voice

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import java.io.IOException

/** Ephemeral AeroNavis session. The provider API key never enters Android. */
class VoiceGateway internal constructor(origin: String, token: String, base: OkHttpClient) {
    constructor(origin: String, token: String) : this(origin, token, OkHttpClient())

    private val endpoint = origin.toHttpUrl().also {
        require(it.isHttps && it.username.isEmpty() && it.password.isEmpty() &&
            it.encodedPath == "/" && it.query == null && it.fragment == null)
        require(validToken(token))
    }
    private val http = base.newBuilder().followRedirects(false).followSslRedirects(false).apply {
        interceptors().add(0) { chain ->
            val request = chain.request()
            val url = request.url
            if (!url.isHttps || url.host != endpoint.host || url.port != endpoint.port ||
                !url.encodedPath.startsWith("/api/v1/voice/")) throw IOException("Unexpected voice endpoint")
            chain.proceed(request.newBuilder().header("Authorization", "Bearer $token").build())
        }
    }.build()

    val recognition = SaarasTranscribeClient(origin, VoiceMultipartTransport(http))
    val translation = MayuraTranslator(origin, http)
    val speech = BulbulClient(origin, http)

    companion object {
        fun validToken(text: String) = text.length in 32..512 && text.all { it in '!'..'~' && it != ',' }
    }
}
