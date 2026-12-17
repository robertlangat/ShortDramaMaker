from __future__ import annotations

from fastapi import Depends, Header, HTTPException, status
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.auth import current_user
from app.db import get_db
from app.models import Character, Project, ProjectCharacter, Scene, User
from app.schemas import ProjectDetail, ProjectOut, SceneOut
from app.services.scripts import current_script
from app.services.storage import url_or_none


def owned_project(db: Session, user: User, project_id: str, include_deleted: bool = False
                  ) -> Project:
    p = db.get(Project, project_id)
    if p is None or p.owner_id != user.id or (p.deleted_at is not None and not include_deleted):
        raise HTTPException(status.HTTP_404_NOT_FOUND, "project not found")
    return p


def owned_scene(db: Session, user: User, scene_id: str) -> Scene:
    s = db.get(Scene, scene_id)
    if s is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "scene not found")
    owned_project(db, user, s.project_id)
    return s


def owned_character(db: Session, user: User, character_id: str) -> Character:
    c = db.get(Character, character_id)
    if c is None or c.owner_id != user.id or c.deleted_at is not None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "character not found")
    return c


def scene_out(s: Scene) -> SceneOut:
    out = SceneOut.model_validate(s)
    out.data = {k: v for k, v in (s.data or {}).items() if not k.startswith("_")} | {
        "line_timings": (s.data or {}).get("_line_timings")}
    out.image_url = url_or_none(s.image_key)
    out.video_url = url_or_none(s.lipsync_key or s.video_key)
    out.audio_url = url_or_none(s.audio_key)
    return out


def project_out(db: Session, p: Project) -> ProjectOut:
    out = ProjectOut.model_validate(p)
    out.scene_count = db.scalar(select(func.count()).select_from(Scene)
                                .where(Scene.project_id == p.id)) or 0
    out.thumbnail_url = url_or_none(p.thumbnail_key)
    out.final_video_url = url_or_none(p.final_video_key)
    return out


def project_detail(db: Session, p: Project) -> ProjectDetail:
    base = project_out(db, p).model_dump()
    detail = ProjectDetail(**base)
    detail.scenes = [scene_out(s) for s in p.scenes]
    detail.script = current_script(db, p)
    detail.character_ids = list(db.scalars(select(ProjectCharacter.character_id)
                                           .where(ProjectCharacter.project_id == p.id)).all())
    return detail


def idempotency_key(idempotency_key: str | None = Header(default=None, alias="Idempotency-Key")
                    ) -> str | None:
    if idempotency_key and len(idempotency_key) > 128:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "Idempotency-Key too long")
    return idempotency_key


__all__ = ["Depends", "current_user", "get_db"]
