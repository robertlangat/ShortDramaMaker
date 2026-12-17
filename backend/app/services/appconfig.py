"""Runtime configuration stored in the database so admins can switch providers, costs and
feature flags without a new app release."""
from __future__ import annotations

from typing import Any

from sqlalchemy.orm import Session

from app.config import get_settings
from app.models import AppConfig, utcnow

PROVIDER_KEYS = ["script", "image", "video", "voice", "transcription", "lipsync"]

DEFAULT_FLAGS: dict[str, Any] = {
    "ads_enabled": False,
    "billing_enabled": False,
    "subscriptions_enabled": False,
    "guest_generation_enabled": True,
    "max_video_duration_s": 300,
    "ad_test_mode": True,
}


def get_value(db: Session, key: str, default: Any = None) -> Any:
    row = db.get(AppConfig, key)
    return row.value if row is not None else default


def set_value(db: Session, key: str, value: Any, actor_id: str | None) -> None:
    row = db.get(AppConfig, key)
    if row is None:
        db.add(AppConfig(key=key, value=value, updated_by=actor_id))
    else:
        row.value = value
        row.updated_at = utcnow()
        row.updated_by = actor_id


def providers(db: Session) -> dict[str, str]:
    s = get_settings()
    base = {k: getattr(s, f"{k}_provider") for k in PROVIDER_KEYS}
    override = get_value(db, "providers", {}) or {}
    base.update({k: v for k, v in override.items() if k in PROVIDER_KEYS})
    return base


def flags(db: Session) -> dict[str, Any]:
    merged = dict(DEFAULT_FLAGS)
    merged.update(get_value(db, "flags", {}) or {})
    return merged
