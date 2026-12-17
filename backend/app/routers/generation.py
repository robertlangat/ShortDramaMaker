"""Generation endpoints. Every expensive operation becomes a background job: the credit cost
is estimated, charged atomically when the job is created (refunded on failure), and
repeated requests with the same Idempotency-Key return the original job."""
from __future__ import annotations

from typing import Any

from fastapi import APIRouter, Depends, HTTPException, status
from sqlalchemy.orm import Session

from app.db import get_db
from app.deps import idempotency_key, owned_character, owned_project, owned_scene
from app.models import Character, Project, ScriptVersion, User
from app.rendering import ffmpeg
from app.schemas import (
    AudioToVideoRequest,
    CharacterGenerateRequest,
    CharacterOut,
    CostEstimate,
    ImageGenerateRequest,
    JobOut,
    LipSyncRequest,
    QuickGenerateRequest,
    RegenerateSceneRequest,
    RenderRequest,
    Script,
    ScriptGenerateRequest,
    ScriptRewriteRequest,
    ScriptSaveRequest,
    ScriptVersionOut,
    SequelRequest,
    StoryboardGenerateRequest,
    TranscribeRequest,
    VideoGenerateRequest,
    VoiceGenerateRequest,
)
from app.services import appconfig, estimates, jobs, moderation, scripts
from app.services.ratelimit import generation_rate_limit
from app.services.storage import get_storage, url_or_none

router = APIRouter(prefix="/api/v1", tags=["generation"])


def _start(db: Session, user: User, job_type: str, project: Project | None,
           params: dict[str, Any], op: str, idem: str | None, **est: Any) -> JobOut:
    flags = appconfig.flags(db)
    if user.is_guest and not flags.get("guest_generation_enabled", True):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "sign in to generate")
    cost = estimates.estimate(db, op, **est)["credits"]
    job, created = jobs.create_job(db, user, job_type, project_id=project.id if project else None,
                                   params=params, cost=cost, idempotency_key=idem)
    if created:
        jobs.enqueue(job)
        db.refresh(job)
    return JobOut.model_validate(job)


def _guest_limits(user: User, duration: int) -> None:
    if user.is_guest and duration > 30:
        raise HTTPException(status.HTTP_403_FORBIDDEN,
                            "guest accounts can create videos up to 30 seconds")


def _scene_stats(p: Project) -> dict[str, Any]:
    lines = sum(len((s.data or {}).get("dialogue") or []) for s in p.scenes)
    return {"duration_s": sum(s.duration_s for s in p.scenes) or p.target_duration_s,
            "scenes": len(p.scenes) or None, "dialogue_lines": lines or None}


# --------------------------------------------------------------- estimates
@router.get("/credits/estimate", response_model=CostEstimate)
def estimate_cost(operation: str, duration_s: float = 30, project_id: str | None = None,
                  lipsync: bool = False, audio_minutes: float = 0,
                  user: User = Depends(generation_rate_limit), db: Session = Depends(get_db)):
    kwargs: dict[str, Any] = {"duration_s": duration_s, "lipsync": lipsync,
                              "audio_minutes": audio_minutes}
    if project_id:
        kwargs.update(_scene_stats(owned_project(db, user, project_id)))
    e = estimates.estimate(db, operation, **kwargs)
    return CostEstimate(operation=operation, credits=e["credits"], breakdown=e["breakdown"],
                        balance=user.credit_balance, sufficient=user.credit_balance >= e["credits"])


# --------------------------------------------------------------- scripts
@router.post("/scripts/generate", response_model=JobOut, status_code=202)
def generate_script(req: ScriptGenerateRequest, user: User = Depends(generation_rate_limit),
                    db: Session = Depends(get_db), idem: str | None = Depends(idempotency_key)):
    moderation.enforce_prompt(db, user.id, req.idea)
    _guest_limits(user, req.duration_s)
    if req.project_id:
        p = owned_project(db, user, req.project_id)
        p.idea, p.genre, p.style, p.language = req.idea, req.genre, req.style, req.language
        p.target_duration_s = req.duration_s
    else:
        p = Project(owner_id=user.id, idea=req.idea, genre=req.genre, style=req.style,
                    language=req.language, target_duration_s=req.duration_s)
        db.add(p)
    db.commit()
    return _start(db, user, "script", p, {**req.model_dump(), "project_id": p.id}, "script", idem,
                  duration_s=req.duration_s)


@router.post("/scripts/rewrite", response_model=JobOut, status_code=202)
def rewrite_script(req: ScriptRewriteRequest, user: User = Depends(generation_rate_limit),
                   db: Session = Depends(get_db), idem: str | None = Depends(idempotency_key)):
    p = owned_project(db, user, req.project_id)
    if p.current_script_version is None:
        raise HTTPException(status.HTTP_409_CONFLICT, "project has no script")
    if req.instructions:
        moderation.enforce_prompt(db, user.id, req.instructions)
    return _start(db, user, "script_rewrite", p, req.model_dump(), "script_rewrite", idem)


@router.post("/scripts/save", response_model=ScriptVersionOut)
def save_script(req: ScriptSaveRequest, user: User = Depends(generation_rate_limit),
                db: Session = Depends(get_db)):
    """Save a user-edited script as a new version (validated against the script schema)."""
    p = owned_project(db, user, req.project_id)
    moderation.enforce_prompt(db, user.id, req.content.model_dump_json())
    v = scripts.save_version(db, p, req.content, req.note or "edited", "user")
    db.commit()
    return ScriptVersionOut.model_validate(v)


@router.post("/scripts/validate")
def validate_script(body: dict[str, Any], user: User = Depends(generation_rate_limit)):
    try:
        s = Script.model_validate(body)
    except Exception as exc:  # noqa: BLE001
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, str(exc)[:2000]) from exc
    return {"valid": True, "total_duration_s": s.total_duration}


@router.get("/projects/{project_id}/scripts", response_model=list[ScriptVersionOut])
def list_script_versions(project_id: str, user: User = Depends(generation_rate_limit),
                         db: Session = Depends(get_db)):
    owned_project(db, user, project_id)
    rows = db.query(ScriptVersion).filter(ScriptVersion.project_id == project_id) \
        .order_by(ScriptVersion.version.desc()).all()
    return [ScriptVersionOut.model_validate(r) for r in rows]


@router.post("/projects/{project_id}/scripts/{version}/activate")
def activate_script_version(project_id: str, version: int,
                            user: User = Depends(generation_rate_limit),
                            db: Session = Depends(get_db)):
    p = owned_project(db, user, project_id)
    exists = db.query(ScriptVersion).filter_by(project_id=p.id, version=version).first()
    if not exists:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "version not found")
    p.current_script_version = version
    db.commit()
    return {"current_script_version": version}


# --------------------------------------------------------------- characters
@router.post("/characters/generate", response_model=JobOut, status_code=202)
def generate_character(req: CharacterGenerateRequest, user: User = Depends(generation_rate_limit),
                       db: Session = Depends(get_db),
                       idem: str | None = Depends(idempotency_key)):
    moderation.enforce_prompt(db, user.id, req.description)
    c = Character(owner_id=user.id, name=req.name or "New character",
                  description=req.description, attributes=req.attributes,
                  voice_id="narrator_neutral")
    db.add(c)
    db.flush()
    p = None
    if req.project_id:
        from app.services.production import link_character

        p = owned_project(db, user, req.project_id)
        link_character(db, p, c)
    db.commit()
    return _start(db, user, "character_image", p, {"character_id": c.id, "style": req.style},
                  "character_image", idem)


# --------------------------------------------------------------- storyboard / media
@router.post("/storyboards/generate", response_model=JobOut, status_code=202)
def generate_storyboard(req: StoryboardGenerateRequest,
                        user: User = Depends(generation_rate_limit),
                        db: Session = Depends(get_db),
                        idem: str | None = Depends(idempotency_key)):
    p = owned_project(db, user, req.project_id)
    if p.current_script_version is None:
        raise HTTPException(status.HTTP_409_CONFLICT, "generate a script first")
    script = scripts.current_script(db, p) or {}
    op = "storyboard" if req.generate_images else "none"
    return _start(db, user, "storyboard", p, req.model_dump(), op, idem,
                  duration_s=p.target_duration_s, scenes=len(script.get("scenes", [])))


@router.post("/images/generate", response_model=JobOut, status_code=202)
def generate_images(req: ImageGenerateRequest, user: User = Depends(generation_rate_limit),
                    db: Session = Depends(get_db), idem: str | None = Depends(idempotency_key)):
    p = owned_project(db, user, req.project_id)
    n = len(req.scene_ids) if req.scene_ids else len(p.scenes)
    return _start(db, user, "images", p, req.model_dump(), "images", idem, scenes=max(1, n))


@router.post("/videos/generate", response_model=JobOut, status_code=202)
def generate_videos(req: VideoGenerateRequest, user: User = Depends(generation_rate_limit),
                    db: Session = Depends(get_db), idem: str | None = Depends(idempotency_key)):
    p = owned_project(db, user, req.project_id)
    if not p.scenes:
        raise HTTPException(status.HTTP_409_CONFLICT, "generate a storyboard first")
    targets = [s for s in p.scenes if not req.scene_ids or s.id in req.scene_ids]
    return _start(db, user, "videos", p, req.model_dump(), "videos", idem,
                  duration_s=sum(s.duration_s for s in targets), scenes=len(targets))


@router.post("/videos/quick-generate", response_model=JobOut, status_code=202)
def quick_generate(req: QuickGenerateRequest, user: User = Depends(generation_rate_limit),
                   db: Session = Depends(get_db), idem: str | None = Depends(idempotency_key)):
    moderation.enforce_prompt(db, user.id, req.idea)
    _guest_limits(user, req.duration_s)
    p = Project(owner_id=user.id, kind="quick", idea=req.idea, genre=req.genre, style=req.style,
                language=req.language, target_duration_s=req.duration_s,
                aspect_ratio=req.aspect_ratio, status="generating", settings={"lipsync": True})
    db.add(p)
    db.commit()
    export = {"aspect_ratio": req.aspect_ratio, "subtitles": req.subtitles,
              "background_music": req.background_music}
    return _start(db, user, "quick_generate", p,
                  {**req.model_dump(), "project_id": p.id, "export": export}, "quick_generate",
                  idem, duration_s=req.duration_s, lipsync=True)


@router.post("/videos/regenerate-scene", response_model=JobOut, status_code=202)
def regenerate_scene(req: RegenerateSceneRequest, user: User = Depends(generation_rate_limit),
                     db: Session = Depends(get_db), idem: str | None = Depends(idempotency_key)):
    p = owned_project(db, user, req.project_id)
    s = owned_scene(db, user, req.scene_id)
    if s.project_id != p.id:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "scene not in project")
    moderation.enforce_prompt(db, user.id, str(req.changes))
    return _start(db, user, "regenerate_scene", p, req.model_dump(), "regenerate_scene", idem,
                  duration_s=s.duration_s, scenes=1,
                  dialogue_lines=len((s.data or {}).get("dialogue") or []))


@router.post("/videos/render", response_model=JobOut, status_code=202)
def render_video(req: RenderRequest, user: User = Depends(generation_rate_limit),
                 db: Session = Depends(get_db), idem: str | None = Depends(idempotency_key)):
    p = owned_project(db, user, req.project_id)
    if user.is_guest and req.export.resolution in ("2160p",):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "sign in to export in 4K")
    missing = [s.index + 1 for s in p.scenes if not s.video_key]
    if not p.scenes or missing:
        raise HTTPException(status.HTTP_409_CONFLICT,
                            {"error": "scenes_missing_video", "scenes": missing})
    p.settings = {**p.settings, "last_export": req.export.model_dump()}
    if req.timeline is not None:
        p.settings = {**p.settings, "timeline": req.timeline}
    db.commit()
    return _start(db, user, "render", p, req.model_dump(), "render", idem)


@router.post("/videos/sequel", response_model=JobOut, status_code=202)
def sequel(req: SequelRequest, user: User = Depends(generation_rate_limit),
           db: Session = Depends(get_db), idem: str | None = Depends(idempotency_key)):
    src = owned_project(db, user, req.project_id)
    if src.current_script_version is None:
        raise HTTPException(status.HTTP_409_CONFLICT, "source project has no script")
    if req.instructions:
        moderation.enforce_prompt(db, user.id, req.instructions)
    target = Project(owner_id=user.id, kind="episode", idea=src.idea, genre=src.genre,
                     style=src.style, language=src.language,
                     target_duration_s=src.target_duration_s, aspect_ratio=src.aspect_ratio,
                     title=f"{src.title} ({req.mode.replace('_', ' ')})"[:300],
                     settings={"source_project_id": src.id, "lipsync": True})
    db.add(target)
    db.commit()
    op = "quick_generate" if req.auto_generate_video else "sequel"
    return _start(db, user, "sequel", target,
                  {**req.model_dump(), "source_project_id": src.id}, op, idem,
                  duration_s=src.target_duration_s)


# --------------------------------------------------------------- audio / voice / lipsync
def _require_upload(db: Session, user: User, key: str):
    from app.models import MediaAsset

    a = db.query(MediaAsset).filter_by(key=key, owner_id=user.id).first()
    if a is None or a.deleted_at is not None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "upload not found")
    return a


@router.post("/audio/transcribe", response_model=JobOut, status_code=202)
def transcribe(req: TranscribeRequest, user: User = Depends(generation_rate_limit),
               db: Session = Depends(get_db), idem: str | None = Depends(idempotency_key)):
    a = _require_upload(db, user, req.upload_key)
    if a.kind != "audio":
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "upload is not audio")
    minutes = a.consent.get("duration_s", 60) / 60
    return _start(db, user, "transcribe", None, req.model_dump(), "transcribe", idem,
                  audio_minutes=minutes)


@router.post("/audio/to-video", response_model=JobOut, status_code=202)
def audio_to_video(req: AudioToVideoRequest, user: User = Depends(generation_rate_limit),
                   db: Session = Depends(get_db), idem: str | None = Depends(idempotency_key)):
    a = _require_upload(db, user, req.upload_key)
    if a.kind != "audio":
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "upload is not audio")
    if not a.consent.get("rights_confirmed"):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY,
                            "confirm you own or have rights to this audio")
    dur = float(a.consent.get("duration_s", 30))
    _guest_limits(user, int(dur))
    p = Project(owner_id=user.id, kind="audio_to_video", style=req.style,
                aspect_ratio=req.aspect_ratio, target_duration_s=int(round(dur)),
                title="Audio to video", status="generating")
    db.add(p)
    db.commit()
    return _start(db, user, "audio_to_video", p, req.model_dump(), "audio_to_video", idem,
                  duration_s=dur, audio_minutes=dur / 60, lipsync=True)


@router.post("/voices/generate", response_model=JobOut, status_code=202)
def generate_voice(req: VoiceGenerateRequest, user: User = Depends(generation_rate_limit),
                   db: Session = Depends(get_db), idem: str | None = Depends(idempotency_key)):
    moderation.enforce_prompt(db, user.id, req.text)
    p = owned_project(db, user, req.project_id) if req.project_id else None
    if req.scene_id:
        owned_scene(db, user, req.scene_id)
    return _start(db, user, "voice", p, req.model_dump(), "voice", idem)


@router.post("/voices/project", response_model=JobOut, status_code=202)
def generate_project_voices(req: VideoGenerateRequest, user: User = Depends(generation_rate_limit),
                            db: Session = Depends(get_db),
                            idem: str | None = Depends(idempotency_key)):
    """Voice every dialogue line of the project's scenes with each character's voice."""
    p = owned_project(db, user, req.project_id)
    if not p.scenes:
        raise HTTPException(status.HTTP_409_CONFLICT, "generate a storyboard first")
    stats = _scene_stats(p)
    return _start(db, user, "voices", p, req.model_dump(), "voices", idem,
                  dialogue_lines=stats["dialogue_lines"] or 0, scenes=stats["scenes"])


@router.post("/lipsync/generate", response_model=JobOut, status_code=202)
def generate_lipsync(req: LipSyncRequest, user: User = Depends(generation_rate_limit),
                     db: Session = Depends(get_db), idem: str | None = Depends(idempotency_key)):
    p = owned_project(db, user, req.project_id)
    s = owned_scene(db, user, req.scene_id)
    if s.project_id != p.id or not s.video_key:
        raise HTTPException(status.HTTP_409_CONFLICT, "scene has no video yet")
    if req.audio_key:
        _require_upload(db, user, req.audio_key)
    return _start(db, user, "lipsync", p, req.model_dump(), "lipsync", idem, scenes=1)


@router.get("/characters/{character_id}/preview", response_model=CharacterOut)
def character_preview(character_id: str, user: User = Depends(generation_rate_limit),
                      db: Session = Depends(get_db)):
    c = owned_character(db, user, character_id)
    out = CharacterOut.model_validate(c)
    out.reference_image_urls = [u for u in (url_or_none(k) for k in c.reference_image_keys) if u]
    return out


def media_duration(key: str) -> float:
    import tempfile
    from pathlib import Path

    with tempfile.TemporaryDirectory() as d:
        p = get_storage().get_to_file(key, Path(d) / "f")
        return ffmpeg.probe(p)["duration"]
