"""Account, uploads, signed media, jobs, templates, credits/billing, reports, app config."""
from __future__ import annotations

import hashlib
import logging
import tempfile
from pathlib import Path

from fastapi import (
    APIRouter,
    Depends,
    File,
    Form,
    HTTPException,
    Query,
    Request,
    UploadFile,
    status,
)
from fastapi.responses import FileResponse
from sqlalchemy import desc, select
from sqlalchemy.orm import Session

from app.auth import current_user, require_full_account
from app.config import get_settings
from app.db import get_db
from app.models import (
    ContentReport,
    CreditTransaction,
    DeviceToken,
    Job,
    MediaAsset,
    Notification,
    Project,
    Template,
    User,
    utcnow,
)
from app.providers.registry import get_provider
from app.rendering import ffmpeg
from app.schemas import (
    ASPECT_RATIOS,
    DURATIONS,
    GENRES,
    LANGUAGES,
    STYLES,
    CreditTxOut,
    DeviceTokenIn,
    JobOut,
    PurchaseVerifyRequest,
    ReportIn,
    TemplateOut,
    UploadOut,
    UserOut,
    UserUpdate,
)
from app.services import appconfig, billing, credits, jobs
from app.services.ratelimit import api_rate_limit
from app.services.storage import LocalStorage, get_storage, url_or_none, verify_signature

log = logging.getLogger(__name__)
router = APIRouter(prefix="/api/v1", tags=["account"])


# ------------------------------------------------------------------ me
@router.get("/me", response_model=UserOut)
def me(user: User = Depends(api_rate_limit)):
    return UserOut.model_validate(user)


@router.patch("/me", response_model=UserOut)
def update_me(body: UserUpdate, user: User = Depends(api_rate_limit),
              db: Session = Depends(get_db)):
    for k, v in body.model_dump(exclude_unset=True).items():
        setattr(user, k, v)
    db.commit()
    return UserOut.model_validate(user)


@router.delete("/me", status_code=204)
def delete_account(user: User = Depends(current_user), db: Session = Depends(get_db)):
    """Delete the account: cancels jobs, purges projects/media, removes the Firebase user."""
    from app.tasks.worker import purge_project

    for j in db.scalars(select(Job).where(Job.user_id == user.id,
                                          Job.status.in_(["queued", "running"]))).all():
        j.cancel_requested = True
    db.commit()
    for p in db.scalars(select(Project).where(Project.owner_id == user.id)).all():
        purge_project(db, p)
    for a in db.scalars(select(MediaAsset).where(MediaAsset.owner_id == user.id)).all():
        try:
            get_storage().delete(a.key)
        except Exception:  # noqa: BLE001
            log.warning("could not delete media %s", a.key)
        db.delete(a)
    if get_settings().auth_mode == "firebase":
        try:
            from firebase_admin import auth as fb_auth

            from app.auth import _firebase

            fb_auth.delete_user(user.firebase_uid, app=_firebase())
        except Exception as exc:  # noqa: BLE001
            log.warning("firebase delete failed: %s", exc)
    uid = user.id
    db.query(DeviceToken).filter(DeviceToken.user_id == uid).delete()
    user.deleted_at = utcnow()
    user.email = None
    user.display_name = None
    user.photo_url = None
    user.firebase_uid = f"deleted:{uid}"
    db.commit()


@router.post("/me/daily-reward", response_model=CreditTxOut)
def daily_reward(user: User = Depends(require_full_account), db: Session = Depends(get_db)):
    tx = credits.claim_daily_reward(db, user, get_settings().daily_reward_credits)
    db.commit()
    return CreditTxOut.model_validate(tx)


@router.post("/me/device-tokens", status_code=204)
def register_device(body: DeviceTokenIn, user: User = Depends(api_rate_limit),
                    db: Session = Depends(get_db)):
    existing = db.scalar(select(DeviceToken).where(DeviceToken.token == body.token))
    if existing:
        existing.user_id = user.id
    else:
        db.add(DeviceToken(user_id=user.id, token=body.token, platform=body.platform))
    db.commit()


@router.get("/me/notifications")
def notifications(user: User = Depends(api_rate_limit), db: Session = Depends(get_db)):
    rows = db.scalars(select(Notification).where((Notification.user_id == user.id) |
                                                 (Notification.user_id.is_(None)))
                      .order_by(desc(Notification.created_at)).limit(50)).all()
    return [{"id": n.id, "title": n.title, "body": n.body, "data": n.data, "read": n.read,
             "created_at": n.created_at} for n in rows]


# ------------------------------------------------------------------ uploads
SNIFF = [(b"\x89PNG", "image/png", "image"), (b"\xff\xd8\xff", "image/jpeg", "image"),
         (b"RIFF", "audio/wav", "audio"), (b"ID3", "audio/mpeg", "audio"),
         (b"\xff\xfb", "audio/mpeg", "audio"), (b"\xff\xf3", "audio/mpeg", "audio"),
         (b"\xff\xf1", "audio/aac", "audio"), (b"\xff\xf9", "audio/aac", "audio")]


def _sniff(head: bytes, filename: str) -> tuple[str, str]:
    for magic, ctype, kind in SNIFF:
        if head.startswith(magic):
            if magic == b"RIFF" and head[8:12] == b"WEBP":
                return "image/webp", "image"
            return ctype, kind
    if head[4:8] == b"ftyp":
        brand = head[8:12]
        if brand in (b"M4A ", b"M4B "):
            return "audio/mp4", "audio"
        return ("audio/mp4", "audio") if filename.lower().endswith((".m4a", ".aac")) \
            else ("video/mp4", "video")
    raise HTTPException(status.HTTP_415_UNSUPPORTED_MEDIA_TYPE,
                        "supported: PNG, JPEG, WEBP, MP3, WAV, M4A, AAC, MP4")


@router.post("/uploads", response_model=UploadOut, status_code=201)
async def upload(file: UploadFile = File(...), contains_real_person: bool = Form(False),
                 consent_confirmed: bool = Form(False), rights_confirmed: bool = Form(False),
                 purpose: str = Form("general"), user: User = Depends(api_rate_limit),
                 db: Session = Depends(get_db)):
    s = get_settings()
    if contains_real_person and not consent_confirmed:
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY,
                            "consent from the person shown or heard is required")
    limit = s.max_upload_mb * 1024 * 1024
    with tempfile.NamedTemporaryFile(delete=False, dir=None) as tmp:
        size, h = 0, hashlib.sha256()
        while chunk := await file.read(1024 * 1024):
            size += len(chunk)
            if size > limit:
                Path(tmp.name).unlink(missing_ok=True)
                raise HTTPException(status.HTTP_413_REQUEST_ENTITY_TOO_LARGE, "file too large")
            h.update(chunk)
            tmp.write(chunk)
        path = Path(tmp.name)
    try:
        ctype, kind = _sniff(path.read_bytes()[:16], file.filename or "")
        meta: dict = {"consent_confirmed": consent_confirmed, "rights_confirmed": rights_confirmed,
                      "purpose": purpose, "confirmed_at": utcnow().isoformat()}
        if kind in ("audio", "video"):
            try:
                info = ffmpeg.probe(path)
            except ffmpeg.RenderError as exc:
                raise HTTPException(status.HTTP_415_UNSUPPORTED_MEDIA_TYPE,
                                    "unreadable media") from exc
            meta["duration_s"] = info["duration"]
            if info["duration"] > 600:
                raise HTTPException(status.HTTP_413_REQUEST_ENTITY_TOO_LARGE,
                                    "media longer than 10 minutes")
        ext = {"image/png": "png", "image/jpeg": "jpg", "image/webp": "webp", "audio/wav": "wav",
               "audio/mpeg": "mp3", "audio/aac": "aac", "audio/mp4": "m4a",
               "video/mp4": "mp4"}[ctype]
        a = MediaAsset(owner_id=user.id, kind=kind, content_type=ctype, size_bytes=size,
                       sha256=h.hexdigest(), contains_real_person=contains_real_person,
                       consent=meta, key="")
        db.add(a)
        db.flush()
        a.key = f"users/{user.id}/uploads/{a.id}.{ext}"
        get_storage().put_file(a.key, path, ctype)
        db.commit()
    finally:
        path.unlink(missing_ok=True)
    return UploadOut(id=a.id, key=a.key, url=get_storage().signed_url(a.key), content_type=ctype,
                     size_bytes=size)


@router.get("/media/{key:path}")
def media(key: str, expires: int = Query(...), sig: str = Query(...)):
    """Serves local-storage media behind HMAC-signed, expiring URLs (S3 uses presigned URLs)."""
    if not verify_signature(key, expires, sig):
        raise HTTPException(status.HTTP_403_FORBIDDEN, "invalid or expired link")
    store = get_storage()
    if not isinstance(store, LocalStorage) or not store.exists(key):
        raise HTTPException(status.HTTP_404_NOT_FOUND, "not found")
    return FileResponse(store.path(key))


# ------------------------------------------------------------------ jobs
@router.get("/jobs", response_model=list[JobOut])
def list_jobs(active: bool = False, user: User = Depends(api_rate_limit),
              db: Session = Depends(get_db)):
    stmt = select(Job).where(Job.user_id == user.id)
    if active:
        stmt = stmt.where(Job.status.in_(["queued", "running"]))
    return [JobOut.model_validate(j) for j in
            db.scalars(stmt.order_by(desc(Job.created_at)).limit(50)).all()]


@router.get("/jobs/{job_id}", response_model=JobOut)
def get_job(job_id: str, user: User = Depends(api_rate_limit), db: Session = Depends(get_db)):
    j = db.get(Job, job_id)
    if j is None or j.user_id != user.id:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "job not found")
    out = JobOut.model_validate(j)
    res = dict(out.result)
    for k in ("video_key", "srt_key", "thumbnail_key", "audio_key", "reference_image_key"):
        if res.get(k):
            res[k.replace("_key", "_url")] = url_or_none(res[k])
    out.result = res
    return out


@router.post("/jobs/{job_id}/cancel", response_model=JobOut)
def cancel_job(job_id: str, user: User = Depends(api_rate_limit), db: Session = Depends(get_db)):
    j = db.get(Job, job_id)
    if j is None or j.user_id != user.id:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "job not found")
    return JobOut.model_validate(jobs.cancel(db, j))


# ------------------------------------------------------------------ templates
@router.get("/templates", response_model=list[TemplateOut])
def list_templates(kind: str | None = None, category: str | None = None,
                   featured: bool | None = None,
                   sort: str = Query("featured", pattern="^(featured|trending|title)$"),
                   db: Session = Depends(get_db)):
    """Public: templates can be browsed before registration."""
    stmt = select(Template).where(Template.active.is_(True))
    if kind:
        stmt = stmt.where(Template.kind == kind)
    if category:
        stmt = stmt.where(Template.category == category)
    if featured is not None:
        stmt = stmt.where(Template.is_featured.is_(featured))
    order = {"featured": (desc(Template.is_featured), desc(Template.usage_count)),
             "trending": (desc(Template.usage_count),), "title": (Template.title,)}[sort]
    out = []
    for t in db.scalars(stmt.order_by(*order)).all():
        o = TemplateOut.model_validate(t)
        o.thumbnail_url = url_or_none(t.thumbnail_key)
        out.append(o)
    return out


@router.post("/templates/{template_id}/use", response_model=TemplateOut)
def use_template(template_id: str, user: User = Depends(api_rate_limit),
                 db: Session = Depends(get_db)):
    """Counts real usage; 'trending' is ordered by this counter."""
    t = db.get(Template, template_id)
    if t is None or not t.active:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "template not found")
    t.usage_count += 1
    db.commit()
    return TemplateOut.model_validate(t)


# ------------------------------------------------------------------ credits / billing
@router.get("/credits/balance")
def balance(user: User = Depends(api_rate_limit), db: Session = Depends(get_db)):
    return {"balance": user.credit_balance, "costs": credits.costs(db),
            "daily_reward_available": user.last_daily_reward_at is None or
            (utcnow() - user.last_daily_reward_at).total_seconds() > 20 * 3600}


@router.get("/credits/transactions", response_model=list[CreditTxOut])
def transactions(user: User = Depends(api_rate_limit), db: Session = Depends(get_db)):
    rows = db.scalars(select(CreditTransaction).where(CreditTransaction.user_id == user.id)
                      .order_by(desc(CreditTransaction.created_at)).limit(200)).all()
    return [CreditTxOut.model_validate(r) for r in rows]


@router.get("/credits/packages")
def packages(db: Session = Depends(get_db)):
    flags = appconfig.flags(db)
    return {"billing_enabled": flags.get("billing_enabled", False),
            "subscriptions_enabled": flags.get("subscriptions_enabled", False),
            "packages": billing.packages(db)}


@router.post("/billing/verify", response_model=CreditTxOut)
def verify_purchase(body: PurchaseVerifyRequest, user: User = Depends(require_full_account),
                    db: Session = Depends(get_db)):
    if not appconfig.flags(db).get("billing_enabled"):
        raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, "billing is not enabled")
    tx = billing.verify_and_grant(db, user, body)
    db.commit()
    return CreditTxOut.model_validate(tx)


@router.get("/ads/reward-callback")
def admob_ssv(request: Request, db: Session = Depends(get_db)):
    """AdMob server-side verification callback for rewarded ads. The signature is verified
    against Google's published keys before any credit is granted (once per transaction)."""
    if not appconfig.flags(db).get("ads_enabled"):
        raise HTTPException(status.HTTP_503_SERVICE_UNAVAILABLE, "ads are not enabled")
    tx = billing.admob_ssv(db, request.url.query)
    db.commit()
    return {"ok": True, "transaction": tx.id if tx else None}


# ------------------------------------------------------------------ reports
@router.post("/reports", status_code=201)
def report(body: ReportIn, user: User = Depends(api_rate_limit), db: Session = Depends(get_db)):
    r = ContentReport(reporter_id=user.id, project_id=body.project_id, reason=body.reason,
                      details=body.details)
    db.add(r)
    db.commit()
    return {"id": r.id, "status": r.status}


# ------------------------------------------------------------------ config for the app
@router.get("/config")
def app_config(db: Session = Depends(get_db)):
    """What the Android app may show. Options come from the *configured* providers so the
    app never offers something the backend can't do."""
    caps: dict = {}
    for kind in ("script", "image", "video", "voice", "transcription", "lipsync"):
        try:
            p = get_provider(db, kind)
            c = p.capabilities()
            caps[kind] = {"provider": p.name, "demo": p.is_demo, "styles": c.styles,
                          "aspect_ratios": c.aspect_ratios, "clip_durations_s": c.clip_durations_s,
                          "voices": c.voices, "languages": c.languages,
                          "pitch_control": c.pitch_control, "diarization": c.diarization,
                          "image_to_video": c.image_to_video,
                          "max_reference_images": c.max_reference_images}
        except Exception as exc:  # noqa: BLE001
            caps[kind] = {"provider": None, "error": str(exc)}
    video_styles = caps.get("video", {}).get("styles") or STYLES
    flags = appconfig.flags(db)
    return {
        "generation_mode": get_settings().generation_mode,
        "flags": flags, "genres": GENRES, "styles": [s for s in STYLES if s in video_styles],
        "durations_s": [d for d in DURATIONS if d <= flags.get("max_video_duration_s", 300)],
        "aspect_ratios": list(ASPECT_RATIOS), "languages": LANGUAGES,
        "export": {"resolutions": ["480p", "720p", "1080p", "2160p"], "fps": [24, 25, 30, 60]},
        "capabilities": caps,
        "ads": {"enabled": flags.get("ads_enabled", False),
                "test_mode": flags.get("ad_test_mode", True)},
        "legal": {"privacy_policy_url": appconfig.get_value(db, "privacy_policy_url", ""),
                  "terms_url": appconfig.get_value(db, "terms_url", "")},
    }
