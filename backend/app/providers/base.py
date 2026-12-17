"""Provider interfaces. Workers only depend on these protocols; concrete providers are
selected at runtime by `registry.get_provider()` from env + admin AppConfig."""
from __future__ import annotations

from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Protocol, runtime_checkable


class ProviderError(Exception):
    """Raised by providers. `transient=True` means the job may be retried."""

    def __init__(self, message: str, transient: bool = False):
        super().__init__(message)
        self.transient = transient


class ProviderNotConfigured(ProviderError):
    def __init__(self, message: str):
        super().__init__(message, transient=False)


@dataclass
class Usage:
    units: float = 1
    unit_name: str = "request"
    estimated_cost_usd: float = 0.0


@dataclass
class MediaResult:
    path: Path
    content_type: str
    usage: Usage = field(default_factory=Usage)
    meta: dict[str, Any] = field(default_factory=dict)


@dataclass
class Capabilities:
    """What a provider supports. The app only shows options listed here."""
    styles: list[str] = field(default_factory=list)
    aspect_ratios: list[str] = field(default_factory=list)
    clip_durations_s: list[float] = field(default_factory=list)
    max_reference_images: int = 0
    image_to_video: bool = False
    native_audio: bool = False
    languages: list[str] = field(default_factory=list)
    voices: list[dict[str, Any]] = field(default_factory=list)
    diarization: bool = False
    pitch_control: bool = False
    extra: dict[str, Any] = field(default_factory=dict)


class _Base(Protocol):
    name: str
    is_demo: bool

    def capabilities(self) -> Capabilities: ...


@runtime_checkable
class ScriptGenerationProvider(_Base, Protocol):
    def generate_script(self, system: str, prompt: str, json_schema: dict) -> tuple[dict, Usage]: ...


@runtime_checkable
class ImageGenerationProvider(_Base, Protocol):
    def generate_image(self, prompt: str, width: int, height: int, out: Path,
                       reference_images: list[Path] | None = None) -> MediaResult: ...


@runtime_checkable
class VideoGenerationProvider(_Base, Protocol):
    def generate_clip(self, prompt: str, duration_s: float, width: int, height: int, out: Path,
                      first_frame: Path | None = None,
                      reference_images: list[Path] | None = None) -> MediaResult: ...


@runtime_checkable
class VoiceGenerationProvider(_Base, Protocol):
    def synthesize(self, text: str, voice_id: str, out: Path, speed: float = 1.0,
                   language: str = "en", emotion: str | None = None,
                   pitch: float | None = None) -> MediaResult: ...


@runtime_checkable
class TranscriptionProvider(_Base, Protocol):
    def transcribe(self, audio: Path, language: str | None = None) -> tuple[dict, Usage]: ...


@runtime_checkable
class LipSyncProvider(_Base, Protocol):
    def sync(self, video: Path, audio: Path, out: Path, offset_ms: int = 0) -> MediaResult: ...


@runtime_checkable
class VideoRenderingProvider(_Base, Protocol):
    def render(self, plan: dict, out: Path) -> MediaResult: ...
