"""DEMO providers. They exist so the whole workflow can be exercised locally without paid
API credentials. Every artefact they produce is visibly or audibly labelled DEMO, jobs that
use them are flagged `demo=True`, and the registry refuses them when GENERATION_MODE=production.
They never pretend to be real AI output."""
from __future__ import annotations

import hashlib
import json
import random
import re
import shutil
import textwrap
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

from app.providers.base import Capabilities, MediaResult, Usage
from app.rendering import ffmpeg
from app.schemas import ASPECT_RATIOS, CAMERA_SHOTS, STYLES

STYLE_COLORS = {
    "cinematic_realistic": ((24, 28, 48), (139, 92, 246)),
    "photorealistic_drama": ((30, 30, 36), (200, 160, 120)),
    "cartoon_3d": ((34, 211, 238), (236, 72, 153)),
    "cartoon_2d": ((250, 204, 21), (236, 72, 153)),
    "anime_inspired": ((59, 7, 100), (236, 72, 153)),
    "african_cartoon": ((180, 83, 9), (250, 204, 21)),
    "black_and_white": ((20, 20, 20), (200, 200, 200)),
}


def _font(size: int):
    p = ffmpeg.font_path()
    return ImageFont.truetype(p, size) if p else ImageFont.load_default()


class DevScriptProvider:
    name = "dev"
    is_demo = True

    def capabilities(self) -> Capabilities:
        return Capabilities(languages=["en"], extra={"note": "template-based demo writer"})

    def generate_script(self, system: str, prompt: str, json_schema: dict) -> tuple[dict, Usage]:
        ctx = json.loads(prompt.split("CONTEXT_JSON:", 1)[1]) if "CONTEXT_JSON:" in prompt else {}
        idea = ctx.get("idea", "An unexpected story")
        genre = ctx.get("genre", "family_drama")
        duration = float(ctx.get("duration_s", 30))
        op = ctx.get("operation")
        existing = ctx.get("existing_script")
        rng = random.Random(hashlib.sha256((idea + str(op)).encode()).hexdigest())
        if existing and op:
            return self._rewrite(existing, op, ctx, rng), Usage()
        names = ctx.get("character_names") or rng.sample(
            ["Amani", "Zawadi", "Baraka", "Neema", "Jabari", "Imani", "Kofi", "Ayana"], 2)
        while len(names) < 2:
            names.append("Narrator Friend")
        a, b = names[0], names[1]
        n_scenes = max(2, min(40, round(duration / 7.5)))
        per = round(duration / n_scenes, 2)
        beats = ["setup", "complication", "reveal", "climax", "resolution"]
        scenes = []
        for i in range(n_scenes):
            beat = beats[min(len(beats) - 1, int(i / n_scenes * len(beats)))]
            speaker, other = (a, b) if i % 2 == 0 else (b, a)
            scenes.append({
                "number": i + 1,
                "description": f"[DEMO] {beat.title()} beat: {idea[:160]}",
                "location": rng.choice(["City apartment", "Office lobby", "Village market",
                                        "Rooftop at dusk", "Restaurant"]),
                "characters": [a, b],
                "dialogue": [
                    {"character": speaker, "line": f"({beat}) We need to talk about this.",
                     "emotion": rng.choice(["serious", "hopeful", "surprised"])},
                    {"character": other, "line": "Then tell me the truth.", "emotion": "tense"},
                ],
                "camera_angle": CAMERA_SHOTS[i % len(CAMERA_SHOTS)],
                "camera_movement": "slow push-in" if i % 2 else "static",
                "lighting": rng.choice(["warm practicals", "golden hour", "cool moonlight"]),
                "emotions": "tension rising",
                "actions": f"{speaker} steps closer; {other} looks away.",
                "duration_s": per,
            })
        script = {
            "title": f"[DEMO] {idea.split('.')[0][:60].strip().title()}",
            "summary": f"[DEMO SCRIPT — generated without an AI provider] {idea}",
            "hook": f"{a} hides a secret that could change everything.",
            "genre": genre,
            "characters": [
                {"name": a, "description": "Lead character (demo placeholder).",
                 "personality": "determined, secretive", "age_group": "adult",
                 "relationships": f"partner of {b}"},
                {"name": b, "description": "Second lead (demo placeholder).",
                 "personality": "warm, sceptical", "age_group": "adult",
                 "relationships": f"partner of {a}"},
            ],
            "scenes": scenes,
            "plot_twists": [f"{a} was never who {b} thought."],
            "climax": "The truth comes out in public.",
            "ending": "They choose honesty over pride.",
            "cliffhanger": "A stranger arrives with a photograph." if ctx.get(
                "include_cliffhanger") else None,
        }
        return script, Usage()

    def _rewrite(self, script: dict, op: str, ctx: dict, rng: random.Random) -> dict:
        s = json.loads(json.dumps(script))
        target = ctx.get("scene_number")
        for sc in s["scenes"]:
            if target and sc["number"] != target:
                continue
            for d in sc["dialogue"]:
                if op == "add_humour":
                    d["line"] += " (Well, that's awkward.)"
                elif op == "add_suspense":
                    d["line"] += " ...but someone is listening."
                elif op in ("rewrite_dialogue", "regenerate_scene", "custom"):
                    d["line"] = f"[DEMO rewrite] {d['line']}"
                elif op == "translate":
                    d["line"] = f"[{ctx.get('target_language', 'xx')}] {d['line']}"
        if op == "change_ending":
            s["ending"] = "[DEMO] A different ending: they part ways, wiser."
        if op == "shorten" and len(s["scenes"]) > 1:
            s["scenes"] = s["scenes"][:-1]
        if op == "expand":
            last = json.loads(json.dumps(s["scenes"][-1]))
            last["number"] = len(s["scenes"]) + 1
            last["description"] = "[DEMO] Extended epilogue."
            s["scenes"].append(last)
        if op == "continue":
            s["title"] = re.sub(r"( — Episode \d+)?$", f" — Episode {ctx.get('episode', 2)}",
                                s["title"])
            s["summary"] = f"[DEMO CONTINUATION] Picks up after: {script.get('ending', '')}"
            for sc in s["scenes"]:
                sc["description"] = f"[DEMO] Continuation: {sc['description']}"
        return s


class DevImageProvider:
    name = "dev"
    is_demo = True

    def capabilities(self) -> Capabilities:
        return Capabilities(styles=STYLES, aspect_ratios=list(ASPECT_RATIOS),
                            max_reference_images=4)

    def generate_image(self, prompt: str, width: int, height: int, out: Path,
                       reference_images: list[Path] | None = None) -> MediaResult:
        style = next((s for s in STYLE_COLORS if s in prompt), "cinematic_realistic")
        c1, c2 = STYLE_COLORS[style]
        img = Image.new("RGB", (width, height), c1)
        grad = Image.linear_gradient("L").resize((width, height))
        img = Image.composite(Image.new("RGB", (width, height), c2), img, grad)
        draw = ImageDraw.Draw(img)
        # Reference images are composited as a circular "portrait" so character
        # continuity is at least visible in demo output.
        if reference_images:
            size = width // 3
            for i, ref in enumerate(reference_images[:2]):
                try:
                    r = Image.open(ref).convert("RGB").resize((size, size))
                    mask = Image.new("L", (size, size), 0)
                    ImageDraw.Draw(mask).ellipse((0, 0, size, size), fill=255)
                    x = width // 2 - size - 10 + i * (size + 20) if len(reference_images) > 1 \
                        else (width - size) // 2
                    img.paste(r, (x, height // 3), mask)
                except OSError:
                    continue
        else:
            draw.ellipse((width * 0.3, height * 0.28, width * 0.7, height * 0.28 + width * 0.4),
                         fill=(255, 255, 255, 40), outline=(255, 255, 255), width=4)
        img = img.filter(ImageFilter.GaussianBlur(0.5))
        draw = ImageDraw.Draw(img)
        big, small = _font(max(18, width // 14)), _font(max(12, width // 32))
        # Banner sits inside the area that survives the demo clip's pan/crop.
        band_top, band_h = int(height * 0.08), int(height * 0.09)
        draw.rectangle((0, band_top, width, band_top + band_h), fill=(0, 0, 0))
        draw.text((width // 2, band_top + band_h // 2), "DEMO PREVIEW", font=big,
                  fill=(236, 72, 153), anchor="mm")
        chars = max(16, int((width * 0.8) / (small.size * 0.6)))
        body = textwrap.fill(prompt[:150], width=chars)
        draw.multiline_text((width // 10, int(height * 0.58)), body, font=small,
                            fill=(255, 255, 255), spacing=6)
        img.save(out, "PNG")
        return MediaResult(out, "image/png", Usage(), {"demo": True})


class DevVideoProvider:
    name = "dev"
    is_demo = True

    def capabilities(self) -> Capabilities:
        return Capabilities(styles=STYLES, aspect_ratios=list(ASPECT_RATIOS),
                            clip_durations_s=[2, 4, 6, 8, 10], image_to_video=True,
                            max_reference_images=4)

    def generate_clip(self, prompt: str, duration_s: float, width: int, height: int, out: Path,
                      first_frame: Path | None = None,
                      reference_images: list[Path] | None = None) -> MediaResult:
        frame = first_frame
        if frame is None:
            frame = out.with_suffix(".png")
            DevImageProvider().generate_image(prompt, width, height, frame, reference_images)
        movement = next((m for m in CAMERA_SHOTS if m in prompt), "cinematic_pan")
        ffmpeg.still_to_clip(frame, duration_s, width, height, 30, out, movement)
        return MediaResult(out, "video/mp4", Usage(duration_s, "second"), {"demo": True})


DEV_VOICES = [
    {"id": "narrator_neutral", "name": "Narrator (demo)", "gender": "neutral", "accent": "neutral",
     "languages": ["en"]},
    {"id": "female_warm", "name": "Warm female (demo)", "gender": "female", "accent": "east_african",
     "languages": ["en", "sw"]},
    {"id": "male_deep", "name": "Deep male (demo)", "gender": "male", "accent": "american",
     "languages": ["en"]},
]


class DevVoiceProvider:
    name = "dev"
    is_demo = True

    def capabilities(self) -> Capabilities:
        return Capabilities(voices=DEV_VOICES, languages=["en", "sw"], pitch_control=False)

    def synthesize(self, text: str, voice_id: str, out: Path, speed: float = 1.0,
                   language: str = "en", emotion: str | None = None,
                   pitch: float | None = None) -> MediaResult:
        ffmpeg.tone_speech_placeholder(text, out, speed)
        return MediaResult(out, "audio/mpeg", Usage(len(text), "character"),
                           {"demo": True, "note": "placeholder tone, not speech"})


class DevTranscriptionProvider:
    name = "dev"
    is_demo = True

    def capabilities(self) -> Capabilities:
        return Capabilities(languages=["en"], diarization=False)

    def transcribe(self, audio: Path, language: str | None = None) -> tuple[dict, Usage]:
        dur = ffmpeg.probe(audio)["duration"]
        segments, t, i = [], 0.0, 0
        while t < dur - 0.05:
            end = min(dur, t + 4.0)
            segments.append({"start": round(t, 3), "end": round(end, 3),
                             "text": f"[DEMO transcript segment {i + 1}]",
                             "speaker": f"SPEAKER_{i % 2}"})
            t, i = end, i + 1
        return ({"text": " ".join(s["text"] for s in segments), "segments": segments,
                 "duration": dur, "language": language or "en", "demo": True},
                Usage(dur / 60, "minute"))


class DevLipSyncProvider:
    name = "dev"
    is_demo = True

    def capabilities(self) -> Capabilities:
        return Capabilities(extra={"note": "demo: muxes audio onto video, no mouth movement"})

    def sync(self, video: Path, audio: Path, out: Path, offset_ms: int = 0) -> MediaResult:
        ffmpeg.mux_audio(video, audio, out, offset_ms)
        return MediaResult(out, "video/mp4", Usage(), {"demo": True})


class FFmpegRenderingProvider:
    name = "ffmpeg"
    is_demo = False

    def capabilities(self) -> Capabilities:
        return Capabilities(aspect_ratios=list(ASPECT_RATIOS),
                            extra={"resolutions": ["480p", "720p", "1080p", "2160p"],
                                   "fps": [24, 25, 30, 60]})

    def render(self, plan: dict, out: Path) -> MediaResult:
        ffmpeg.render_plan(plan, out)
        return MediaResult(out, "video/mp4", Usage(plan.get("target_duration") or 0, "second"))


def copy_sample(src: Path, out: Path) -> Path:
    shutil.copyfile(src, out)
    return out
