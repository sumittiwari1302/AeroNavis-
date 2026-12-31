# Sarvam AI Proxy API Integration

## Client and gateway boundary

The release APK keeps network access disabled. Foreground guidance can use an installed English voice that reports offline capability. Audio is opt-in. Missing voice data, audio focus loss or unavailable online services leave visual guidance available.

For a controlled debug preview, configure `voiceProxyOrigin` with the trusted HTTPS gateway origin. The masked field accepts a temporary client session token issued by that gateway. It stays in memory. Do not enter a Sarvam key or server gateway credential. `VoiceGateway` confines authorization to voice requests on that HTTPS host and port and disables redirects. The gateway must authenticate and expire sessions, replace the client token before forwarding and enforce shared quotas. This repository does not issue sessions. Use a dedicated test account when validating the deployed gateway.

The backend accepts distinct 32–512 character printable ASCII credentials without spaces or commas. Duplicate client identities or secrets disable admission. Duplicate Authorization or Content-Length headers are rejected. The legacy default client's rate bucket has the same lifetime and locking as other clients. Input WAV files must have a readable PCM container and the declared frames must be present.

## Proxy deployment

POST routes require a trusted gateway to inject a Bearer token matching the private VOICE_GATEWAY_TOKEN or a configured per-client credential. Never ship this secret to a phone. Direct POSTs without admission fail. Deploy behind TLS and authenticated session admission, strip inbound credentials before injecting server credentials, cap body size and enforce a shared per-user quota. The proxy requires Content-Length and limits each gateway client to 60 operations per minute per process. Optional VOICE_GATEWAY_TOKENS entries are comma-separated client_id:token pairs. The legacy token shares the default bucket. Unsupported VOICE_RATE_LIMIT_BACKEND values return 503. It does not implement a distributed quota or authenticate end users. A missing key or token returns 503, invalid gateway credentials 401, missing length 411, over-limit input 413, excess traffic 429, malformed upstream success 502 and provider timeout 504. Do not log recordings, transcripts or headers.

Reviewed the official [Saaras REST](https://docs.sarvam.ai/api-reference/speech-to-text/transcribe), [Mayura](https://docs.sarvam.ai/api-reference/text/translate-text) and [Bulbul](https://docs.sarvam.ai/api-reference/text-to-speech/convert) contracts. The Android debug pilot offers an explicit four-second mono PCM query, cancellation and editable confirmation into the existing search revision. Speech is opt-in while preview is foregrounded. It uses focus, route and step identity, current freshness and a local non-network TTS voice when available. A stale or unsupported clip should leave the visual cue in place. Android accepts canonical PCM16 WAV at 16 kHz. The proxy rewrites validated mono 16 kHz PCM16 responses with a standard WAV header, discarding optional provider metadata and retaining the exact sample bytes. The transcription client uses a fixed-length multipart body, no redirects or automatic retries, a whole-call timeout and a 64 KiB reply cap. Test interruption, offline transition, duplicated cues, recording cancellation and resource release on devices. No live calls were made in this run. The language matrix uses test doubles.


This document describes the FastAPI proxy endpoints implemented in [app.py](../../backend/sarvam_proxy/app.py) and consumed by the Android `:core:voice` module.

## Local proxy checks

Use Python 3.12 with `backend/sarvam_proxy/requirements.txt`. From the repository root run
`python -m uvicorn backend.sarvam_proxy.app:app --http httptools --host 127.0.0.1 --port 8000 --env-file backend/sarvam_proxy/.env`.
Check `/docs` and `/api/v1/voice/languages`. These GETs do not prove authenticated voice requests work.
The proxy requests identity encoding, refuses compressed replies and stops reading responses over 3,000,000 bytes before JSON decoding. A single timeout covers connection, sending and reading. Test provider compatibility before deployment.

## Base Configuration

- The proxy fixes the provider origin at `https://api.sarvam.ai`.
- **Request timeout:** `SARVAM_TIMEOUT_SEC` (default `15` seconds)
- **Max audio upload size:** `MAX_AUDIO_BYTES` (default `5242880` bytes / 5 MiB)

## Endpoints

### 1. List Supported Languages

`GET /api/v1/voice/languages`

Returns the 11 supported languages and default Bulbul speaker (`shubh_enhi_ads`).

**Response (`200 OK`):**
```json
{
  "languages": [
    {
      "code": "en-IN",
      "name": "English (India)",
      "default_speaker": "shubh_enhi_ads"
    }
  ]
}
```

### 2. Speech-to-Text (`saaras:v4`)

`POST /api/v1/voice/transcribe`

Proxies multipart audio uploads to upstream `POST {SARVAM_BASE_URL}/speech-to-text` with `model="saaras:v4"`.

- **Content-Type:** `multipart/form-data`
- **Form fields:**
  - `file`: Audio binary (`audio/wav`, `audio/x-wav`, `audio/mpeg`, `audio/mp3`, `audio/ogg`, `audio/webm`)
  - `language_code`: One of the 11 supported codes (default `en-IN`)

**Response (`200 OK`):**
```json
{
  "transcript": "India Gate",
  "language_code": "en-IN"
}
```

**Error Codes:**
- `400`: Unsupported `language_code` or empty audio payload
- `413`: Audio payload exceeds `MAX_AUDIO_BYTES`
- `415`: Unsupported audio format
- `502`: Upstream speech service unavailable or failed
- `503`: `SARVAM_API_KEY` not configured
- `504`: Upstream speech service timed out

### 3. Text Translation (`mayura:v1`)

`POST /api/v1/voice/translate`

Proxies JSON translation requests to upstream `POST {SARVAM_BASE_URL}/translate` with `model="mayura:v1"`. If `source_language_code == target_language_code`, the proxy returns the input text directly without an upstream call.

**Request Body:**
```json
{
  "text": "Turn left in 200 meters",
  "source_language_code": "en-IN",
  "target_language_code": "hi-IN"
}
```

- `text`: 1 to 1000 characters

**Response (`200 OK`):**
```json
{
  "translated_text": "200 मीटर बाद बाएं मुड़ें",
  "original_text": "Turn left in 200 meters"
}
```

### 4. Text-to-Speech (`bulbul:v4-flash`)

`POST /api/v1/voice/synthesize`

Proxies JSON TTS requests to upstream `POST {SARVAM_BASE_URL}/text-to-speech` with `model="bulbul:v4-flash"`. The proxy maps the client’s `target_language_code` to upstream `language_code` and requests 16 kHz WAV. Legacy `shubh` selects the v4 default. See the [compatibility checks](SARVAM_COMPATIBILITY.md).

**Request Body:**
```json
{
  "text": "200 मीटर बाद बाएं मुड़ें",
  "target_language_code": "hi-IN",
  "speaker": "shubh_enhi_ads"
}
```

- `text`: 1 to 500 characters
- `speaker`: Optional; defaults to the language's `default_speaker` (`shubh_enhi_ads`)

**Response (`200 OK`):**
```json
{
  "audios": ["<base64-audio>"],
  "language_code": "hi-IN",
  "speaker": "shubh_enhi_ads"
}
```
