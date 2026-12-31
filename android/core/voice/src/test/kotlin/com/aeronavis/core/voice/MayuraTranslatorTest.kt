package com.aeronavis.core.voice

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class MayuraTranslatorTest {
    @Test fun gatewayAuthenticatesAllThreeRequestsWithoutProviderSecrets() {
        val paths = mutableSetOf<String>()
        val token = "t".repeat(32)
        val transport = OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            assertEquals("Bearer $token", request.header("Authorization"))
            assertNull(request.header("api-subscription-key"))
            assertFalse(request.url.toString().contains(token))
            paths.add(request.url.encodedPath.substringAfterLast('/'))
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(401)
                .message("Unauthorized").body("{}".toResponseBody()).build()
        }.build()
        assertThrows(IllegalArgumentException::class.java) { VoiceGateway(origin, "short") }
        val gateway = VoiceGateway(origin, token, transport)
        assertNull(gateway.translation.translate(english, VoiceLanguage.HI_IN))
        assertNull(gateway.speech.synthesize(english, VoiceLanguage.EN_IN))
        assertTrue(gateway.recognition.transcribe(byteArrayOf(1), VoiceLanguage.EN_IN) is TranscribeResult.Rejected)
        assertEquals(setOf("translate", "synthesize", "transcribe"), paths)
    }

    private val english = "Turn left at \"Park\" in 200 m"
    private val hindi = "200 मीटर बाद पार्क पर बाएँ मुड़ें"
    private val calls = AtomicInteger()
    private val origin = "https://proxy.example"

    private fun reply(text: String = hindi) = JsonObject().apply {
        addProperty("original_text", english)
        addProperty("translated_text", text)
    }.toString()

    private fun voice(answer: (JsonObject) -> Pair<Int, String>): VoiceNavigationCoordinator {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            calls.incrementAndGet()
            assertEquals("POST", req.method)
            assertEquals("$origin/api/v1/voice/translate", req.url.toString())
            assertNull(req.header("api-subscription-key"))
            val buffer = Buffer()
            req.body!!.writeTo(buffer)
            val json = JsonParser.parseString(buffer.readUtf8()).asJsonObject
            assertEquals(setOf("text", "source_language_code", "target_language_code"), json.keySet())
            assertEquals("en-IN", json["source_language_code"].asString)
            val (code, content) = answer(json)
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(code).message("Fixture")
                .body(content.toResponseBody()).build()
        }.build()
        return VoiceNavigationCoordinator(null, translator = MayuraTranslator(origin, client))
    }

    @Test fun cacheIsPerInstructionAndLanguageAndOfflineAlwaysReturnsEnglish() {
        val coordinator = voice { req ->
            val text = req["text"].asString
            val translation = when (req["target_language_code"].asString) {
                "hi-IN" -> if (text == english) hindi else "दाएँ मुड़ें"
                "ta-IN" -> "இடதுபுறம் திரும்பவும்"
                else -> error("Unexpected target")
            }
            200 to JsonObject().apply {
                addProperty("original_text", text)
                addProperty("translated_text", translation)
            }.toString()
        }
        repeat(2) {
            val result = coordinator.translateInstruction(english, VoiceLanguage.HI_IN, true)
            assertFalse(result.usedFallback)
            assertEquals(hindi, result.translatedText)
        }
        assertEquals(1, calls.get())
        val offline = coordinator.translateInstruction("Make a U-turn", VoiceLanguage.HI_IN, false)
        assertTrue(offline.usedFallback)
        assertEquals("Make a U-turn", offline.translatedText)
        assertEquals("இடதுபுறம் திரும்பவும்", coordinator.translateInstruction(english, VoiceLanguage.TA_IN, true).translatedText)
        assertEquals("दाएँ मुड़ें", coordinator.translateInstruction("Turn right", VoiceLanguage.HI_IN, true).translatedText)
        assertEquals(3, calls.get())
    }

    @Test fun failedAndMalformedResponsesNeverPoisonCache() {
        val failures = listOf(503 to "down", 302 to "redirect", 200 to "{", 200 to "{}",
            200 to reply(" "), 200 to reply(english), 200 to reply("x".repeat(17_000)),
            200 to """{"original_text":"unrelated","translated_text":"wrong"}""",
            200 to JsonParser.parseString(reply()).asJsonObject.apply { addProperty("translated_text", 1) }.toString())
        val coordinator = voice {
            when (val n = calls.get()) {
                1 -> throw SocketTimeoutException()
                else -> failures.getOrNull(n - 2) ?: (200 to reply())
            }
        }
        repeat(failures.size + 1) {
            coordinator.resetCircuits()
            val fallback = coordinator.translateInstruction(english, VoiceLanguage.HI_IN, true)
            assertTrue(fallback.usedFallback)
            assertEquals(english, fallback.translatedText)
        }
        coordinator.resetCircuits()
        assertEquals(hindi, coordinator.translateInstruction(english, VoiceLanguage.HI_IN, true).translatedText)
    }

    @Test fun englishOfflineAndInvalidTextSkipNetwork() {
        val coordinator = voice { error("Unexpected request") }
        assertFalse(coordinator.translateInstruction(english, VoiceLanguage.EN_IN, true).usedFallback)
        for (text in listOf("", "   ", "a".repeat(1001))) {
            assertEquals(text, coordinator.translateInstruction(text, VoiceLanguage.HI_IN, true).translatedText)
        }
        assertTrue(coordinator.translateInstruction(english, VoiceLanguage.HI_IN, false).usedFallback)
        assertEquals(0, calls.get())
        for (url in listOf("http://proxy.example", "https://key@proxy.example", "$origin?key=bad")) {
            assertThrows(IllegalArgumentException::class.java) { MayuraTranslator(url) }
        }
    }

    @Test fun concurrentIdenticalRequestsShareOneResponse() {
        val gate = CountDownLatch(1)
        val coordinator = voice {
            gate.await(3, TimeUnit.SECONDS)
            200 to reply()
        }
        val pool = Executors.newFixedThreadPool(4)
        try {
            val replies = List(4) {
                pool.submit<String> { coordinator.translateInstruction(english, VoiceLanguage.HI_IN, true).translatedText }
            }
            gate.countDown()
            replies.forEach { assertEquals(hindi, it.get(4, TimeUnit.SECONDS)) }
            assertEquals(1, calls.get())
        } finally {
            pool.shutdownNow()
        }
    }
}
