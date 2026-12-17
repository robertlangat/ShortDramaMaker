"""Provider webhooks. Signatures are HMAC-SHA256 over the raw body (header
`X-Signature: sha256=<hex>`), checked in constant time; events are de-duplicated by id.
Providers with a different documented scheme need their own verifier added here."""
from __future__ import annotations

import hashlib
import hmac
import json

from fastapi import APIRouter, Depends, Header, HTTPException, Request, status
from sqlalchemy import select
from sqlalchemy.exc import IntegrityError
from sqlalchemy.orm import Session

from app.config import get_settings
from app.db import get_db
from app.models import Job, WebhookEvent

router = APIRouter(prefix="/api/v1/webhooks", tags=["webhooks"])


def _secret(provider: str) -> str:
    s = get_settings()
    return {"runway": s.webhook_secret_runway}.get(provider) or s.webhook_secret_generic


def verify(provider: str, body: bytes, signature: str | None) -> None:
    secret = _secret(provider)
    if not secret or not signature:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "missing signature")
    expected = "sha256=" + hmac.new(secret.encode(), body, hashlib.sha256).hexdigest()
    if not hmac.compare_digest(expected, signature):
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "bad signature")


@router.post("/{provider}")
async def receive(provider: str, request: Request,
                  x_signature: str | None = Header(default=None),
                  db: Session = Depends(get_db)):
    body = await request.body()
    verify(provider, body, x_signature)
    try:
        payload = json.loads(body)
    except json.JSONDecodeError as exc:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "invalid json") from exc
    event_id = str(payload.get("id") or payload.get("event_id") or "")
    if not event_id:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, "missing event id")
    db.add(WebhookEvent(provider=provider, event_id=event_id, payload=payload))
    try:
        db.commit()
    except IntegrityError:
        db.rollback()
        return {"status": "duplicate"}
    task_id = payload.get("task_id") or payload.get("provider_job_id")
    if task_id:
        job = db.scalar(select(Job).where(Job.provider_job_id == str(task_id)))
        if job is not None:
            job.result = {**job.result, "webhook": {"status": payload.get("status"),
                                                    "event_id": event_id}}
            db.commit()
    return {"status": "ok"}
