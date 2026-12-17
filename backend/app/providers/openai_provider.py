"""OpenAI adapters (script, image, voice, transcription).

Endpoints used (checked against developers.openai.com API reference, Dec 2026):
  POST /v1/chat/completions   response_format={"type":"json_schema", json_schema:{strict:true}}
  POST /v1/images/generations and /v1/images/edits (repeated `image[]` parts), b64_json output
  POST /v1/audio/speech       model, voice, input (<=4096 chars), response_format, speed 0.25-4
  POST /v1/audio/transcriptions  verbose_json with segment timestamps
Model names are configuration (OPENAI_*_MODEL) because OpenAI retires models over time;
check the deprecations page before deploying.
"""
from __future__ import annotations

import base64
import json
from pathlib import Path

import httpx

from app.config import get_settings
from app.providers.base import (
    Capabilities,
    MediaResult,
    ProviderError,
    ProviderNotConfigured,
    Usage,
)
from app.providers.http_util import check, client, wrap_network
from app.schemas import ASPECT_RATIOS, STYLES

OPENAI_VOICES = ["alloy", "ash", "ballad", "coral", "echo", "fable", "onyx", "nova", "sage",
                 "shimmer", "verse", "marin", "cedar"]


def _headers() -> dict[str, str]:
    key = get_settings().openai_api_key
    if not key:
        raise ProviderNotConfigured("OPENAI_API_KEY is not set")
    return {"Authorization": f"Bearer {key}"}


def _url(path: str) -> str:
    return f"{get_settings().openai_base_url.rstrip('/')}{path}"


class OpenAIScriptProvider:
    name = "openai"
    is_demo = False

    def capabilities(self) -> Capabilities:
        return Capabilities(languages=["en", "sw", "fr", "es", "ar", "pt", "hi", "de", "en-sw"])

    def generate_script(self, system: str, prompt: str, json_schema: dict) -> tuple[dict, Usage]:
        s = get_settings()
        body = {
            "model": s.openai_script_model,
            "messages": [{"role": "system", "content": system},
                         {"role": "user", "content": prompt}],
            "response_format": {"type": "json_schema",
                                "json_schema": {"name": "drama_script", "strict": True,
                                                "schema": json_schema}},
        }
        try:
            with client(180) as c:
                r = check(c.post(_url("/chat/completions"), headers=_headers(), json=body),
                          "openai")
        except httpx.HTTPError as exc:
            raise wrap_network(exc, "openai") from exc
        data = r.json()
        msg = data["choices"][0]["message"]
        if msg.get("refusal"):
            raise ProviderError(f"model refused: {msg['refusal'][:300]}")
        if data["choices"][0].get("finish_reason") == "length":
            raise ProviderError("script was truncated (max tokens)", transient=True)
        try:
            parsed = json.loads(msg["content"])
        except (TypeError, json.JSONDecodeError) as exc:
            raise ProviderError("model returned invalid JSON", transient=True) from exc
        usage = data.get("usage", {})
        return parsed, Usage(usage.get("total_tokens", 0), "token")


def _image_size(width: int, height: int) -> str:
    ratio = width / height
    if ratio < 0.85:
        return "1024x1536"
    if ratio > 1.15:
        return "1536x1024"
    return "1024x1024"


class OpenAIImageProvider:
    name = "openai"
    is_demo = False

    def capabilities(self) -> Capabilities:
        return Capabilities(styles=STYLES, aspect_ratios=list(ASPECT_RATIOS),
                            max_reference_images=4)

    def generate_image(self, prompt: str, width: int, height: int, out: Path,
                       reference_images: list[Path] | None = None) -> MediaResult:
        s = get_settings()
        size = _image_size(width, height)
        try:
            with client(240) as c:
                if reference_images:
                    files = [("image[]", (p.name, p.read_bytes(), "image/png"))
                             for p in reference_images[:4]]
                    r = c.post(_url("/images/edits"), headers=_headers(), files=files,
                               data={"model": s.openai_image_model, "prompt": prompt,
                                     "size": size, "n": "1"})
                else:
                    r = c.post(_url("/images/generations"), headers=_headers(),
                               json={"model": s.openai_image_model, "prompt": prompt,
                                     "size": size, "n": 1})
                check(r, "openai")
        except httpx.HTTPError as exc:
            raise wrap_network(exc, "openai") from exc
        item = r.json()["data"][0]
        if "b64_json" not in item:
            raise ProviderError("image response missing b64_json")
        out.write_bytes(base64.b64decode(item["b64_json"]))
        return MediaResult(out, "image/png", Usage(1, "image"), {"size": size})


class OpenAIVoiceProvider:
    name = "openai"
    is_demo = False

    def capabilities(self) -> Capabilities:
        return Capabilities(
            voices=[{"id": v, "name": v.title(), "gender": "varies", "accent": "american",
                     "languages": ["multilingual"]} for v in OPENAI_VOICES],
            languages=["en", "sw", "fr", "es", "ar", "pt", "hi", "de"], pitch_control=False,
            extra={"emotion_via_instructions": True},
        )

    def synthesize(self, text: str, voice_id: str, out: Path, speed: float = 1.0,
                   language: str = "en", emotion: str | None = None,
                   pitch: float | None = None) -> MediaResult:
        s = get_settings()
        voice = voice_id if voice_id in OPENAI_VOICES else "alloy"
        body: dict = {"model": s.openai_tts_model, "voice": voice, "input": text[:4096],
                      "response_format": "mp3", "speed": max(0.25, min(4.0, speed))}
        if emotion and "gpt-4o" in s.openai_tts_model:
            body["instructions"] = f"Speak with a {emotion} tone."
        try:
            with client(120) as c:
                r = check(c.post(_url("/audio/speech"), headers=_headers(), json=body), "openai")
        except httpx.HTTPError as exc:
            raise wrap_network(exc, "openai") from exc
        out.write_bytes(r.content)
        return MediaResult(out, "audio/mpeg", Usage(len(text), "character"))


class OpenAITranscriptionProvider:
    name = "openai"
    is_demo = False

    def capabilities(self) -> Capabilities:
        return Capabilities(languages=["en", "sw", "fr", "es", "ar", "pt", "hi", "de"],
                            diarization=False)

    def transcribe(self, audio: Path, language: str | None = None) -> tuple[dict, Usage]:
        s = get_settings()
        data = {"model": s.openai_transcribe_model, "response_format": "verbose_json",
                "timestamp_granularities[]": "segment"}
        if language:
            data["language"] = language.split("-")[0]
        try:
            with client(600) as c, audio.open("rb") as fh:
                r = check(c.post(_url("/audio/transcriptions"), headers=_headers(),
                                 data=data, files={"file": (audio.name, fh)}), "openai")
        except httpx.HTTPError as exc:
            raise wrap_network(exc, "openai") from exc
        j = r.json()
        segs = [{"start": sg["start"], "end": sg["end"], "text": sg["text"].strip(),
                 "speaker": None} for sg in j.get("segments", [])]
        dur = float(j.get("duration") or (segs[-1]["end"] if segs else 0))
        return ({"text": j.get("text", ""), "segments": segs, "duration": dur,
                 "language": j.get("language")}, Usage(dur / 60, "minute"))
