"""Projects, scenes (storyboard editing), version history, characters and series."""
from __future__ import annotations

from datetime import datetime
from typing import Literal

from fastapi import APIRouter, Depends, HTTPException, Query, status
from pydantic import BaseModel
from sqlalchemy import or_, select
from sqlalchemy.orm import Session

from app.db import get_db
from app.deps import (
    owned_character,
    owned_project,
    owned_scene,
    project_detail,
    project_out,
    scene_out,
)
from app.models import (
    Character,
    Job,
    Project,
    ProjectCharacter,
    ProjectVersion,
    Scene,
    ScriptVersion,
    Series,
    User,
    utcnow,
)
from app.schemas import (
    CharacterIn,
    CharacterOut,
    ProjectDetail,
    ProjectIn,
    ProjectOut,
    ProjectPatch,
    SceneIn,
    SceneOut,
)
from app.services import moderation
from app.services.production import link_character
from app.services.ratelimit import api_rate_limit
from app.services.storage import url_or_none

router = APIRouter(prefix="/api/v1", tags=["projects"])

Filter = Literal["all", "drafts", "completed", "generating", "failed", "favourites", "deleted",
                 "series"]


@router.get("/projects", response_model=list[ProjectOut])
def list_projects(filter: Filter = "all", q: str | None = None,
                  sort: Literal["updated", "created", "title"] = "updated",
                  limit: int = Query(50, le=200), offset: int = 0,
                  user: User = Depends(api_rate_limit), db: Session = Depends(get_db)):
    stmt = select(Project).where(Project.owner_id == user.id)
    if filter == "deleted":
        stmt = stmt.where(Project.deleted_at.is_not(None))
    else:
        stmt = stmt.where(Project.deleted_at.is_(None))
    status_map = {"drafts": "draft", "completed": "completed", "generating": "generating",
                  "failed": "failed"}
    if filter in status_map:
        stmt = stmt.where(Project.status == status_map[filter])
    if filter == "favourites":
        stmt = stmt.where(Project.is_favorite.is_(True))
    if filter == "series":
        stmt = stmt.where(Project.series_id.is_not(None))
    if q:
        like = f"%{q.lower()}%"
        stmt = stmt.where(or_(Project.title.ilike(like), Project.idea.ilike(like)))
    order = {"updated": Project.updated_at.desc(), "created": Project.created_at.desc(),
             "title": Project.title.asc()}[sort]
    rows = db.scalars(stmt.order_by(order).limit(limit).offset(offset)).all()
    return [project_out(db, p) for p in rows]


@router.post("/projects", response_model=ProjectDetail, status_code=201)
def create_project(body: ProjectIn, user: User = Depends(api_rate_limit),
                   db: Session = Depends(get_db)):
    if body.idea:
        moderation.enforce_prompt(db, user.id, body.idea)
    p = Project(owner_id=user.id, **body.model_dump())
    db.add(p)
    db.commit()
    return project_detail(db, p)


@router.get("/projects/{project_id}", response_model=ProjectDetail)
def get_project(project_id: str, user: User = Depends(api_rate_limit),
                db: Session = Depends(get_db)):
    return project_detail(db, owned_project(db, user, project_id, include_deleted=True))


@router.patch("/projects/{project_id}", response_model=ProjectDetail)
def patch_project(project_id: str, body: ProjectPatch, user: User = Depends(api_rate_limit),
                  db: Session = Depends(get_db)):
    p = owned_project(db, user, project_id)
    data = body.model_dump(exclude_unset=True)
    incoming: datetime | None = data.pop("client_updated_at", None)
    # Offline sync: last-writer-wins using the client's edit timestamp.
    if incoming and p.client_updated_at and incoming < p.client_updated_at:
        raise HTTPException(status.HTTP_409_CONFLICT,
                            {"error": "stale_update", "server": project_detail(db, p)
                             .model_dump(mode="json")})
    if "settings" in data:
        data["settings"] = {**p.settings, **data["settings"]}
    for k, v in data.items():
        setattr(p, k, v)
    if incoming:
        p.client_updated_at = incoming
    db.commit()
    return project_detail(db, p)


@router.delete("/projects/{project_id}", status_code=204)
def delete_project(project_id: str, permanent: bool = False,
                   user: User = Depends(api_rate_limit), db: Session = Depends(get_db)):
    p = owned_project(db, user, project_id, include_deleted=True)
    for j in db.scalars(select(Job).where(Job.project_id == p.id,
                                          Job.status.in_(["queued", "running"]))).all():
        j.cancel_requested = True
    if permanent:
        from app.tasks.worker import purge_project

        db.commit()
        purge_project(db, p)
        return
    p.deleted_at = utcnow()
    db.commit()


@router.post("/projects/{project_id}/restore", response_model=ProjectOut)
def restore_project(project_id: str, user: User = Depends(api_rate_limit),
                    db: Session = Depends(get_db)):
    p = owned_project(db, user, project_id, include_deleted=True)
    p.deleted_at = None
    db.commit()
    return project_out(db, p)


@router.post("/projects/{project_id}/duplicate", response_model=ProjectDetail, status_code=201)
def duplicate_project(project_id: str, user: User = Depends(api_rate_limit),
                      db: Session = Depends(get_db)):
    src = owned_project(db, user, project_id)
    p = Project(owner_id=user.id, title=f"{src.title} (copy)"[:300], kind=src.kind,
                idea=src.idea, genre=src.genre, style=src.style, language=src.language,
                target_duration_s=src.target_duration_s, aspect_ratio=src.aspect_ratio,
                settings=dict(src.settings), current_script_version=src.current_script_version,
                thumbnail_key=src.thumbnail_key)
    db.add(p)
    db.flush()
    for v in db.scalars(select(ScriptVersion).where(ScriptVersion.project_id == src.id)).all():
        db.add(ScriptVersion(project_id=p.id, version=v.version, content=v.content,
                             note=v.note, provider=v.provider))
    for s in src.scenes:  # media keys are shared read-only; edits create new keys
        db.add(Scene(project_id=p.id, index=s.index, data=dict(s.data), duration_s=s.duration_s,
                     status=s.status, image_key=s.image_key, video_key=s.video_key,
                     audio_key=s.audio_key, lipsync_key=s.lipsync_key, revision=s.revision))
    for pc in db.scalars(select(ProjectCharacter).where(ProjectCharacter.project_id == src.id)):
        db.add(ProjectCharacter(project_id=p.id, character_id=pc.character_id, role=pc.role))
    db.commit()
    db.refresh(p)
    return project_detail(db, p)


# ------------------------------------------------------------------ scenes
@router.post("/projects/{project_id}/scenes", response_model=SceneOut, status_code=201)
def add_scene(project_id: str, body: SceneIn, position: int | None = None,
              user: User = Depends(api_rate_limit), db: Session = Depends(get_db)):
    p = owned_project(db, user, project_id)
    moderation.enforce_prompt(db, user.id, str(body.data))
    pos = len(p.scenes) if position is None else max(0, min(position, len(p.scenes)))
    for s in p.scenes:
        if s.index >= pos:
            s.index += 1
    s = Scene(project_id=p.id, index=pos, data=body.data, duration_s=body.duration_s)
    db.add(s)
    db.commit()
    return scene_out(s)


@router.patch("/scenes/{scene_id}", response_model=SceneOut)
def edit_scene(scene_id: str, body: SceneIn, user: User = Depends(api_rate_limit),
               db: Session = Depends(get_db)):
    s = owned_scene(db, user, scene_id)
    moderation.enforce_prompt(db, user.id, str(body.data))
    internal = {k: v for k, v in (s.data or {}).items() if k.startswith("_")}
    s.data = {**internal, **(s.data or {}), **body.data}
    s.duration_s = body.duration_s
    db.commit()
    return scene_out(s)


@router.delete("/scenes/{scene_id}", status_code=204)
def delete_scene(scene_id: str, user: User = Depends(api_rate_limit),
                 db: Session = Depends(get_db)):
    s = owned_scene(db, user, scene_id)
    p = db.get(Project, s.project_id)
    assert p is not None
    db.delete(s)
    db.flush()
    for i, sc in enumerate(sorted((x for x in p.scenes if x.id != scene_id),
                                  key=lambda x: x.index)):
        sc.index = i
    db.commit()


@router.post("/scenes/{scene_id}/duplicate", response_model=SceneOut, status_code=201)
def duplicate_scene(scene_id: str, user: User = Depends(api_rate_limit),
                    db: Session = Depends(get_db)):
    s = owned_scene(db, user, scene_id)
    p = db.get(Project, s.project_id)
    assert p is not None
    for x in p.scenes:
        if x.index > s.index:
            x.index += 1
    copy = Scene(project_id=p.id, index=s.index + 1, data=dict(s.data), duration_s=s.duration_s,
                 image_key=s.image_key, video_key=s.video_key, audio_key=s.audio_key,
                 lipsync_key=s.lipsync_key, status=s.status, revision=s.revision)
    db.add(copy)
    db.commit()
    return scene_out(copy)


class ReorderIn(BaseModel):
    scene_ids: list[str]


@router.post("/projects/{project_id}/scenes/reorder", response_model=list[SceneOut])
def reorder_scenes(project_id: str, body: ReorderIn, user: User = Depends(api_rate_limit),
                   db: Session = Depends(get_db)):
    p = owned_project(db, user, project_id)
    by_id = {s.id: s for s in p.scenes}
    if set(body.scene_ids) != set(by_id):
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY, "scene_ids must list every scene")
    for i, sid in enumerate(body.scene_ids):
        by_id[sid].index = i
    db.commit()
    db.refresh(p)
    return [scene_out(s) for s in p.scenes]


# ------------------------------------------------------------------ versions
@router.get("/projects/{project_id}/versions")
def list_versions(project_id: str, user: User = Depends(api_rate_limit),
                  db: Session = Depends(get_db)):
    owned_project(db, user, project_id)
    rows = db.scalars(select(ProjectVersion).where(ProjectVersion.project_id == project_id)
                      .order_by(ProjectVersion.version.desc())).all()
    return [{"version": v.version, "note": v.note, "created_at": v.created_at,
             "video_url": url_or_none(v.final_video_key),
             "srt_url": url_or_none(v.snapshot.get("srt_key")),
             "audio_url": url_or_none(v.snapshot.get("audio_key")),
             "duration_s": v.snapshot.get("probe", {}).get("duration"),
             "export": v.snapshot.get("export"), "upscaled": v.snapshot.get("upscaled")}
            for v in rows]


@router.post("/projects/{project_id}/versions/{version}/restore", response_model=ProjectDetail)
def restore_version(project_id: str, version: int, user: User = Depends(api_rate_limit),
                    db: Session = Depends(get_db)):
    p = owned_project(db, user, project_id)
    v = db.scalar(select(ProjectVersion).where(ProjectVersion.project_id == p.id,
                                               ProjectVersion.version == version))
    if v is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "version not found")
    snap = v.snapshot
    for s in list(p.scenes):
        db.delete(s)
    db.flush()
    for sd in snap["scenes"]:
        db.add(Scene(project_id=p.id, index=sd["index"], data=sd["data"],
                     duration_s=sd["duration_s"], image_key=sd["image_key"],
                     video_key=sd["video_key"], audio_key=sd["audio_key"],
                     lipsync_key=sd.get("lipsync_key"), revision=sd["revision"],
                     status="video_ready" if sd["video_key"] else "pending"))
    p.current_script_version = snap.get("script_version") or p.current_script_version
    p.final_video_key = v.final_video_key
    p.final_duration_s = snap.get("probe", {}).get("duration")
    db.commit()
    db.refresh(p)
    return project_detail(db, p)


# ------------------------------------------------------------------ characters
def _char_out(c: Character) -> CharacterOut:
    out = CharacterOut.model_validate(c)
    out.reference_image_urls = [u for u in (url_or_none(k) for k in c.reference_image_keys) if u]
    return out


@router.get("/characters", response_model=list[CharacterOut])
def list_characters(project_id: str | None = None, user: User = Depends(api_rate_limit),
                    db: Session = Depends(get_db)):
    stmt = select(Character).where(Character.owner_id == user.id, Character.deleted_at.is_(None))
    if project_id:
        owned_project(db, user, project_id)
        stmt = stmt.join(ProjectCharacter, ProjectCharacter.character_id == Character.id) \
            .where(ProjectCharacter.project_id == project_id)
    else:
        stmt = stmt.where(Character.in_library.is_(True))
    return [_char_out(c) for c in db.scalars(stmt.order_by(Character.updated_at.desc())).all()]


def _check_consent(db: Session, user: User, body: CharacterIn) -> None:
    from app.models import MediaAsset

    for key in body.reference_image_keys:
        a = db.scalar(select(MediaAsset).where(MediaAsset.key == key))
        if a is None or a.owner_id != user.id:
            raise HTTPException(status.HTTP_404_NOT_FOUND, f"reference image not found: {key}")
        if a.contains_real_person and not a.consent.get("consent_confirmed"):
            raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY,
                                "consent is required for photos of real people")
    if body.uses_real_person_photo and not body.consent_confirmed:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY,
                            "confirm you have the person's consent to use their likeness")


@router.post("/characters", response_model=CharacterOut, status_code=201)
def create_character(body: CharacterIn, user: User = Depends(api_rate_limit),
                     db: Session = Depends(get_db)):
    moderation.enforce_prompt(db, user.id, f"{body.name} {body.description}")
    _check_consent(db, user, body)
    data = body.model_dump(exclude={"consent_confirmed", "project_id"})
    c = Character(owner_id=user.id, **data,
                  consent_confirmed_at=utcnow() if body.consent_confirmed else None)
    db.add(c)
    db.flush()
    if body.project_id:
        link_character(db, owned_project(db, user, body.project_id), c)
    db.commit()
    return _char_out(c)


@router.put("/characters/{character_id}", response_model=CharacterOut)
def update_character(character_id: str, body: CharacterIn, user: User = Depends(api_rate_limit),
                     db: Session = Depends(get_db)):
    c = owned_character(db, user, character_id)
    moderation.enforce_prompt(db, user.id, f"{body.name} {body.description}")
    _check_consent(db, user, body)
    if c.appearance_locked and body.appearance_locked and \
            body.reference_image_keys[:1] != c.reference_image_keys[:1]:
        raise HTTPException(status.HTTP_409_CONFLICT,
                            "appearance is locked; unlock it to change reference images")
    for k, v in body.model_dump(exclude={"consent_confirmed", "project_id"}).items():
        setattr(c, k, v)
    if body.consent_confirmed and not c.consent_confirmed_at:
        c.consent_confirmed_at = utcnow()
    if body.project_id:
        link_character(db, owned_project(db, user, body.project_id), c)
    db.commit()
    return _char_out(c)


@router.delete("/characters/{character_id}", status_code=204)
def delete_character(character_id: str, user: User = Depends(api_rate_limit),
                     db: Session = Depends(get_db)):
    c = owned_character(db, user, character_id)
    c.deleted_at = utcnow()
    c.in_library = False
    db.commit()


@router.post("/projects/{project_id}/characters/{character_id}", status_code=204)
def attach_character(project_id: str, character_id: str, user: User = Depends(api_rate_limit),
                     db: Session = Depends(get_db)):
    link_character(db, owned_project(db, user, project_id), owned_character(db, user,
                                                                            character_id))
    db.commit()


@router.delete("/projects/{project_id}/characters/{character_id}", status_code=204)
def detach_character(project_id: str, character_id: str, user: User = Depends(api_rate_limit),
                     db: Session = Depends(get_db)):
    owned_project(db, user, project_id)
    db.query(ProjectCharacter).filter_by(project_id=project_id,
                                         character_id=character_id).delete()
    db.commit()


# ------------------------------------------------------------------ series
@router.get("/series")
def list_series(user: User = Depends(api_rate_limit), db: Session = Depends(get_db)):
    out = []
    for s in db.scalars(select(Series).where(Series.owner_id == user.id)
                        .order_by(Series.updated_at.desc())).all():
        eps = db.scalars(select(Project).where(Project.series_id == s.id,
                                               Project.deleted_at.is_(None))
                         .order_by(Project.episode_number)).all()
        out.append({"id": s.id, "title": s.title, "season": s.season,
                    "story_bible": s.story_bible,
                    "episodes": [project_out(db, e).model_dump(mode="json") for e in eps]})
    return out


@router.get("/series/{series_id}")
def get_series(series_id: str, user: User = Depends(api_rate_limit),
               db: Session = Depends(get_db)):
    s = db.get(Series, series_id)
    if s is None or s.owner_id != user.id:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "series not found")
    eps = db.scalars(select(Project).where(Project.series_id == s.id,
                                           Project.deleted_at.is_(None))
                     .order_by(Project.episode_number)).all()
    return {"id": s.id, "title": s.title, "season": s.season, "story_bible": s.story_bible,
            "episodes": [project_out(db, e).model_dump(mode="json") for e in eps]}
