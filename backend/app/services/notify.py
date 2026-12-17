"""In-app notifications plus Firebase Cloud Messaging push (when FCM_ENABLED=true)."""
from __future__ import annotations

import logging

from sqlalchemy import select
from sqlalchemy.orm import Session

from app.config import get_settings
from app.models import DeviceToken, Notification

log = logging.getLogger(__name__)


def notify_user(db: Session, user_id: str, title: str, body: str,
                data: dict[str, str] | None = None) -> None:
    db.add(Notification(user_id=user_id, title=title, body=body, data=data or {}))
    db.commit()
    if not get_settings().fcm_enabled:
        return
    tokens = db.scalars(select(DeviceToken.token).where(DeviceToken.user_id == user_id)).all()
    if not tokens:
        return
    try:
        from firebase_admin import messaging

        from app.auth import _firebase

        msg = messaging.MulticastMessage(
            tokens=list(tokens),
            notification=messaging.Notification(title=title, body=body),
            data={k: str(v) for k, v in (data or {}).items()},
            android=messaging.AndroidConfig(priority="high"),
        )
        resp = messaging.send_each_for_multicast(msg, app=_firebase())
        for tok, r in zip(tokens, resp.responses, strict=False):
            if not r.success and r.exception and "registration-token-not-registered" in str(
                    r.exception):
                db.query(DeviceToken).filter(DeviceToken.token == tok).delete()
        db.commit()
    except Exception as exc:  # noqa: BLE001 - push must never fail a job
        log.warning("FCM send failed: %s", exc)
