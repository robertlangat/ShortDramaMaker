"""Google Veo via the Gemini API (long-running operation).

Per ai.google.dev/gemini-api/docs/veo (checked Dec 2026):
  POST {base}/models/{model}:predictLongRunning   header x-goog-api-key
       {"instances":[{"prompt":..., "image":..., "referenceImages":[...]}],
        "parameters":{"aspectRatio":"9:16"|"16:9", "resolution":..., "durationSeconds":...}}
  GET  {base}/{operation.name} until done
  video uri: response.generateVideoResponse.generatedSamples[0].video.uri (download with key)
Google retired the Veo 3.1 *preview* model ids on 2026-10-22, so GEMINI_VIDEO_MODEL has no
default: set it to a model your account can use and confirm its parameters first.
Only 16:9 and 9:16 are native; other ratios are generated at the nearest native ratio and
reframed by the renderer (shown in the app as "reframed").
"""
from __future__ import annotations

import base64
import time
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
from app.schemas import STYLES


def _img(p: Path) -> dict:
    mime = "image/png" if p.suffix.lower() == ".png" else "image/jpeg"
    return {"bytesBase64Encoded": base64.b64encode(p.read_bytes()).decode(), "mimeType": mime}


class VeoVideoProvider:
    name = "veo"
    is_demo = False
    poll_interval_s = 10.0
    max_wait_s = 900.0

    def capabilities(self) -> Capabilities:
        return Capabilities(styles=STYLES, aspect_ratios=["9:16", "16:9"],
                            clip_durations_s=[4, 6, 8], image_to_video=True,
                            max_reference_images=3, native_audio=True)

    def _cfg(self) -> tuple[str, str, str]:
        s = get_settings()
        if not s.gemini_api_key:
            raise ProviderNotConfigured("GEMINI_API_KEY is not set")
        if not s.gemini_video_model:
            raise ProviderNotConfigured("GEMINI_VIDEO_MODEL is not set")
        return s.gemini_base_url.rstrip("/"), s.gemini_api_key, s.gemini_video_model

    def generate_clip(self, prompt: str, duration_s: float, width: int, height: int, out: Path,
                      first_frame: Path | None = None,
                      reference_images: list[Path] | None = None) -> MediaResult:
        base, key, model = self._cfg()
        aspect = "9:16" if height > width else "16:9"
        native = min(self.capabilities().clip_durations_s, key=lambda d: abs(d - duration_s))
        if reference_images:
            native = 8  # documented requirement when reference images are used
        instance: dict = {"prompt": prompt}
        if first_frame:
            instance["image"] = _img(first_frame)
        if reference_images:
            instance["referenceImages"] = [{"image": _img(p), "referenceType": "asset"}
                                           for p in reference_images[:3]]
        body = {"instances": [instance],
                "parameters": {"aspectRatio": aspect, "durationSeconds": str(native)}}
        headers = {"x-goog-api-key": key}
        try:
            with client(120) as c:
                r = check(c.post(f"{base}/models/{model}:predictLongRunning", headers=headers,
                                 json=body), "veo")
                op_name = r.json()["name"]
                deadline = time.monotonic() + self.max_wait_s
                while True:
                    op = check(c.get(f"{base}/{op_name}", headers=headers), "veo").json()
                    if op.get("done"):
                        break
                    if time.monotonic() > deadline:
                        raise ProviderError("veo operation timed out", transient=True)
                    time.sleep(self.poll_interval_s)
                if "error" in op:
                    raise ProviderError(f"veo error: {op['error'].get('message', '')[:300]}")
                samples = (op.get("response", {}).get("generateVideoResponse", {})
                           .get("generatedSamples", []))
                if not samples:
                    raise ProviderError("veo returned no video (possibly filtered by safety)")
                uri = samples[0]["video"]["uri"]
                dl = check(c.get(uri, headers=headers), "veo")
                out.write_bytes(dl.content)
        except httpx.HTTPError as exc:
            raise wrap_network(exc, "veo") from exc
        return MediaResult(out, "video/mp4", Usage(native, "second"),
                           {"native_duration": native, "native_aspect": aspect,
                            "operation": op_name})
