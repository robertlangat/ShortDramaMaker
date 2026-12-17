# AI provider configuration

Each production function has a provider interface in `backend/app/providers/base.py`. The concrete provider is picked by environment variable (`SCRIPT_PROVIDER`, `IMAGE_PROVIDER`, …). An admin can override it at runtime under **Configuration → AI providers**. The Android app only shows options that the active providers report through `/api/v1/config`.

Keys live only in the backend `.env`, never in the app.

| Function | Interface | Providers implemented | Status |
|---|---|---|---|
| Script | `ScriptGenerationProvider` | `dev`, `openai` | OpenAI adapter request shape unit-tested with a mocked HTTP transport; **not called against the live API** (no key available) |
| Image | `ImageGenerationProvider` | `dev`, `openai` | Implemented from the official reference; not live-tested |
| Video | `VideoGenerationProvider` | `dev`, `veo` (Gemini API) | Long-running-operation flow unit-tested with a mock; not live-tested |
| Voice | `VoiceGenerationProvider` | `dev`, `openai`, `elevenlabs` | Implemented from the official references; not live-tested |
| Transcription | `TranscriptionProvider` | `dev`, `openai` | Implemented; not live-tested |
| Lip sync | `LipSyncProvider` | `dev` only | **No commercial provider integrated** (see below) |
| Rendering | `VideoRenderingProvider` | `ffmpeg` | Fully tested (ffprobe-validated outputs) |
| Moderation | `services/moderation.py` | `keyword` baseline + optional `openai` | Keyword baseline tested |

`dev` providers exist so the whole workflow can be exercised without keys. Their scripts say `[DEMO]`, their images and videos carry a "DEMO PREVIEW" banner, their voices are a tone rather than speech, and every job using them returns `demo: true`, which the app shows as a "DEMO OUTPUT" badge. With `GENERATION_MODE=production` they are refused.

## OpenAI
Endpoints were checked against developers.openai.com in December 2026.
- Script: `POST /v1/chat/completions` with `response_format: {type: "json_schema", json_schema: {strict: true}}`. The schema is `SCRIPT_JSON_SCHEMA` in `app/schemas.py`. Every response is validated again with Pydantic, which checks sequential scenes, known speakers and duration limits. On a validation failure the model is retried once with the errors.
- Image: `POST /v1/images/generations`, or `/v1/images/edits` with repeated `image[]` parts when character reference images exist. The model is set by `OPENAI_IMAGE_MODEL`, default `gpt-image-2`. **`gpt-image-1` was shut down on 23 Oct 2026.**
- TTS: `POST /v1/audio/speech` (voices: alloy, ash, ballad, coral, echo, fable, onyx, nova, sage, shimmer, verse, marin, cedar; speed 0.25–4). **OpenAI lists `tts-1`, `tts-1-hd` and the `gpt-4o-mini-tts` snapshots as deprecated, with shutdown on 6 Jan 2027.** Set `OPENAI_TTS_MODEL` to the replacement OpenAI recommends before launch, or use ElevenLabs.
- Transcription: `POST /v1/audio/transcriptions`, `verbose_json`, segment timestamps. `whisper-1` does not separate speakers, so the app offers manual speaker assignment.
- Moderation (optional): `POST /v1/moderations` with `omni-moderation-latest`.

Models: `OPENAI_SCRIPT_MODEL` (default `gpt-5.6`), `OPENAI_IMAGE_MODEL`, `OPENAI_TTS_MODEL`, `OPENAI_TRANSCRIBE_MODEL`.

## Google Veo (Gemini API)
- `POST {base}/models/{GEMINI_VIDEO_MODEL}:predictLongRunning`, then `GET {base}/{operation}` until `done`. The video URI is at `response.generateVideoResponse.generatedSamples[0].video.uri`.
- Native aspect ratios are 16:9 and 9:16. Clip lengths are 4, 6 or 8 s; 8 s is required with reference images or 1080p.
- **The Veo 3.1 *preview* model IDs were shut down on 22 Oct 2026.** `GEMINI_VIDEO_MODEL` therefore has no default. Set it to a model your Google account can use, after checking ai.google.dev/gemini-api/docs/video. The docs now point to Gemini Omni Flash. If that model's request format differs, update `providers/gemini.py`, whose tests pin the expected request format.
- Clips longer than 8 s are produced as several scenes that the renderer joins. The renderer trims or holds frames so each clip matches its scene length.

## ElevenLabs
`POST /v1/text-to-speech/{voice_id}` with the `xi-api-key` header and `model_id` from `ELEVENLABS_MODEL_ID`. The voice list comes from `GET /v1/voices`, so the app shows the account's real voices. **Voice cloning is intentionally not exposed.** It needs ElevenLabs' voice-owner verification flow, which must be wired up before cloning is enabled.

## Lip sync
No lip-sync vendor's API docs or commercial terms were verified, so none was integrated. That follows the "never invent endpoints" rule. The demo provider muxes the dialogue onto the clip without moving the mouth. To add a vendor:
1. Implement `sync(video, audio, out, offset_ms)` in a new `providers/<vendor>.py`.
2. Register it in `providers/registry.py` under `"lipsync"`.
3. If the vendor calls back, add its signature scheme to `routers/webhooks.py`.

Veo models with native audio can also lip-sync dialogue written into the prompt. That is an option to evaluate.

## Webhooks
`POST /api/v1/webhooks/{provider}` checks `X-Signature: sha256=<hmac>` over the raw body with `WEBHOOK_SECRET_<PROVIDER>`, or `WEBHOOK_SECRET_GENERIC` as a fallback, and drops duplicate event IDs. Providers that use a different signing scheme need their own verifier.

## Cost monitoring
Set per-unit USD rates under **Configuration → provider_unit_costs_usd**, using keys like `"veo:video": 0.10` (per second), `"openai:voice": 0.000015` (per character) and `"openai:storyboard_image": 0.04`. Every provider call is logged in `provider_usage` and totalled on the Overview page.
