"""The production pipeline: script -> characters -> storyboard -> images -> clips -> voices ->
lip sync -> render. Each step is idempotent per scene (content hashes), so a recovered or
regenerated job only redoes what changed and unaffected clips/audio are preserved."""
from __future__ import annotations

import hashlib
import json
import logging
import shutil
import tempfile
import time
from collections.abc import Callable
from pathlib import Path
from typing import Any

from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.config import get_settings
from app.models import (
    Character,
    Job,
    MediaAsset,
    Project,
    ProjectCharacter,
    ProjectVersion,
    ProviderUsage,
    Scene,
    Series,
    utcnow,
)
from app.providers.base import MediaResult, ProviderError, Usage
from app.providers.registry import get_provider
from app.rendering import ffmpeg
from app.schemas import ASPECT_RATIOS, ExportSettings, Script
from app.services import jobs, scripts
from app.services.storage import get_storage

log = logging.getLogger(__name__)

DEFAULT_VOICES = ["female_warm", "male_deep", "narrator_neutral"]
WATERMARK = "AI-generated"


# ------------------------------------------------------------------ helpers
def with_retry(fn: Callable[[], Any], attempts: int = 3, base_delay: float = 2.0) -> Any:
    """Retry transient provider errors with exponential backoff."""
    for i in range(attempts):
        try:
            return fn()
        except ProviderError as exc:
            if not exc.transient or i == attempts - 1:
                raise
            delay = base_delay * (2 ** i)
            log.info("transient provider error, retry %s in %.1fs: %s", i + 1, delay, exc)
            time.sleep(delay)
    raise AssertionError("unreachable")


def record_usage(db: Session, job: Job | None, provider: Any, operation: str,
                 usage: Usage) -> None:
    from app.services.appconfig import get_value

    table = get_value(db, "provider_unit_costs_usd", {}) or {}
    rate = float(table.get(f"{provider.name}:{operation}", 0.0))
    db.add(ProviderUsage(job_id=job.id if job else None, user_id=job.user_id if job else None,
                         provider=provider.name, operation=operation, units=usage.units,
                         unit_name=usage.unit_name, estimated_cost_usd=rate * usage.units))
    if job is not None and provider.is_demo and not job.demo:
        job.demo = True


def store(db: Session, owner_id: str, local: Path, key: str, content_type: str,
          kind: str) -> str:
    get_storage().put_file(key, local, content_type)
    sha = hashlib.sha256(local.read_bytes()).hexdigest()
    existing = db.scalar(select(MediaAsset).where(MediaAsset.key == key))
    if existing is None:
        db.add(MediaAsset(owner_id=owner_id, key=key, kind=kind, content_type=content_type,
                          size_bytes=local.stat().st_size, sha256=sha))
    return key


def fetch(key: str, workdir: Path, name: str | None = None) -> Path:
    dest = workdir / (name or key.replace("/", "_"))
    if not dest.exists():
        get_storage().get_to_file(key, dest)
    return dest


def project_key(project: Project, *parts: str) -> str:
    return "/".join(["users", project.owner_id, "projects", project.id, *parts])


def project_characters(db: Session, project: Project) -> list[Character]:
    return list(db.scalars(select(Character).join(
        ProjectCharacter, ProjectCharacter.character_id == Character.id)
        .where(ProjectCharacter.project_id == project.id)).all())


def link_character(db: Session, project: Project, character: Character,
                   role: str | None = None) -> None:
    if db.get(ProjectCharacter, (project.id, character.id)) is None:
        db.add(ProjectCharacter(project_id=project.id, character_id=character.id, role=role))


def gen_size(project: Project) -> tuple[int, int]:
    """Native generation size (before any export upscaling): 720 short side."""
    w, h = ASPECT_RATIOS.get(project.aspect_ratio, (1080, 1920))
    scale = 720 / min(w, h)
    return int(w * scale) // 2 * 2, int(h * scale) // 2 * 2


# ------------------------------------------------------------------ prompts
def character_prompt(c: Character) -> str:
    a = c.attributes or {}
    traits = ", ".join(f"{k.replace('_', ' ')}: {v}" for k, v in a.items()
                       if k in ("age_group", "skin_tone", "hairstyle", "clothing", "body_type",
                                "expression") and v)
    return f"{c.name} — {c.description}. {traits}".strip()


def scene_visual_prompt(project: Project, scene: Scene, chars: list[Character]) -> str:
    d = scene.data or {}
    in_scene = [c for c in chars if c.name in (d.get("characters") or [])]
    char_txt = " ".join(
        f"[{character_prompt(c)}; keep face, skin tone, hairstyle, clothing and body "
        f"proportions identical to the reference]" for c in in_scene)
    return (f"Style: {project.style or 'cinematic_realistic'}. Shot: "
            f"{d.get('camera_angle', 'medium_shot')}, movement: {d.get('camera_movement', '')}. "
            f"Location: {d.get('location', '')}. Lighting: {d.get('lighting', '')}. "
            f"{d.get('description', '')} Emotions: {d.get('emotions', '')}. "
            f"Action: {d.get('actions', '')}. Characters: {char_txt} "
            "Original characters only; no text, logos or real people.")


def scene_refs(db: Session, scene: Scene, chars: list[Character], workdir: Path) -> list[Path]:
    names = set((scene.data or {}).get("characters") or [])
    refs: list[Path] = []
    for c in chars:
        if c.name in names and c.reference_image_keys:
            refs.append(fetch(c.reference_image_keys[0], workdir))
    return refs


def visual_hash(project: Project, scene: Scene, chars: list[Character]) -> str:
    d = scene.data or {}
    payload = {
        "prompt": scene_visual_prompt(project, scene, chars),
        "refs": sorted(k for c in chars if c.name in (d.get("characters") or [])
                       for k in c.reference_image_keys[:1]),
        "duration": scene.duration_s, "aspect": project.aspect_ratio, "rev": scene.revision,
    }
    return hashlib.sha256(json.dumps(payload, sort_keys=True).encode()).hexdigest()


def audio_hash(scene: Scene, chars: list[Character]) -> str:
    d = scene.data or {}
    voices = {c.name: [c.voice_id, c.voice_settings] for c in chars}
    payload = {"dialogue": d.get("dialogue"), "voices": voices, "rev": scene.revision}
    return hashlib.sha256(json.dumps(payload, sort_keys=True, default=str).encode()).hexdigest()


# ------------------------------------------------------------------ steps
def ensure_characters(db: Session, job: Job | None, project: Project, script: dict,
                      workdir: Path, generate_images: bool = True) -> list[Character]:
    """Create characters from the script that aren't already linked; generate a reference
    portrait for any character without one. Locked characters are never re-generated."""
    existing = {c.name: c for c in project_characters(db, project)}
    for i, sc in enumerate(script.get("characters", [])):
        if sc["name"] in existing:
            continue
        c = Character(owner_id=project.owner_id, name=sc["name"],
                      description=sc.get("description", ""),
                      attributes={"personality": sc.get("personality"),
                                  "age_group": sc.get("age_group"),
                                  "relationships": sc.get("relationships")},
                      voice_id=DEFAULT_VOICES[i % len(DEFAULT_VOICES)], appearance_locked=True)
        db.add(c)
        db.flush()
        link_character(db, project, c, role=sc.get("relationships"))
        existing[c.name] = c
    db.commit()
    if generate_images:
        provider = get_provider(db, "image")
        for c in existing.values():
            if c.reference_image_keys:
                continue
            generate_character_image(db, job, c, provider, workdir, project.style)
    return list(existing.values())


def generate_character_image(db: Session, job: Job | None, c: Character, provider: Any,
                             workdir: Path, style: str | None) -> str:
    out = workdir / f"char_{c.id}.png"
    prompt = (f"Character reference portrait, {style or 'cinematic_realistic'} style, neutral "
              f"background, front-facing, full head and shoulders. {character_prompt(c)}. "
              "Original fictional person.")
    res: MediaResult = with_retry(lambda: provider.generate_image(prompt, 768, 768, out))
    record_usage(db, job, provider, "character_image", res.usage)
    key = store(db, c.owner_id, out, f"users/{c.owner_id}/characters/{c.id}/ref_{int(time.time())}.png",
                "image/png", "image")
    c.reference_image_keys = [key, *c.reference_image_keys]
    c.generation_params = {**(c.generation_params or {}), "prompt": prompt,
                           "provider": provider.name}
    db.commit()
    return key


def storyboard_from_script(db: Session, project: Project, script: dict) -> list[Scene]:
    """(Re)build scenes from a script. Scenes whose content is unchanged keep their media."""
    old = {s.index: s for s in project.scenes}
    scenes = []
    for sc in script["scenes"]:
        idx = sc["number"] - 1
        data = {k: sc[k] for k in ("description", "location", "characters", "dialogue",
                                   "camera_angle", "camera_movement", "lighting", "emotions",
                                   "actions")}
        data["location"] = sc["location"]
        prev = old.pop(idx, None)
        if prev and prev.data == data and abs(prev.duration_s - sc["duration_s"]) < 0.01:
            scenes.append(prev)
            continue
        if prev:
            prev.data, prev.duration_s, prev.status = data, sc["duration_s"], "pending"
            prev.revision += 1
            scenes.append(prev)
        else:
            s = Scene(project_id=project.id, index=idx, data=data, duration_s=sc["duration_s"])
            db.add(s)
            scenes.append(s)
    for leftover in old.values():
        db.delete(leftover)
    db.commit()
    db.refresh(project)
    return scenes


def _progress(db: Session, job: Job | None, key: str, done: int, total: int) -> None:
    if job is not None and total:
        jobs.set_stage(db, job, key, progress=done / total)
        jobs.check_cancel(db, job)


def generate_images(db: Session, job: Job | None, project: Project, workdir: Path,
                    scene_ids: list[str] | None = None, force: bool = False) -> None:
    provider = get_provider(db, "image")
    chars = project_characters(db, project)
    w, h = gen_size(project)
    targets = [s for s in project.scenes if scene_ids is None or s.id in scene_ids]
    for n, scene in enumerate(targets):
        vh = visual_hash(project, scene, chars)
        if not force and scene.image_key and (scene.data or {}).get("_image_hash") == vh:
            continue
        out = workdir / f"scene_{scene.id}.png"
        refs = scene_refs(db, scene, chars, workdir)
        res = with_retry(lambda: provider.generate_image(  # noqa: B023
            scene_visual_prompt(project, scene, chars), w, h, out, refs))
        record_usage(db, job, provider, "storyboard_image", res.usage)
        scene.image_key = store(db, project.owner_id, out,
                                project_key(project, "scenes", scene.id,
                                            f"image_r{scene.revision}_{vh[:8]}.png"),
                                "image/png", "image")
        scene.data = {**scene.data, "_image_hash": vh}
        scene.status = "image_ready"
        db.commit()
        _progress(db, job, "images" if job and any(
            s["key"] == "images" for s in job.stages) else "storyboard", n + 1, len(targets))
    if project.scenes and project.scenes[0].image_key and not project.thumbnail_key:
        project.thumbnail_key = project.scenes[0].image_key
        db.commit()


def generate_videos(db: Session, job: Job | None, project: Project, workdir: Path,
                    scene_ids: list[str] | None = None, force: bool = False) -> None:
    provider = get_provider(db, "video")
    caps = provider.capabilities()
    chars = project_characters(db, project)
    w, h = gen_size(project)
    targets = [s for s in project.scenes if scene_ids is None or s.id in scene_ids]
    for n, scene in enumerate(targets):
        vh = visual_hash(project, scene, chars)
        if not force and scene.video_key and (scene.data or {}).get("_video_hash") == vh:
            _progress(db, job, "videos", n + 1, len(targets))
            continue
        scene.status = "generating"
        db.commit()
        first = fetch(scene.image_key, workdir) if (scene.image_key and caps.image_to_video) \
            else None
        refs = scene_refs(db, scene, chars, workdir)[:caps.max_reference_images] \
            if caps.max_reference_images else []
        out = workdir / f"clip_{scene.id}.mp4"
        res = with_retry(lambda: provider.generate_clip(  # noqa: B023
            scene_visual_prompt(project, scene, chars), scene.duration_s, w, h, out,
            first_frame=first, reference_images=refs or None))
        record_usage(db, job, provider, "video", res.usage)
        scene.video_key = store(db, project.owner_id, out,
                                project_key(project, "scenes", scene.id,
                                            f"clip_r{scene.revision}_{vh[:8]}.mp4"),
                                "video/mp4", "video")
        scene.lipsync_key = None  # stale once the clip changes
        scene.data = {**scene.data, "_video_hash": vh}
        scene.status = "video_ready"
        db.commit()
        _progress(db, job, "videos", n + 1, len(targets))


def generate_voices(db: Session, job: Job | None, project: Project, workdir: Path,
                    scene_ids: list[str] | None = None, force: bool = False) -> None:
    """Synthesize each dialogue line with its character's voice and lay the lines out on a
    per-scene track. Line timings are kept for subtitles and lip-sync."""
    provider = get_provider(db, "voice")
    chars = {c.name: c for c in project_characters(db, project)}
    targets = [s for s in project.scenes if scene_ids is None or s.id in scene_ids]
    for n, scene in enumerate(targets):
        ah = audio_hash(scene, list(chars.values()))
        lines = (scene.data or {}).get("dialogue") or []
        if not lines or (not force and scene.audio_key and scene.data.get("_audio_hash") == ah):
            _progress(db, job, "voices", n + 1, len(targets))
            continue
        parts, timings, t = [], [], 0.25
        for i, line in enumerate(lines):
            c = chars.get(line["character"])
            voice = (c.voice_id if c and c.voice_id else "narrator_neutral")
            vs = (c.voice_settings if c else {}) or {}
            out = workdir / f"line_{scene.id}_{i}.mp3"
            res = with_retry(lambda: provider.synthesize(  # noqa: B023
                line["line"], voice, out, speed=float(vs.get("speed", 1.0)),
                language=project.language, emotion=line.get("emotion"),
                pitch=vs.get("pitch")))
            record_usage(db, job, provider, "voice", res.usage)
            dur = ffmpeg.probe(out)["duration"]
            parts.append({"path": str(out), "start": t})
            timings.append({"start": round(t, 3), "end": round(t + dur, 3),
                            "character": line["character"], "text": line["line"]})
            t += dur + 0.3
        needed = t + 0.2
        if needed > scene.duration_s:
            scene.duration_s = round(needed, 2)  # never cut dialogue off
        track = workdir / f"scene_audio_{scene.id}.m4a"
        _mix_lines(parts, scene.duration_s, track)
        scene.audio_key = store(db, project.owner_id, track,
                                project_key(project, "scenes", scene.id,
                                            f"dialogue_r{scene.revision}_{ah[:8]}.m4a"),
                                "audio/mp4", "audio")
        scene.lipsync_key = None
        scene.data = {**scene.data, "_audio_hash": ah, "_line_timings": timings}
        db.commit()
        _progress(db, job, "voices", n + 1, len(targets))


def _mix_lines(parts: list[dict], duration: float, out: Path) -> None:
    args: list[str] = []
    graph = []
    for i, p in enumerate(parts):
        args += ["-i", p["path"]]
        ms = int(p["start"] * 1000)
        graph.append(f"[{i}:a]aresample=48000,adelay={ms}|{ms}[l{i}]")
    graph.append("anullsrc=r=48000:cl=stereo[sil]")
    labels = "".join(f"[l{i}]" for i in range(len(parts))) + "[sil]"
    graph.append(f"{labels}amix=inputs={len(parts) + 1}:duration=longest:normalize=0,"
                 f"atrim=0:{duration:.3f}[out]")
    ffmpeg.run([*args, "-filter_complex", ";".join(graph), "-map", "[out]",
                "-t", f"{duration:.3f}", "-c:a", "aac", "-b:a", "160k", "-ar", "48000",
                "-ac", "2", str(out)])


def lipsync_scenes(db: Session, job: Job | None, project: Project, workdir: Path,
                   scene_ids: list[str] | None = None, offset_ms: int = 0) -> None:
    provider = get_provider(db, "lipsync")
    targets = [s for s in project.scenes if (scene_ids is None or s.id in scene_ids)
               and s.video_key and s.audio_key]
    for n, scene in enumerate(targets):
        if scene.lipsync_key:
            continue
        v, a = fetch(scene.video_key, workdir), fetch(scene.audio_key, workdir)
        out = workdir / f"lips_{scene.id}.mp4"
        off = int((scene.data or {}).get("lipsync_offset_ms", offset_ms))
        res = with_retry(lambda: provider.sync(v, a, out, off))  # noqa: B023
        record_usage(db, job, provider, "lipsync", res.usage)
        scene.lipsync_key = store(db, project.owner_id, out,
                                  project_key(project, "scenes", scene.id,
                                              f"lipsync_r{scene.revision}.mp4"),
                                  "video/mp4", "video")
        db.commit()
        _progress(db, job, "lipsync", n + 1, len(targets))


def render(db: Session, job: Job | None, project: Project, workdir: Path,
           export: ExportSettings, timeline: dict | None = None,
           original_audio_key: str | None = None, note: str | None = None) -> dict[str, Any]:
    """Assemble scenes (or an editor timeline) into the final MP4 + SRT."""
    renderer = get_provider(db, "render")
    w, h = ffmpeg.output_size(export.aspect_ratio, export.resolution)
    timeline = timeline or (project.settings or {}).get("timeline")
    scenes_by_id = {s.id: s for s in project.scenes}
    clip_specs: list[ffmpeg.ClipSpec] = []
    cues: list[dict[str, Any]] = []
    cursor = 0.0
    entries = (timeline or {}).get("clips") or [{"scene_id": s.id} for s in project.scenes]
    for e in entries:
        scene = scenes_by_id.get(e.get("scene_id", ""))
        if scene is None and not e.get("asset_key"):
            continue
        use_lips = scene is not None and scene.lipsync_key and not export.keep_original_audio
        key = e.get("asset_key") or (scene.lipsync_key if use_lips else
                                     (scene.video_key if scene else None))
        if not key:
            raise ProviderError(f"scene {scene.index + 1 if scene else '?'} has no video yet")
        dur = float(e.get("duration") or (scene.duration_s if scene else
                                           ffmpeg.probe(fetch(key, workdir))["duration"]))
        tracks = []
        if scene and scene.audio_key and not use_lips and not export.keep_original_audio:
            tracks.append({"path": fetch(scene.audio_key, workdir), "start": 0.0,
                           "volume": float(e.get("dialogue_volume", 1.0))})
        has_dialogue = bool(scene and scene.audio_key)
        clip_specs.append(ffmpeg.ClipSpec(
            video=fetch(key, workdir), duration=dur, trim_start=float(e.get("trim_start", 0)),
            speed=float(e.get("speed", 1.0)),
            volume=float(e.get("volume", 1.0 if use_lips else (0.0 if has_dialogue else 0.6))),
            audio_tracks=tracks, crop=e.get("crop"), rotate=int(e.get("rotate", 0)),
            filter=e.get("filter"), brightness=float(e.get("brightness", 0)),
            contrast=float(e.get("contrast", 1)), saturation=float(e.get("saturation", 1))))
        if scene and export.subtitles:
            for t in (scene.data or {}).get("_line_timings") or []:
                if t["start"] < dur:
                    cues.append({"start": cursor + t["start"],
                                 "end": cursor + min(t["end"], dur), "text": t["text"]})
        cursor += dur
    for ov in (timeline or {}).get("text_overlays") or []:
        cues.append({"start": float(ov["start"]), "end": float(ov["end"]), "text": ov["text"]})
    cues.sort(key=lambda c: c["start"])
    if not clip_specs:
        raise ProviderError("nothing to render: no scenes with video")

    music = None
    if export.background_music and not export.keep_original_audio:
        mkey = (timeline or {}).get("music_key") or (project.settings or {}).get("music_key")
        music = fetch(mkey, workdir) if mkey else ffmpeg.generate_demo_music(
            cursor + 1, workdir / "demo_music.m4a")
    logo_key = (timeline or {}).get("logo_key")
    original_audio = fetch(original_audio_key, workdir) if original_audio_key else None
    srt_path = workdir / "subtitles.srt"
    plan = {
        "width": w, "height": h, "fps": export.fps, "clips": clip_specs,
        "transition": export.transition, "transition_duration": 0.5,
        "music": music, "music_volume": export.music_volume,
        "subtitles": cues if export.subtitles else [],
        "burn_subtitles": export.burn_subtitles and export.subtitles,
        "watermark_text": WATERMARK if export.watermark else None,
        "logo": fetch(logo_key, workdir) if logo_key else None,
        "original_audio": original_audio, "target_duration": None if original_audio else cursor,
        "srt_out": str(srt_path),
    }
    out = workdir / "final.mp4"
    renderer.render(plan, out)
    info = ffmpeg.probe(out)
    version = (db.scalar(select(func.max(ProjectVersion.version))
                         .where(ProjectVersion.project_id == project.id)) or 0) + 1
    final_key = store(db, project.owner_id, out,
                      project_key(project, "renders", f"v{version}_{w}x{h}.mp4"), "video/mp4",
                      "video")
    srt_key = None
    if cues and srt_path.exists():
        srt_key = store(db, project.owner_id, srt_path,
                        project_key(project, "renders", f"v{version}.srt"), "application/x-subrip",
                        "other")
    audio = ffmpeg.extract_audio(out, workdir / "final_audio.m4a")  # "export audio separately"
    audio_key = store(db, project.owner_id, audio,
                      project_key(project, "renders", f"v{version}_audio.m4a"), "audio/mp4", "audio")
    thumb = ffmpeg.thumbnail(out, workdir / "thumb.jpg", at=min(1.0, info["duration"] / 2))
    thumb_key = store(db, project.owner_id, thumb,
                      project_key(project, "renders", f"v{version}_thumb.jpg"), "image/jpeg",
                      "image")
    snapshot = {
        "script_version": project.current_script_version,
        "scenes": [{"id": s.id, "index": s.index, "data": s.data, "duration_s": s.duration_s,
                    "image_key": s.image_key, "video_key": s.video_key,
                    "audio_key": s.audio_key, "lipsync_key": s.lipsync_key,
                    "revision": s.revision} for s in project.scenes],
        "export": export.model_dump(), "timeline": timeline, "srt_key": srt_key,
        "audio_key": audio_key,
        "probe": info, "native_generation_size": list(gen_size(project)),
        "upscaled": max(w, h) > max(gen_size(project)),
    }
    db.add(ProjectVersion(project_id=project.id, version=version, snapshot=snapshot,
                          final_video_key=final_key, note=note))
    project.current_version = version
    project.final_video_key = final_key
    project.final_duration_s = info["duration"]
    project.thumbnail_key = thumb_key
    project.status = "completed"
    db.commit()
    return {"video_key": final_key, "srt_key": srt_key, "thumbnail_key": thumb_key,
            "audio_key": audio_key,
            "version": version, "probe": info,
            "native_generation_size": snapshot["native_generation_size"],
            "upscaled": snapshot["upscaled"]}


# ------------------------------------------------------------------ series / sequels
def update_story_bible(db: Session, project: Project, script: dict) -> None:
    if not project.series_id:
        series = Series(owner_id=project.owner_id, title=script["title"].split(" — ")[0],
                        story_bible={})
        db.add(series)
        db.flush()
        project.series_id = series.id
        project.episode_number = project.episode_number or 1
    series = db.get(Series, project.series_id)
    assert series is not None
    bible = dict(series.story_bible or {})
    episodes = [e for e in bible.get("episodes", []) if e["project_id"] != project.id]
    episodes.append({"episode": project.episode_number, "project_id": project.id,
                     "title": script["title"], "summary": script["summary"],
                     "ending": script["ending"], "cliffhanger": script.get("cliffhanger"),
                     "twists": script.get("plot_twists", []),
                     "locations": sorted({s["location"] for s in script["scenes"]})})
    episodes.sort(key=lambda e: e["episode"] or 0)
    chars = {c["name"]: c for c in bible.get("characters", [])}
    for c in script["characters"]:
        chars[c["name"]] = {**chars.get(c["name"], {}), **c}
    bible.update(episodes=episodes, characters=list(chars.values()),
                 unresolved=[script["cliffhanger"]] if script.get("cliffhanger") else [],
                 updated_at=utcnow().isoformat())
    series.story_bible = bible
    db.commit()


def sequel_context(db: Session, source: Project) -> dict[str, Any]:
    script = scripts.current_script(db, source) or {}
    series = db.get(Series, source.series_id) if source.series_id else None
    chars = project_characters(db, source)
    return {
        "previous_script": script,
        "story_bible": series.story_bible if series else {},
        "characters": [{"id": c.id, "name": c.name, "description": c.description,
                        "attributes": c.attributes, "voice_id": c.voice_id} for c in chars],
        "previous_ending": script.get("ending"),
        "unresolved": [script.get("cliffhanger")] if script.get("cliffhanger") else [],
    }


def workdir_for(job_id: str) -> Path:
    base = Path(get_settings().work_dir)
    base.mkdir(parents=True, exist_ok=True)
    return Path(tempfile.mkdtemp(prefix=f"job_{job_id[:8]}_", dir=base))


def cleanup_workdir(p: Path) -> None:
    shutil.rmtree(p, ignore_errors=True)


def validate_script_dict(raw: dict) -> dict:
    return Script.model_validate(raw).model_dump(mode="json")
