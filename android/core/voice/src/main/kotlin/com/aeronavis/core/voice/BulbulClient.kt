package com.aeronavis.core.voice

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaType
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Base64
import java.util.concurrent.TimeUnit

/** Mono PCM16, 16 kHz. Reject unexpected encodings before handing samples to AudioTrack. */
object PcmClip {
    fun encode(samples: ByteArray): ByteArray {
        require(samples.isNotEmpty() && samples.size % 2 == 0 && samples.size <= 960000)
        return ByteBuffer.allocate(44+samples.size).order(ByteOrder.LITTLE_ENDIAN)
            .put("RIFF".toByteArray()).putInt(36+samples.size).put("WAVEfmt ".toByteArray())
            .putInt(16).putShort(1).putShort(1).putInt(16000).putInt(32000).putShort(2).putShort(16)
            .put("data".toByteArray()).putInt(samples.size).put(samples).array()
    }

    fun decode(wav: ByteArray): ByteArray? {
        if (wav.size !in 46..960044 || wav.size % 2 != 0) return null
        val data = wav.copyOfRange(44,wav.size)
        return data.takeIf { data.any { it != 0.toByte() } && encode(it).contentEquals(wav) }
    }
}

class BulbulClient internal constructor(origin: String, client: OkHttpClient) {
    constructor(origin: String) : this(origin, OkHttpClient())

    private val endpoint = origin.toHttpUrl().apply {
        require(isHttps && username.isEmpty() && password.isEmpty() && encodedPath == "/" &&
            query == null && fragment == null)
    }.newBuilder().addPathSegments("api/v1/voice/synthesize").build()
    private val http = client.newBuilder().followRedirects(false).retryOnConnectionFailure(false)
        .callTimeout(2,TimeUnit.SECONDS).build()

    fun synthesize(text: String, language: VoiceLanguage): ByteArray? {
        val json = JsonObject().apply {
            addProperty("text",text)
            addProperty("target_language_code",language.code)
        }
        val req = Request.Builder().url(endpoint).header("Cache-Control","no-store")
            .post(json.toString().toRequestBody("application/json".toMediaType())).build()
        http.newCall(req).execute().use { response ->
            val body = response.body ?: return null
            if (response.code != 200 || body.source().request(1_400_000L)) return null
            val result = JsonParser.parseString(body.string()).asJsonObject
            if (result["language_code"]?.asString != language.code) return null
            val audio = result["audios"]?.asJsonArray?.singleOrNull()?.asString ?: return null
            return PcmClip.decode(Base64.getDecoder().decode(audio))
        }
    }
}
