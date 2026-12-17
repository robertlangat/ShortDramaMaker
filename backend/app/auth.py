"""Authentication: Firebase ID-token verification, with a dev mode for local testing.

Dev tokens look like `dev:<uid>:<email>` (or `dev:<uid>:guest` for guest users) and are
rejected whenever APP_ENV=production (enforced in config.get_settings()).
"""
from __future__ import annotations

import logging
from dataclasses import dataclass
from datetime import timedelta

from fastapi import Depends, Header, HTTPException, status
from sqlalchemy import select
from sqlalchemy.orm import Session

from app.config import get_settings
from app.db import get_db
from app.models import User, utcnow
from app.services import credits

log = logging.getLogger(__name__)
_firebase_app = None


@dataclass
class TokenClaims:
    uid: str
    email: str | None
    name: str | None
    picture: str | None
    is_guest: bool
    email_verified: bool


def _firebase():
    global _firebase_app
    if _firebase_app is None:
        import firebase_admin
        from firebase_admin import credentials

        s = get_settings()
        cred = (credentials.Certificate(s.firebase_credentials_json)
                if s.firebase_credentials_json else credentials.ApplicationDefault())
        _firebase_app = firebase_admin.initialize_app(
            cred, {"projectId": s.firebase_project_id} if s.firebase_project_id else None
        )
    return _firebase_app


def verify_token(token: str) -> TokenClaims:
    s = get_settings()
    if s.auth_mode == "dev":
        if not token.startswith("dev:"):
            raise HTTPException(status.HTTP_401_UNAUTHORIZED, "invalid dev token")
        parts = token.split(":", 2)
        if len(parts) < 2 or not parts[1]:
            raise HTTPException(status.HTTP_401_UNAUTHORIZED, "invalid dev token")
        email = parts[2] if len(parts) > 2 else None
        guest = email == "guest"
        return TokenClaims(parts[1], None if guest else email, None, None, guest, not guest)
    try:
        from firebase_admin import auth as fb_auth

        decoded = fb_auth.verify_id_token(token, app=_firebase(), check_revoked=True)
    except Exception as exc:  # noqa: BLE001 - firebase raises many types
        log.info("token verification failed: %s", type(exc).__name__)
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "invalid or expired token") from exc
    provider = (decoded.get("firebase") or {}).get("sign_in_provider")
    return TokenClaims(
        uid=decoded["uid"], email=decoded.get("email"), name=decoded.get("name"),
        picture=decoded.get("picture"), is_guest=provider == "anonymous",
        email_verified=bool(decoded.get("email_verified")),
    )


def get_or_create_user(db: Session, claims: TokenClaims) -> User:
    user = db.scalar(select(User).where(User.firebase_uid == claims.uid))
    s = get_settings()
    if user is None:
        user = User(
            firebase_uid=claims.uid, email=claims.email, display_name=claims.name,
            photo_url=claims.picture, is_guest=claims.is_guest,
        )
        if claims.email and claims.email.lower() in s.admin_email_list:
            user.role = "admin"
        db.add(user)
        db.flush()
        grant = s.guest_credits if claims.is_guest else s.free_signup_credits
        credits.grant(db, user, grant, "signup", f"signup:{user.id}")
        db.commit()
    elif user.is_guest and not claims.is_guest:
        # Guest upgraded to a full account (Firebase account linking keeps the uid).
        user.is_guest = False
        user.email = claims.email
        credits.grant(db, user, s.free_signup_credits - s.guest_credits, "signup",
                      f"upgrade:{user.id}")
        db.commit()
    now = utcnow()
    if user.last_seen_at is None or now - user.last_seen_at > timedelta(minutes=5):
        user.last_seen_at = now
        db.commit()
    return user


def current_user(
    authorization: str | None = Header(default=None), db: Session = Depends(get_db)
) -> User:
    if not authorization or not authorization.lower().startswith("bearer "):
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "missing bearer token")
    claims = verify_token(authorization[7:].strip())
    user = get_or_create_user(db, claims)
    if user.deleted_at is not None:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "account deleted")
    if user.is_suspended:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "account suspended")
    return user


def require_admin(user: User = Depends(current_user)) -> User:
    if user.role != "admin":
        raise HTTPException(status.HTTP_403_FORBIDDEN, "admin role required")
    return user


def require_full_account(user: User = Depends(current_user)) -> User:
    if user.is_guest:
        raise HTTPException(status.HTTP_403_FORBIDDEN, "sign in to use this feature")
    return user
