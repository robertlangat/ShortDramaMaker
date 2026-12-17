"""Celery tasks. Jobs run on the server and continue after the user closes the app; the
user is notified (in-app + FCM) when they finish."""
from __future__ import annotations

import logging
from collections.abc import Callable
from datetime import timedelta
from pathlib import Path
from typing import Any

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.config import get_settings
from app.db import SessionLocal
from app.models import Character, Job, MediaAsset, Project, ProjectCharacter, Scene, utcnow
from app.providers.base import ProviderError
from app.providers.registry import get_provider
from app.schemas import ExportSettings
from app.services import jobs, notify, scripts
from app.services import production as prod
from app.services.storage import get_storage
from app.tasks.celery_app import celery_app

log = logging.getLogger(__name__)
Handler = Callable[[Session, Job, Path], dict[str, Any]]
HANDLERS: dict[str, Handler] = {}


def handler(name: str) -> Callable[[Handler], Handler]:
    def deco(fn: Handler) -> Handler:
        HANDLERS[name] = fn
        return fn
    return deco


def _project(db: Session, job: Job) -> Project:
    p = db.get(Project, job.project_id) if job.project_id else None
    if p is None or p.deleted_at is not None:
        raise ProviderError("project not found")
    return p


def _require_script(db: Session, p: Project) -> dict:
    s = scripts.current_script(db, p)
    if not s:
        raise ProviderError("project has no script yet")
    return s


def _generate_script_into(db: Session, job: Job, p: Project, ctx: dict, note: str) -> dict:
    script, provider_name = scripts.generate(db, ctx)
    v = scripts.save_version(db, p, script, note, provider_name)
    if provider_name == "dev":
        job.demo = True
    db.commit()
    return v.content


@handler("script")
def h_script(db: Session, job: Job, wd: Path) -> dict:
    p = _project(db, job)
    with jobs.stage(db, job, "script"):
        prm = job.params
        ctx = {**prm, "character_names": scripts.character_names(
            db, prm.get("character_ids", []), p.owner_id)}
        content = _generate_script_into(db, job, p, ctx, "generated")
        for cid in prm.get("character_ids", []):
            c = db.get(Character, cid)
            if c and c.owner_id == p.owner_id:
                prod.link_character(db, p, c)
        db.commit()
    return {"script_version": p.current_script_version, "title": content["title"]}


@handler("script_rewrite")
def h_rewrite(db: Session, job: Job, wd: Path) -> dict:
    p = _project(db, job)
    with jobs.stage(db, job, "script"):
        current = _require_script(db, p)
        ctx = {**job.params, "existing_script": current, "idea": p.idea or current["summary"],
               "genre": p.genre, "style": p.style, "duration_s": p.target_duration_s}
        content = _generate_script_into(db, job, p, ctx, f"rewrite:{job.params['operation']}")
    return {"script_version": p.current_script_version, "title": content["title"]}


@handler("character_image")
def h_character(db: Session, job: Job, wd: Path) -> dict:
    with jobs.stage(db, job, "characters"):
        c = db.get(Character, job.params["character_id"])
        if c is None:
            raise ProviderError("character not found")
        key = prod.generate_character_image(db, job, c, get_provider(db, "image"), wd,
                                            job.params.get("style"))
    return {"character_id": c.id, "reference_image_key": key}


@handler("storyboard")
def h_storyboard(db: Session, job: Job, wd: Path) -> dict:
    p = _project(db, job)
    with jobs.stage(db, job, "storyboard"):
        script = _require_script(db, p)
        prod.ensure_characters(db, job, p, script, wd,
                               generate_images=job.params.get("generate_images", True))
        prod.storyboard_from_script(db, p, script)
    if job.params.get("generate_images", True):
        with jobs.stage(db, job, "images"):
            prod.generate_images(db, job, p, wd)
    return {"scenes": len(p.scenes)}


@handler("images")
def h_images(db: Session, job: Job, wd: Path) -> dict:
    p = _project(db, job)
    with jobs.stage(db, job, "images"):
        prod.generate_images(db, job, p, wd, job.params.get("scene_ids"), force=True)
    return {"scenes": len(p.scenes)}


@handler("videos")
def h_videos(db: Session, job: Job, wd: Path) -> dict:
    p = _project(db, job)
    p.status = "generating"
    db.commit()
    with jobs.stage(db, job, "videos"):
        prod.generate_videos(db, job, p, wd, job.params.get("scene_ids"))
    p.status = "draft"
    db.commit()
    return {"scenes": len(p.scenes)}


@handler("voices")
def h_voices(db: Session, job: Job, wd: Path) -> dict:
    p = _project(db, job)
    with jobs.stage(db, job, "voices"):
        prod.generate_voices(db, job, p, wd, job.params.get("scene_ids"))
    return {"scenes": len(p.scenes)}


@handler("voice")
def h_voice(db: Session, job: Job, wd: Path) -> dict:
    prm = job.params
    with jobs.stage(db, job, "voices"):
        provider = get_provider(db, "voice")
        out = wd / "voice.mp3"
        res = prod.with_retry(lambda: provider.synthesize(
            prm["text"], prm["voice_id"], out, prm.get("speed", 1.0), prm.get("language", "en"),
            prm.get("emotion"), prm.get("pitch")))
        prod.record_usage(db, job, provider, "voice", res.usage)
        key = prod.store(db, job.user_id, out, f"users/{job.user_id}/voices/{job.id}.mp3",
                         "audio/mpeg", "audio")
        if prm.get("scene_id"):
            # Replace an individual dialogue recording on a scene.
            scene = db.get(Scene, prm["scene_id"])
            if scene is not None:
                scene.audio_key = key
                scene.lipsync_key = None
        db.commit()
    return {"audio_key": key, "demo": provider.is_demo}


@handler("lipsync")
def h_lipsync(db: Session, job: Job, wd: Path) -> dict:
    p = _project(db, job)
    with jobs.stage(db, job, "lipsync"):
        scene = db.get(Scene, job.params["scene_id"])
        if scene is None or scene.project_id != p.id:
            raise ProviderError("scene not found")
        if job.params.get("audio_key"):
            scene.audio_key = job.params["audio_key"]
        scene.data = {**scene.data, "lipsync_offset_ms": job.params.get("offset_ms", 0)}
        scene.lipsync_key = None
        db.commit()
        prod.lipsync_scenes(db, job, p, wd, [scene.id])
    return {"scene_id": scene.id, "lipsync_key": scene.lipsync_key}


@handler("render")
def h_render(db: Session, job: Job, wd: Path) -> dict:
    p = _project(db, job)
    with jobs.stage(db, job, "render"):
        return prod.render(db, job, p, wd, ExportSettings(**job.params.get("export", {})),
                           job.params.get("timeline"), p.settings.get("original_audio_key")
                           if job.params.get("export", {}).get("keep_original_audio") else None)


@handler("transcribe")
def h_transcribe(db: Session, job: Job, wd: Path) -> dict:
    with jobs.stage(db, job, "transcribe"):
        provider = get_provider(db, "transcription")
        audio = prod.fetch(job.params["upload_key"], wd)
        result, usage = prod.with_retry(lambda: provider.transcribe(audio,
                                                                    job.params.get("language")))
        prod.record_usage(db, job, provider, "transcription", usage)
    return {"transcript": result}


def _full_production(db: Session, job: Job, p: Project, wd: Path, script: dict) -> dict:
    with jobs.stage(db, job, "characters"):
        prod.ensure_characters(db, job, p, script, wd)
    with jobs.stage(db, job, "storyboard"):
        prod.storyboard_from_script(db, p, script)
        prod.generate_images(db, job, p, wd)
    with jobs.stage(db, job, "videos"):
        prod.generate_videos(db, job, p, wd)
    with jobs.stage(db, job, "voices"):
        prod.generate_voices(db, job, p, wd)
    if p.settings.get("lipsync", True):
        with jobs.stage(db, job, "lipsync"):
            prod.lipsync_scenes(db, job, p, wd)
    with jobs.stage(db, job, "effects"):
        pass  # transitions, music and subtitles are applied in the render pass
    with jobs.stage(db, job, "render"):
        return prod.render(db, job, p, wd, ExportSettings(**job.params.get("export", {})))


@handler("quick_generate")
def h_quick(db: Session, job: Job, wd: Path) -> dict:
    p = _project(db, job)
    p.status = "generating"
    db.commit()
    # Characters chosen up front (e.g. Photo to Drama uploads) are linked so the script uses
    # their names and the pipeline reuses their reference images and voices.
    for cid in job.params.get("character_ids", []):
        c = db.get(Character, cid)
        if c and c.owner_id == p.owner_id:
            prod.link_character(db, p, c)
    db.commit()
    with jobs.stage(db, job, "script"):
        if p.current_script_version is None:  # skip on recovery
            ctx = {**job.params, "character_names": scripts.character_names(
                db, job.params.get("character_ids", []), p.owner_id)}
            _generate_script_into(db, job, p, ctx, "quick generate")
    script = _require_script(db, p)
    out = _full_production(db, job, p, wd, script)
    prod.update_story_bible(db, p, script)
    return out


@handler("regenerate_scene")
def h_regen(db: Session, job: Job, wd: Path) -> dict:
    p = _project(db, job)
    prm = job.params
    scene = db.get(Scene, prm["scene_id"])
    if scene is None or scene.project_id != p.id:
        raise ProviderError("scene not found")
    with jobs.stage(db, job, "scene"):
        changes = prm.get("changes") or {}
        if changes.get("duration_s"):
            scene.duration_s = float(changes.pop("duration_s"))
        char_changes = changes.pop("character_changes", None)
        if changes:
            scene.data = {**scene.data, **changes}
        if char_changes:  # e.g. {"<character_id>": {"attributes": {"clothing": "red dress"}}}
            for cid, ch in char_changes.items():
                c = db.get(Character, cid)
                if c and c.owner_id == p.owner_id:
                    if "attributes" in ch:
                        c.attributes = {**c.attributes, **ch["attributes"]}
                    if "voice_id" in ch:
                        c.voice_id = ch["voice_id"]
                    if ch.get("regenerate_reference") and not c.appearance_locked:
                        prod.generate_character_image(db, job, c, get_provider(db, "image"),
                                                      wd, p.style)
        scene.revision += 1
        scene.status = "pending"
        db.commit()
        ids = [scene.id]
        want = set(prm.get("regenerate", ["image", "video", "audio"]))
        if "image" in want:
            prod.generate_images(db, None, p, wd, ids, force=True)
        if "video" in want:
            prod.generate_videos(db, None, p, wd, ids, force=True)
        if "audio" in want:
            prod.generate_voices(db, None, p, wd, ids, force=True)
        if "lipsync" in want or (p.settings.get("lipsync", True) and scene.lipsync_key is None
                                 and scene.audio_key):
            prod.lipsync_scenes(db, None, p, wd, ids)
    if prm.get("rerender", True) and all(s.video_key for s in p.scenes):
        with jobs.stage(db, job, "render"):
            last = (p.settings or {}).get("last_export") or {}
            return {"scene_id": scene.id, **prod.render(
                db, job, p, wd, ExportSettings(**last), note=f"regenerated scene {scene.index + 1}")}
    return {"scene_id": scene.id}


@handler("sequel")
def h_sequel(db: Session, job: Job, wd: Path) -> dict:
    prm = job.params
    source = db.get(Project, prm["source_project_id"])
    target = _project(db, job)
    if source is None:
        raise ProviderError("source project not found")
    with jobs.stage(db, job, "context"):
        ctx = prod.sequel_context(db, source)
        if not source.series_id:
            prod.update_story_bible(db, source, ctx["previous_script"])
        target.series_id = source.series_id
        target.episode_number = (source.episode_number or 1) + (
            0 if prm["mode"] in ("alternative_ending", "recap", "trailer") else 1)
        for c in prod.project_characters(db, source):  # same characters -> same refs + voices
            prod.link_character(db, target, c)
        db.commit()
    with jobs.stage(db, job, "script"):
        if target.current_script_version is None:
            gen_ctx = {
                "idea": source.idea or ctx["previous_script"].get("summary", ""),
                "genre": source.genre, "style": source.style, "language": source.language,
                "duration_s": target.target_duration_s, "operation": "continue",
                "mode": prm["mode"], "from_scene": prm.get("from_scene"),
                "instructions": prm.get("instructions", ""),
                "existing_script": ctx["previous_script"], "story_bible": ctx["story_bible"],
                "established_characters": ctx["characters"], "episode": target.episode_number,
                "previous_ending": ctx["previous_ending"], "unresolved": ctx["unresolved"],
                "character_names": [c["name"] for c in ctx["characters"]],
            }
            _generate_script_into(db, job, target, gen_ctx, f"sequel:{prm['mode']}")
        script = _require_script(db, target)
        prod.update_story_bible(db, target, script)
    result: dict[str, Any] = {"project_id": target.id, "episode": target.episode_number}
    if prm.get("auto_generate_video"):
        with jobs.stage(db, job, "storyboard"):
            prod.ensure_characters(db, job, target, script, wd)
            prod.storyboard_from_script(db, target, script)
            prod.generate_images(db, job, target, wd)
        with jobs.stage(db, job, "videos"):
            prod.generate_videos(db, job, target, wd)
        with jobs.stage(db, job, "voices"):
            prod.generate_voices(db, job, target, wd)
        with jobs.stage(db, job, "render"):
            result.update(prod.render(db, job, target, wd, ExportSettings()))
    else:
        with jobs.stage(db, job, "storyboard"):
            prod.storyboard_from_script(db, target, script)
        for k in ("videos", "voices", "render"):
            jobs.set_stage(db, job, k, status_="skipped", progress=1.0)
    return result


@handler("audio_to_video")
def h_audio(db: Session, job: Job, wd: Path) -> dict:
    p = _project(db, job)
    prm = job.params
    p.status = "generating"
    p.settings = {**p.settings, "original_audio_key": prm["upload_key"],
                  "lipsync": True}
    db.commit()
    with jobs.stage(db, job, "transcribe"):
        provider = get_provider(db, "transcription")
        audio = prod.fetch(prm["upload_key"], wd)
        tr, usage = prod.with_retry(lambda: provider.transcribe(audio, prm.get("language")))
        prod.record_usage(db, job, provider, "transcription", usage)
        p.settings = {**p.settings, "transcript": tr}
        db.commit()
    with jobs.stage(db, job, "storyboard"):
        assign: dict[str, str] = prm.get("speaker_assignments") or {}
        chars = {cid: db.get(Character, cid) for cid in set(assign.values())}
        for c in chars.values():
            if c and c.owner_id == p.owner_id:
                prod.link_character(db, p, c)
        db.commit()
        for s in list(p.scenes):
            db.delete(s)
        db.commit()
        # Group transcript segments into scenes of <= 8 s that tile the whole audio.
        segs = tr["segments"] or [{"start": 0, "end": tr["duration"], "text": "",
                                   "speaker": None}]
        groups: list[list[dict]] = [[]]
        for sg in segs:
            if groups[-1] and sg["end"] - groups[-1][0]["start"] > 8:
                groups.append([])
            groups[-1].append(sg)
        bounds = [g[0]["start"] for g in groups] + [tr["duration"]]
        bounds[0] = 0.0
        for i, g in enumerate(groups):
            names = []
            dialogue = []
            for sg in g:
                cid = assign.get(sg.get("speaker") or "")
                name = chars[cid].name if cid and chars.get(cid) else (sg.get("speaker")
                                                                        or "Narrator")
                names.append(name)
                dialogue.append({"character": name, "line": sg["text"], "emotion": "neutral",
                                 "start": sg["start"] - bounds[i], "end": sg["end"] - bounds[i]})
            data = {"description": " ".join(sg["text"] for sg in g)[:500] or "Scene",
                    "location": "", "characters": sorted(set(names)), "dialogue": dialogue,
                    "camera_angle": "medium_shot", "camera_movement": "static",
                    "lighting": "", "emotions": "", "actions": "natural gestures, blinking",
                    "_line_timings": [{"start": d["start"], "end": d["end"], "text": d["line"],
                                       "character": d["character"]} for d in dialogue]}
            db.add(Scene(project_id=p.id, index=i, data=data,
                         duration_s=round(bounds[i + 1] - bounds[i], 3)))
        db.commit()
        db.refresh(p)
        prod.generate_images(db, job, p, wd)
    with jobs.stage(db, job, "videos"):
        prod.generate_videos(db, job, p, wd)
    with jobs.stage(db, job, "voices"):
        if prm.get("ai_voices") and not prm.get("keep_original_audio", True):
            prod.generate_voices(db, job, p, wd)
        else:
            # Slice the ORIGINAL audio per scene (no re-timing) for lip-sync input.
            for s in p.scenes:
                start = sum(x.duration_s for x in p.scenes if x.index < s.index)
                out = wd / f"orig_{s.id}.m4a"
                from app.rendering import ffmpeg as ff
                ff.run(["-ss", f"{start:.3f}", "-t", f"{s.duration_s:.3f}", "-i", str(audio),
                        "-c:a", "aac", "-b:a", "192k", str(out)])
                s.audio_key = prod.store(db, p.owner_id, out, prod.project_key(
                    p, "scenes", s.id, "original_audio.m4a"), "audio/mp4", "audio")
            db.commit()
    with jobs.stage(db, job, "lipsync"):
        prod.lipsync_scenes(db, job, p, wd, offset_ms=prm.get("lipsync_offset_ms", 0))
    with jobs.stage(db, job, "render"):
        export = ExportSettings(aspect_ratio=prm.get("aspect_ratio", "9:16"),
                                subtitles=prm.get("subtitles", True),
                                background_music=prm.get("background_music", False),
                                sound_effects=prm.get("sound_effects", False),
                                keep_original_audio=prm.get("keep_original_audio", True))
        return prod.render(db, job, p, wd, export, original_audio_key=prm["upload_key"]
                           if export.keep_original_audio else None)


# ------------------------------------------------------------------ task entry points
def execute(job_id: str) -> None:
    db = SessionLocal()
    wd = None
    job = None
    try:
        job = db.get(Job, job_id)
        if job is None or job.status in jobs.TERMINAL:
            return
        if job.cancel_requested:
            jobs.mark_cancelled(db, job)
            return
        job.status = "running"
        job.attempts += 1
        db.commit()
        wd = prod.workdir_for(job.id)
        result = HANDLERS[job.type](db, job, wd)
        jobs.succeed(db, job, result)
        if job.type in ("quick_generate", "render", "regenerate_scene", "sequel",
                        "audio_to_video"):
            notify.notify_user(db, job.user_id, "Your drama is ready 🎬",
                               "Tap to watch and share your video.",
                               {"job_id": job.id, "project_id": job.project_id or ""})
    except jobs.JobCancelled:
        db.rollback()
        if job is not None:
            db.refresh(job)
            jobs.mark_cancelled(db, job)
    except ProviderError as exc:
        db.rollback()
        log.warning("job %s failed: %s", job_id, exc)
        if job is not None:
            db.refresh(job)
            _fail_project(db, job)
            jobs.fail(db, job, str(exc), transient=exc.transient)
            notify.notify_user(db, job.user_id, "Generation failed",
                               "Something went wrong. Your credits were refunded.",
                               {"job_id": job.id})
    except Exception as exc:  # noqa: BLE001 - always settle the job and refund
        db.rollback()
        log.exception("job %s crashed", job_id)
        if job is not None:
            db.refresh(job)
            _fail_project(db, job)
            jobs.fail(db, job, f"internal error: {type(exc).__name__}")
    finally:
        if wd is not None:
            prod.cleanup_workdir(wd)
        db.close()


def _fail_project(db: Session, job: Job) -> None:
    if job.project_id and job.type in ("quick_generate", "videos", "audio_to_video"):
        p = db.get(Project, job.project_id)
        if p is not None and p.status == "generating":
            p.status = "failed"
            db.commit()


@celery_app.task(name="app.tasks.worker.run_job")
def run_job(job_id: str) -> None:
    execute(job_id)


@celery_app.task(name="app.tasks.worker.recover_stale_jobs")
def recover_stale_jobs() -> int:
    """Re-queue jobs whose worker died. Completed stages are skipped on resume."""
    db = SessionLocal()
    try:
        n = 0
        for job in jobs.stale_jobs(db):
            if job.attempts >= 3:
                jobs.fail(db, job, "job stalled repeatedly")
                continue
            job.status = "queued"
            db.commit()
            run_job.delay(job.id)
            n += 1
        return n
    finally:
        db.close()


@celery_app.task(name="app.tasks.worker.storage_cleanup")
def storage_cleanup() -> int:
    """Purge projects deleted longer than the retention window, and their media."""
    db = SessionLocal()
    try:
        cutoff = utcnow() - timedelta(days=30)
        removed = 0
        for p in db.scalars(select(Project).where(Project.deleted_at.is_not(None),
                                                  Project.deleted_at < cutoff)).all():
            purge_project(db, p)
            removed += 1
        retention = timedelta(days=get_settings().media_retention_days)
        for a in db.scalars(select(MediaAsset).where(MediaAsset.deleted_at.is_not(None),
                                                     MediaAsset.deleted_at < utcnow() -
                                                     retention)).all():
            get_storage().delete(a.key)
            db.delete(a)
        db.commit()
        return removed
    finally:
        db.close()


def purge_project(db: Session, p: Project) -> None:
    prefix = f"users/{p.owner_id}/projects/{p.id}/"
    for a in db.scalars(select(MediaAsset).where(MediaAsset.key.startswith(prefix))).all():
        try:
            get_storage().delete(a.key)
        except Exception:  # noqa: BLE001
            log.warning("could not delete %s", a.key)
        db.delete(a)
    db.query(ProjectCharacter).filter(ProjectCharacter.project_id == p.id).delete()
    db.delete(p)
    db.commit()
