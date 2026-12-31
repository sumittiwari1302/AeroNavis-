"""Exercise every proxy endpoint with a network-free provider fixture."""

import base64
import io
import json
import re
import shutil
import unittest
import wave
from pathlib import Path
from unittest.mock import patch

import httpx

from . import app as proxy
from .languages import SUPPORTED_LANGUAGES
from .verify_matrix import FORMATS, ProbeFailure, decode_wav, encode, probe, transcribe

CODES = ["en-IN", "hi-IN", "bn-IN", "gu-IN", "kn-IN", "ml-IN", "mr-IN", "od-IN", "pa-IN", "ta-IN", "te-IN"]


def fixture_wav(rate=16000, silent=False):
    buf = io.BytesIO()
    with wave.open(buf, "wb") as wav:
        wav.setparams((1, 2, rate, 0, "NONE", ""))
        wav.writeframes((b"\0\0" if silent else b"\x01\x02") * rate)
    return base64.b64encode(buf.getvalue()).decode("ascii")


class MatrixTests(unittest.IsolatedAsyncioTestCase):
    def test_android_pcm_contract_strips_optional_wav_chunks(self):
        pcm = base64.b64decode(fixture_wav())
        # A legal RIFF metadata chunk changes the data offset. Android accepts
        # only a canonical 44-byte header and the validated PCM frames.
        chunk = b"JUNK" + (4).to_bytes(4, "little") + b"info"
        extra = pcm[:4] + (len(pcm) - 8 + len(chunk)).to_bytes(4, "little") + pcm[8:36] + chunk + pcm[36:]
        body = json.dumps({"audios": [base64.b64encode(extra).decode()]}).encode()
        output = proxy._response(bytearray(body), "audios")
        self.assertEqual(base64.b64decode(output["audios"][0])[:44], pcm[:44])
        self.assertEqual(base64.b64decode(output["audios"][0])[44:], pcm[44:])

    async def asyncSetUp(self):
        self.enterContext(patch.dict("os.environ", {"VOICE_GATEWAY_TOKEN": "x" * 32}))
        self.enterContext(patch.object(proxy, "_rate_limiter", proxy.SlidingWindowRateLimiter()))
        self.calls = []
        self.code = "en-IN"
        self.clip = fixture_wav()
        self.mime = "audio/wav"
        self.speaker = "shubh_enhi_ads"

        def fake(request):
            self.assertEqual(request.method, "POST")
            self.assertEqual(request.headers["api-subscription-key"], "fixture")
            self.calls.append(request.url.path)
            code = self.code
            if request.url.path == "/translate":
                payload = json.loads(request.content)
                self.assertEqual(
                    payload["source_language_code"], "hi-IN" if code == "en-IN" else "en-IN"
                )
                self.assertEqual(payload["target_language_code"], code)
                self.assertEqual(payload["model"], "mayura:v1")
                return httpx.Response(200, json={"translated_text": "fixture phrase"})
            if request.url.path == "/text-to-speech":
                self.assertEqual(
                    json.loads(request.content),
                    {
                        "text": "fixture phrase",
                        "language_code": code,
                        "model": "bulbul:v4-flash",
                        "speaker": self.speaker,
                        "speech_sample_rate": 16000,
                        "output_audio_codec": "wav",
                    },
                )
                return httpx.Response(200, json={"audios": [self.clip]})
            self.assertEqual(request.url.path, "/speech-to-text")
            for field, value in (("language_code", code), ("model", "saaras:v4")):
                self.assertIn(f'name="{field}"\r\n\r\n{value}\r\n'.encode(), request.content)
            self.assertIn(f"Content-Type: {self.mime}\r\n".encode(), request.content)
            self.assertIn(self.audio, request.content)
            return httpx.Response(200, json={"language_code": code, "transcript": "Fixture phrase."})

        self.audio = base64.b64decode(self.clip)
        self.enterContext(patch.object(proxy, "_get_api_key", return_value="fixture"))
        self.enterContext(
            patch.object(
                proxy,
                "_upstream_client",
                lambda: httpx.AsyncClient(transport=httpx.MockTransport(fake)),
            )
        )
        self.client = await self.enterAsyncContext(
            httpx.AsyncClient(
                transport=httpx.ASGITransport(app=proxy.app),
                base_url="https://local.invalid",
                headers={"Authorization": "Bearer " + "x" * 32},
            )
        )

    async def test_missing_secrets_and_bad_replies(self):
        with patch.dict("os.environ", {"VOICE_GATEWAY_TOKEN": ""}):
            self.assertEqual(
                (await self.client.post("/api/v1/voice/translate", json={})).status_code, 503
            )
        with patch.object(
            proxy,
            "_upstream_client",
            lambda: httpx.AsyncClient(
                transport=httpx.MockTransport(
                    lambda request: httpx.Response(200, json={"audios": ["invalid"]})
                )
            ),
        ):
            voice = await self.client.post(
                "/api/v1/voice/synthesize", json={"text": "test", "target_language_code": "hi-IN"}
            )
            self.assertEqual(voice.status_code, 502)
            transcript = await self.client.post(
                "/api/v1/voice/transcribe", files={"file": ("query.wav", self.audio, "audio/wav")}
            )
            self.assertEqual(transcript.status_code, 502)

    async def test_conflicting_credentials_and_invalid_unicode(self):
        token = "x" * 32
        with patch.dict("os.environ", {"VOICE_GATEWAY_TOKENS": f"second:{token}"}):
            self.assertFalse(proxy._configured_tokens())
        response = await self.client.post(
            "/api/v1/voice/translate",
            headers=[("authorization", f"Bearer {token}"), ("authorization", "other")],
            json={"text": "test", "target_language_code": "hi-IN"},
        )
        self.assertEqual(response.status_code, 401)
        with self.assertRaises(proxy.HTTPException) as caught:
            proxy._response(bytearray(br'{"translated_text":"\ud800"}'), "translated_text")
        self.assertEqual(caught.exception.status_code, 502)
        self.assertFalse(self.calls)

    async def test_admission_and_upstream_failures(self):
        url = "/api/v1/voice/translate"
        payload = {"text": "sample", "target_language_code": "hi-IN"}
        denied = await self.client.post(url, json=payload, headers={"Authorization": "invalid"})
        self.assertEqual(denied.status_code, 401)
        with patch.object(proxy, "CALLS_PER_MINUTE", 0):
            self.assertEqual((await self.client.post(url, json=payload)).status_code, 429)

        def timeout(request):
            raise httpx.ReadTimeout("private upstream message")

        for handler, expected in [
            (timeout, 504),
            (lambda r: httpx.Response(200, json={}), 502),
            (lambda r: httpx.Response(200, content=b"private"), 502),
            (lambda r: httpx.Response(403, content=b"private"), 502),
        ]:
            with patch.object(
                proxy,
                "_upstream_client",
                lambda handler=handler: httpx.AsyncClient(transport=httpx.MockTransport(handler)),
            ):
                reply = await self.client.post(url, json=payload)
                self.assertEqual(reply.status_code, expected)
                self.assertNotIn("private", reply.text)
        self.assertFalse(self.calls)

    async def test_rejects_oversized_stream_before_reading_tail(self):
        consumed = []

        class Stream(httpx.AsyncByteStream):
            async def __aiter__(self):
                for index in range(5):
                    consumed.append(index)
                    yield b"x" * 1_000_000

        def upstream(request):
            return httpx.Response(200, stream=Stream())

        with patch.object(
            proxy,
            "_upstream_client",
            lambda: httpx.AsyncClient(transport=httpx.MockTransport(upstream)),
        ):
            reply = await self.client.post(
                "/api/v1/voice/translate", json={"text": "turn", "target_language_code": "hi-IN"}
            )
        self.assertEqual(reply.status_code, 502)
        self.assertEqual(consumed, [0, 1, 2, 3])

    async def test_catalog_matches_both_android_enums(self):
        self.assertEqual(set(CODES), set(SUPPORTED_LANGUAGES))
        catalog = (await self.client.get("/api/v1/voice/languages")).json()["languages"]
        self.assertEqual(len(catalog), 11)
        self.assertEqual({entry["default_speaker"] for entry in catalog}, {self.speaker})
        root = Path(__file__).resolve().parents[2] / "android"
        for path in (
            "core/voice/src/main/kotlin/com/aeronavis/core/voice/VoiceModels.kt",
            "feature/voice-search/src/main/kotlin/org/aeronavis/voicesearch/VoiceSearchModels.kt",
        ):
            entries = re.findall(r'[A-Z]+_IN\("([a-z]+-IN)", "([^"]+)"\)', (root / path).read_text())
            self.assertCountEqual(entries, [(row["code"], row["name"]) for row in catalog])

    async def test_all_language_round_trips(self):
        for code in CODES:
            with self.subTest(code=code):
                self.code = code
                audio, _, score = await probe(self.client, code)
                self.assertEqual(audio, self.audio)
                self.assertEqual(score, 1.0)
        self.assertEqual(self.calls, ["/translate", "/text-to-speech", "/speech-to-text"] * 11)

    async def test_speaker_override_and_legacy_name(self):
        for requested, expected in (
            ("shubh", "shubh_enhi_ads"),
            ("simran_en_customer", "simran_en_customer"),
        ):
            self.speaker = expected
            response = await self.client.post(
                "/api/v1/voice/synthesize",
                json={
                    "text": "fixture phrase",
                    "target_language_code": self.code,
                    "speaker": requested,
                },
            )
            self.assertEqual(response.json()["speaker"], expected)

    async def test_invalid_inputs_do_not_reach_upstream(self):
        for path, data in [
            (
                "translate",
                {"text": "sample", "source_language_code": "zz-IN", "target_language_code": "en-IN"},
            ),
            ("synthesize", {"text": "sample", "target_language_code": "or-IN"}),
        ]:
            response = await self.client.post("/api/v1/voice/" + path, json=data)
            self.assertEqual(response.status_code, 400)
        for mime, data, status in [
            ("audio/wav", b"", 400),
            ("audio/wav", b"RIFFbroken", 415),
            ("audio/x-wav", self.audio[:-3], 415),
            ("text/plain", b"sample", 415),
            ("audio/wav", b"x" * (proxy.MAX_AUDIO_BYTES + 1), 413),
        ]:
            response = await self.client.post(
                "/api/v1/voice/transcribe", files={"file": ("clip", data, mime)}
            )
            self.assertEqual(response.status_code, status)
        self.assertFalse(self.calls)

    def test_invalid_audio_fails_verification(self):
        for value in [[], ["!"], [fixture_wav(8000)], [fixture_wav(silent=True)], [self.clip[:-12]]]:
            with self.assertRaises((ProbeFailure, ValueError, wave.Error)):
                decode_wav(value)

    @unittest.skipUnless(shutil.which("ffmpeg"), "ffmpeg required for alternate audio encodings")
    async def test_all_upload_formats(self):
        self.assertEqual(set(FORMATS) | {"audio/wav"}, proxy.ALLOWED_AUDIO_TYPES)
        for mime, (ext, codec) in FORMATS.items():
            with self.subTest(mime=mime):
                self.mime = mime
                self.audio = encode(base64.b64decode(self.clip), ext, codec)
                self.assertTrue(
                    self.audio.startswith(
                        {
                            "wav": b"RIFF",
                            "mp3": b"ID3",
                            "ogg": b"OggS",
                            "webm": b"\x1aE\xdf\xa3",
                        }[ext]
                    )
                )
                await transcribe(self.client, self.code, self.audio, "fixture phrase", mime, ext)
