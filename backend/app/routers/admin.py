"""Admin API. Every route requires role=admin (server-side) and writes an audit log entry
for mutations."""
from __future__ import annotations

from datetime import timedelta
from typing import Any

from fastapi import APIRouter, Body, Depends, HTTPException, Query, status
from pydantic import BaseModel, Field
from sqlalchemy import desc, func, or_, select
from sqlalchemy.orm import Session

from app.auth import require_admin
from app.db import get_db
from app.models import (
    AuditLog,
    ContentReport,
    CreditTransaction,
    Job,
    MediaAsset,
    ModerationEvent,
    Project,
    ProviderUsage,
    Purchase,
    Template,
    User,
    utcnow,
)
from app.providers.registry import available
from app.schemas import JobOut, TemplateIn, TemplateOut, UserOut
from app.services import appconfig, credits, notify

router = APIRouter(prefix="/api/v1/admin", tags=["admin"])


def audit(db: Session, actor: User, action: str, target: str | None, details: dict) -> None:
    db.add(AuditLog(actor_id=actor.id, action=action, target=target, details=details))


@router.get("/stats")
def stats(admin: User = Depends(require_admin), db: Session = Depends(get_db)):
    now = utcnow()
    day = now - timedelta(days=1)
    count = lambda stmt: db.scalar(stmt) or 0  # noqa: E731
    return {
        "total_users": count(select(func.count()).select_from(User)
                             .where(User.deleted_at.is_(None))),
        "daily_active_users": count(select(func.count()).select_from(User)
                                    .where(User.last_seen_at >= day)),
        "total_videos": count(select(func.count()).select_from(Project)
                              .where(Project.final_video_key.is_not(None))),
        "active_jobs": count(select(func.count()).select_from(Job)
                             .where(Job.status.in_(["queued", "running"]))),
        "failed_jobs_24h": count(select(func.count()).select_from(Job)
                                 .where(Job.status == "failed", Job.updated_at >= day)),
        "api_cost_usd_30d": round(float(db.scalar(
            select(func.coalesce(func.sum(ProviderUsage.estimated_cost_usd), 0))
            .where(ProviderUsage.created_at >= now - timedelta(days=30))) or 0), 4),
        "purchases_30d": count(select(func.count()).select_from(Purchase)
                               .where(Purchase.created_at >= now - timedelta(days=30))),
        "credits_purchased_30d": count(select(func.coalesce(func.sum(Purchase.credits), 0))
                                       .where(Purchase.created_at >= now - timedelta(days=30))),
        "storage_bytes": count(select(func.coalesce(func.sum(MediaAsset.size_bytes), 0))
                               .where(MediaAsset.deleted_at.is_(None))),
        "open_reports": count(select(func.count()).select_from(ContentReport)
                              .where(ContentReport.status == "open")),
    }


@router.get("/provider-usage")
def provider_usage(days: int = 30, admin: User = Depends(require_admin),
                   db: Session = Depends(get_db)):
    since = utcnow() - timedelta(days=days)
    rows = db.execute(select(ProviderUsage.provider, ProviderUsage.operation,
                             func.count(), func.sum(ProviderUsage.units),
                             func.sum(ProviderUsage.estimated_cost_usd))
                      .where(ProviderUsage.created_at >= since)
                      .group_by(ProviderUsage.provider, ProviderUsage.operation)).all()
    return [{"provider": r[0], "operation": r[1], "calls": r[2], "units": float(r[3] or 0),
             "estimated_cost_usd": round(float(r[4] or 0), 4)} for r in rows]


@router.get("/revenue")
def revenue(days: int = 30, admin: User = Depends(require_admin), db: Session = Depends(get_db)):
    since = utcnow() - timedelta(days=days)
    rows = db.execute(select(Purchase.product_id, func.count(), func.sum(Purchase.credits))
                      .where(Purchase.created_at >= since)
                      .group_by(Purchase.product_id)).all()
    return {"note": "Revenue in currency comes from Play Console reports; this lists verified "
                    "purchases by product.",
            "by_product": [{"product_id": r[0], "purchases": r[1], "credits": int(r[2] or 0)}
                           for r in rows]}


# ------------------------------------------------------------------ users
@router.get("/users", response_model=list[UserOut])
def users(q: str | None = None, limit: int = Query(50, le=200), offset: int = 0,
          admin: User = Depends(require_admin), db: Session = Depends(get_db)):
    stmt = select(User).where(User.deleted_at.is_(None))
    if q:
        stmt = stmt.where(or_(User.email.ilike(f"%{q}%"), User.display_name.ilike(f"%{q}%")))
    return [UserOut.model_validate(u) for u in
            db.scalars(stmt.order_by(desc(User.created_at)).limit(limit).offset(offset)).all()]


class UserAdminPatch(BaseModel):
    role: str | None = Field(default=None, pattern="^(user|admin)$")
    is_suspended: bool | None = None


@router.patch("/users/{user_id}", response_model=UserOut)
def patch_user(user_id: str, body: UserAdminPatch, admin: User = Depends(require_admin),
               db: Session = Depends(get_db)):
    u = db.get(User, user_id)
    if u is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "user not found")
    if u.id == admin.id and body.role == "user":
        raise HTTPException(status.HTTP_409_CONFLICT, "cannot demote yourself")
    for k, v in body.model_dump(exclude_unset=True).items():
        setattr(u, k, v)
    audit(db, admin, "user.update", u.id, body.model_dump(exclude_unset=True))
    db.commit()
    return UserOut.model_validate(u)


class CreditAdjust(BaseModel):
    amount: int
    reason: str = Field(min_length=3, max_length=200)
    request_id: str = Field(min_length=8, max_length=64)


@router.post("/users/{user_id}/credits")
def adjust_credits(user_id: str, body: CreditAdjust, admin: User = Depends(require_admin),
                   db: Session = Depends(get_db)):
    u = db.get(User, user_id)
    if u is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "user not found")
    key = f"admin:{body.request_id}"
    if body.amount >= 0:
        tx = credits.grant(db, u, body.amount, "admin", key, reference=body.reason)
    else:
        tx = credits._apply(db, u, body.amount, "admin", key, body.reason)
    audit(db, admin, "credits.adjust", u.id, body.model_dump())
    db.commit()
    return {"balance": tx.balance_after}


@router.get("/users/{user_id}/transactions")
def user_transactions(user_id: str, admin: User = Depends(require_admin),
                      db: Session = Depends(get_db)):
    rows = db.scalars(select(CreditTransaction).where(CreditTransaction.user_id == user_id)
                      .order_by(desc(CreditTransaction.created_at)).limit(200)).all()
    return [{"amount": r.amount, "kind": r.kind, "reference": r.reference,
             "balance_after": r.balance_after, "created_at": r.created_at} for r in rows]


# ------------------------------------------------------------------ jobs
@router.get("/jobs", response_model=list[JobOut])
def admin_jobs(status_: str | None = Query(None, alias="status"), limit: int = 100,
               admin: User = Depends(require_admin), db: Session = Depends(get_db)):
    stmt = select(Job)
    if status_:
        stmt = stmt.where(Job.status == status_)
    return [JobOut.model_validate(j) for j in
            db.scalars(stmt.order_by(desc(Job.created_at)).limit(min(limit, 500))).all()]


# ------------------------------------------------------------------ templates
@router.get("/templates", response_model=list[TemplateOut])
def admin_templates(admin: User = Depends(require_admin), db: Session = Depends(get_db)):
    return [TemplateOut.model_validate(t) for t in
            db.scalars(select(Template).order_by(Template.title)).all()]


@router.post("/templates", response_model=TemplateOut, status_code=201)
def create_template(body: TemplateIn, admin: User = Depends(require_admin),
                    db: Session = Depends(get_db)):
    if db.scalar(select(Template).where(Template.slug == body.slug)):
        raise HTTPException(status.HTTP_409_CONFLICT, "slug exists")
    t = Template(**body.model_dump())
    db.add(t)
    audit(db, admin, "template.create", body.slug, {})
    db.commit()
    return TemplateOut.model_validate(t)


@router.put("/templates/{template_id}", response_model=TemplateOut)
def update_template(template_id: str, body: TemplateIn, admin: User = Depends(require_admin),
                    db: Session = Depends(get_db)):
    t = db.get(Template, template_id)
    if t is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "template not found")
    for k, v in body.model_dump().items():
        setattr(t, k, v)
    audit(db, admin, "template.update", t.slug, {})
    db.commit()
    return TemplateOut.model_validate(t)


@router.delete("/templates/{template_id}", status_code=204)
def delete_template(template_id: str, admin: User = Depends(require_admin),
                    db: Session = Depends(get_db)):
    t = db.get(Template, template_id)
    if t is not None:
        t.active = False
        audit(db, admin, "template.deactivate", t.slug, {})
        db.commit()


# ------------------------------------------------------------------ moderation
@router.get("/reports")
def reports(status_: str = Query("open", alias="status"), admin: User = Depends(require_admin),
            db: Session = Depends(get_db)):
    rows = db.scalars(select(ContentReport).where(ContentReport.status == status_)
                      .order_by(desc(ContentReport.created_at)).limit(200)).all()
    return [{"id": r.id, "reporter_id": r.reporter_id, "project_id": r.project_id,
             "reason": r.reason, "details": r.details, "status": r.status,
             "created_at": r.created_at} for r in rows]


class ReportAction(BaseModel):
    action: str = Field(pattern="^(dismiss|remove_content|suspend_user)$")
    note: str | None = None


@router.post("/reports/{report_id}/resolve")
def resolve_report(report_id: str, body: ReportAction, admin: User = Depends(require_admin),
                   db: Session = Depends(get_db)):
    r = db.get(ContentReport, report_id)
    if r is None:
        raise HTTPException(status.HTTP_404_NOT_FOUND, "report not found")
    if body.action in ("remove_content", "suspend_user") and r.project_id:
        p = db.get(Project, r.project_id)
        if p is not None:
            p.deleted_at = utcnow()
            p.is_public = False
            if body.action == "suspend_user":
                owner = db.get(User, p.owner_id)
                if owner is not None:
                    owner.is_suspended = True
    r.status = "resolved"
    audit(db, admin, f"report.{body.action}", r.id, {"note": body.note})
    db.commit()
    return {"status": r.status}


@router.get("/moderation-events")
def moderation_events(admin: User = Depends(require_admin), db: Session = Depends(get_db)):
    rows = db.scalars(select(ModerationEvent).order_by(desc(ModerationEvent.created_at))
                      .limit(200)).all()
    return [{"id": e.id, "user_id": e.user_id, "surface": e.surface, "categories": e.categories,
             "excerpt": e.excerpt, "created_at": e.created_at} for e in rows]


# ------------------------------------------------------------------ notifications
class Broadcast(BaseModel):
    title: str = Field(max_length=200)
    body: str = Field(max_length=1000)
    user_id: str | None = None


@router.post("/notifications")
def push(body: Broadcast, admin: User = Depends(require_admin), db: Session = Depends(get_db)):
    if body.user_id:
        notify.notify_user(db, body.user_id, body.title, body.body)
    else:
        from app.models import Notification

        db.add(Notification(user_id=None, title=body.title, body=body.body))
    audit(db, admin, "notification.send", body.user_id, {"title": body.title})
    db.commit()
    return {"sent": True}


# ------------------------------------------------------------------ configuration
@router.get("/config")
def get_config(admin: User = Depends(require_admin), db: Session = Depends(get_db)):
    from app.services.billing import packages

    return {"providers": appconfig.providers(db), "available_providers": available(),
            "flags": appconfig.flags(db), "credit_costs": credits.costs(db),
            "credit_packages": packages(db),
            "provider_unit_costs_usd": appconfig.get_value(db, "provider_unit_costs_usd", {}),
            "ad_reward_credits": appconfig.get_value(db, "ad_reward_credits", 3),
            "privacy_policy_url": appconfig.get_value(db, "privacy_policy_url", ""),
            "terms_url": appconfig.get_value(db, "terms_url", "")}


ALLOWED_KEYS = {"providers", "flags", "credit_costs", "credit_packages",
                "provider_unit_costs_usd", "ad_reward_credits", "privacy_policy_url", "terms_url"}


@router.put("/config/{key}")
def set_config(key: str, value: Any = Body(...), admin: User = Depends(require_admin),
               db: Session = Depends(get_db)):
    if key not in ALLOWED_KEYS:
        raise HTTPException(status.HTTP_400_BAD_REQUEST, f"key must be one of {sorted(ALLOWED_KEYS)}")
    if key == "providers":
        avail = available()
        for kind, name in (value or {}).items():
            if name not in avail.get(kind, []):
                raise HTTPException(status.HTTP_400_BAD_REQUEST, f"unknown {kind} provider {name}")
    appconfig.set_value(db, key, value, admin.id)
    audit(db, admin, "config.set", key, {"value": value})
    db.commit()
    return {"key": key, "value": value}


@router.get("/audit-logs")
def audit_logs(limit: int = Query(100, le=500), admin: User = Depends(require_admin),
               db: Session = Depends(get_db)):
    rows = db.scalars(select(AuditLog).order_by(desc(AuditLog.created_at)).limit(limit)).all()
    return [{"id": a.id, "actor_id": a.actor_id, "action": a.action, "target": a.target,
             "details": a.details, "created_at": a.created_at} for a in rows]


@router.get("/storage")
def storage_usage(admin: User = Depends(require_admin), db: Session = Depends(get_db)):
    rows = db.execute(select(MediaAsset.kind, func.count(), func.sum(MediaAsset.size_bytes))
                      .where(MediaAsset.deleted_at.is_(None)).group_by(MediaAsset.kind)).all()
    return [{"kind": r[0], "files": r[1], "bytes": int(r[2] or 0)} for r in rows]
