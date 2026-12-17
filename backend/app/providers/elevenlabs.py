"""ElevenLabs text-to-speech: POST /v1/text-to-speech/{voice_id} with `xi-api-key`,
JSON {text, model_id, voice_settings}; returns audio bytes (mp3 by default).
Voice cloning is NOT exposed here: it requires verified authorization from the voice owner,
which must be implemented with ElevenLabs' own verification flow before enabling."""
from __future__ import annotations

from pathlib import Path

import httpx

from app.config import get_settings
from app.providers.base import Capabilities, MediaResult, ProviderNotConfigured, Usage
from app.providers.http_util import check, client, wrap_network


class ElevenLabsVoiceProvider:
    name = "elevenlabs"
    is_demo = False

    def capabilities(self) -> Capabilities:
        voices = []
        s = get_settings()
        if s.elevenlabs_api_key:
            try:
                with client(20) as c:
                    r = check(c.get(f"{s.elevenlabs_base_url}/v1/voices",
                                    headers={"xi-api-key": s.elevenlabs_api_key}), "elevenlabs")
                for v in r.json().get("voices", []):
                    labels = v.get("labels") or {}
                    voices.append({"id": v["voice_id"], "name": v.get("name"),
                                   "gender": labels.get("gender"), "accent": labels.get("accent"),
                                   "preview_url": v.get("preview_url"),
                                   "languages": ["multilingual"]})
            except Exception:  # noqa: BLE001 - capability listing must never crash the app
                voices = []
        return Capabilities(voices=voices, languages=["en", "sw", "fr", "es", "ar", "pt", "hi",
                                                      "de"], pitch_control=False)

    def synthesize(self, text: str, voice_id: str, out: Path, speed: float = 1.0,
                   language: str = "en", emotion: str | None = None,
                   pitch: float | None = None) -> MediaResult:
        s = get_settings()
        if not s.elevenlabs_api_key:
            raise ProviderNotConfigured("ELEVENLABS_API_KEY is not set")
        body = {"text": text, "model_id": s.elevenlabs_model_id,
                "voice_settings": {"stability": 0.45, "similarity_boost": 0.8,
                                   "speed": max(0.7, min(1.2, speed))}}
        try:
            with client(120) as c:
                r = check(c.post(f"{s.elevenlabs_base_url}/v1/text-to-speech/{voice_id}",
                                 params={"output_format": "mp3_44100_128"},
                                 headers={"xi-api-key": s.elevenlabs_api_key}, json=body),
                          "elevenlabs")
        except httpx.HTTPError as exc:
            raise wrap_network(exc, "elevenlabs") from exc
        out.write_bytes(r.content)
        return MediaResult(out, "audio/mpeg", Usage(len(text), "character"))
