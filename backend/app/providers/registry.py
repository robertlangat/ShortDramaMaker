"""Selects concrete providers from env defaults + admin overrides (AppConfig 'providers')."""
from __future__ import annotations

from typing import Any

from sqlalchemy.orm import Session

from app.config import get_settings
from app.providers import dev, elevenlabs, gemini, openai_provider
from app.providers.base import ProviderNotConfigured
from app.services import appconfig

REGISTRY: dict[str, dict[str, Any]] = {
    "script": {"dev": dev.DevScriptProvider, "openai": openai_provider.OpenAIScriptProvider},
    "image": {"dev": dev.DevImageProvider, "openai": openai_provider.OpenAIImageProvider},
    "video": {"dev": dev.DevVideoProvider, "veo": gemini.VeoVideoProvider},
    "voice": {"dev": dev.DevVoiceProvider, "openai": openai_provider.OpenAIVoiceProvider,
              "elevenlabs": elevenlabs.ElevenLabsVoiceProvider},
    "transcription": {"dev": dev.DevTranscriptionProvider,
                      "openai": openai_provider.OpenAITranscriptionProvider},
    # No commercial lip-sync API has been verified and contracted yet; see docs.
    "lipsync": {"dev": dev.DevLipSyncProvider},
    "render": {"ffmpeg": dev.FFmpegRenderingProvider},
}


def get_provider(db: Session | None, kind: str) -> Any:
    name = "ffmpeg" if kind == "render" else (
        appconfig.providers(db)[kind] if db is not None else getattr(get_settings(),
                                                                     f"{kind}_provider"))
    cls = REGISTRY[kind].get(name)
    if cls is None:
        raise ProviderNotConfigured(f"unknown {kind} provider '{name}'")
    provider = cls()
    if provider.is_demo and get_settings().generation_mode == "production":
        raise ProviderNotConfigured(
            f"{kind} provider is the demo provider but GENERATION_MODE=production")
    return provider


def available() -> dict[str, list[str]]:
    return {k: list(v) for k, v in REGISTRY.items()}
