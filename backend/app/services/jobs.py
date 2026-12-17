"""Job lifecycle: creation (with idempotency + credit charge), stage-based progress,
cancellation, failure refunds and stale-job recovery."""
from __future__ import annotations

import logging
from contextlib import contextmanager
from datetime import timedelta
from typing import Any

from fastapi import HTTPException, status
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.models import Job, User, utcnow
from app.services import credits

log = logging.getLogger(__name__)

STAGES: dict[str, list[tuple[str, str]]] = {
    "script": [("script", "Writing your story")],
    "script_rewrite": [("script", "Rewriting your script")],
    "character_image": [("characters", "Creating characters")],
    "storyboard": [("storyboard", "Preparing your storyboard"),
                   ("images", "Drawing storyboard frames")],
    "images": [("images", "Drawing storyboard frames")],
    "videos": [("videos", "Generating video scenes")],
    "voices": [("voices", "Creating character voices")],
    "voice": [("voices", "Creating voice")],
    "lipsync": [("lipsync", "Synchronizing dialogue")],
    "render": [("render", "Rendering your drama")],
    "transcribe": [("transcribe", "Transcribing audio")],
    "quick_generate": [
        ("script", "Writing your story"), ("characters", "Creating characters"),
        ("storyboard", "Preparing your storyboard"), ("videos", "Generating video scenes"),
        ("voices", "Creating character voices"), ("lipsync", "Synchronizing dialogue"),
        ("effects", "Adding cinematic effects"), ("render", "Rendering your drama"),
    ],
    "regenerate_scene": [("scene", "Regenerating the scene"),
                         ("render", "Updating your video")],
    "sequel": [("context", "Reading previous episodes"), ("script", "Writing the next episode"),
               ("storyboard", "Preparing your storyboard"), ("videos", "Generating video scenes"),
               ("voices", "Creating character voices"), ("render", "Rendering your drama")],
    "audio_to_video": [("transcribe", "Transcribing your audio"),
                       ("storyboard", "Preparing scenes"), ("videos", "Generating video scenes"),
                       ("voices", "Preparing voices"), ("lipsync", "Synchronizing dialogue"),
                       ("render", "Rendering your video")],
}

TERMINAL = {"succeeded", "failed", "cancelled"}


class JobCancelled(Exception):
    pass


def create_job(db: Session, user: User, job_type: str, *, project_id: str | None,
               params: dict[str, Any], cost: int, idempotency_key: str | None,
               stages: list[str] | None = None) -> tuple[Job, bool]:
    """Returns (job, created). A repeated idempotency key returns the original job and
    charges nothing."""
    if idempotency_key:
        existing = db.scalar(select(Job).where(Job.user_id == user.id,
                                               Job.idempotency_key == idempotency_key))
        if existing is not None:
            return existing, False
    stage_defs = STAGES[job_type]
    if stages:
        stage_defs = [s for s in stage_defs if s[0] in stages]
    job = Job(user_id=user.id, project_id=project_id, type=job_type, params=params,
              credit_cost=cost, idempotency_key=idempotency_key,
              stages=[{"key": k, "label": label, "status": "pending", "progress": 0.0}
                      for k, label in stage_defs])
    db.add(job)
    db.flush()
    if cost > 0:
        credits.spend(db, user, cost, f"job:{job.id}", reference=f"{job_type}:{job.id}")
    db.commit()
    return job, True


def enqueue(job: Job) -> None:
    from app.tasks.worker import run_job

    run_job.delay(job.id)


def _recompute(job: Job) -> None:
    if job.stages:
        job.progress = round(sum(s["progress"] for s in job.stages) / len(job.stages), 4)


def set_stage(db: Session, job: Job, key: str, *, status_: str | None = None,
              progress: float | None = None) -> None:
    stages = [dict(s) for s in job.stages]
    for s in stages:
        if s["key"] == key:
            if status_:
                s["status"] = status_
            if progress is not None:
                s["progress"] = max(0.0, min(1.0, progress))
            if status_ == "done":
                s["progress"] = 1.0
            if status_ == "running":
                job.stage = key
    job.stages = stages  # reassign so SQLAlchemy sees the JSON change
    _recompute(job)
    db.commit()


def check_cancel(db: Session, job: Job) -> None:
    db.refresh(job, ["cancel_requested"])
    if job.cancel_requested:
        raise JobCancelled()


@contextmanager
def stage(db: Session, job: Job, key: str):
    if not any(s["key"] == key for s in job.stages):
        yield
        return
    current = next(s for s in job.stages if s["key"] == key)
    if current["status"] == "done":  # recovered job: stage already completed
        yield
        return
    check_cancel(db, job)
    set_stage(db, job, key, status_="running")
    yield
    set_stage(db, job, key, status_="done")


def stage_done(job: Job, key: str) -> bool:
    return any(s["key"] == key and s["status"] == "done" for s in job.stages)


def succeed(db: Session, job: Job, result: dict[str, Any] | None = None) -> None:
    job.status = "succeeded"
    job.progress = 1.0
    job.result = {**(job.result or {}), **(result or {})}
    job.finished_at = utcnow()
    db.commit()


def fail(db: Session, job: Job, error: str, *, refundable: bool = True,
         transient: bool = False) -> None:
    job.status = "failed"
    job.error = error[:2000]
    job.error_transient = transient
    job.finished_at = utcnow()
    if refundable and job.credit_cost > 0 and not job.credits_refunded:
        user = db.get(User, job.user_id)
        assert user is not None
        credits.refund(db, user, job.credit_cost, f"refund:{job.id}", reference=job.id)
        job.credits_refunded = True
    db.commit()


def cancel(db: Session, job: Job) -> Job:
    if job.status in TERMINAL:
        raise HTTPException(status.HTTP_409_CONFLICT, f"job already {job.status}")
    job.cancel_requested = True
    if job.status == "queued":
        mark_cancelled(db, job)
    db.commit()
    return job


def mark_cancelled(db: Session, job: Job) -> None:
    job.status = "cancelled"
    job.finished_at = utcnow()
    unused = round(job.credit_cost * (1 - (job.progress or 0)))
    if unused > 0 and not job.credits_refunded:
        user = db.get(User, job.user_id)
        assert user is not None
        credits.refund(db, user, unused, f"refund:{job.id}", reference=f"cancel:{job.id}")
        job.credits_refunded = True
    db.commit()


def stale_jobs(db: Session, older_than: timedelta = timedelta(minutes=15)) -> list[Job]:
    cutoff = utcnow() - older_than
    return list(db.scalars(select(Job).where(Job.status.in_(["running", "queued"]),
                                             Job.updated_at < cutoff)).all())
