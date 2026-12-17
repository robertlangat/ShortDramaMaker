from __future__ import annotations

import threading

import pytest
from sqlalchemy import select

from app.db import SessionLocal
from app.models import CreditTransaction, User
from app.services import credits
from tests.conftest import auth


def test_missing_and_bad_tokens(client):
    assert client.get("/api/v1/me").status_code == 401
    assert client.get("/api/v1/me", headers={"Authorization": "Bearer nope"}).status_code == 401


def test_signup_grants_credits_once(client):
    h = auth("a1", "a1@example.com")
    assert client.get("/api/v1/me", headers=h).json()["credit_balance"] == 1000
    assert client.get("/api/v1/me", headers=h).json()["credit_balance"] == 1000


def test_guest_mode_limits(client):
    g = auth("guest1", None)
    me = client.get("/api/v1/me", headers=g).json()
    assert me["is_guest"] and me["credit_balance"] == 20
    r = client.post("/api/v1/scripts/generate", headers=g,
                    json={"idea": "A long tale of two friends", "duration_s": 120})
    assert r.status_code == 403
    assert client.post("/api/v1/me/daily-reward", headers=g).status_code == 403
    # guests can browse templates and create local drafts
    assert client.get("/api/v1/templates").status_code == 200
    assert client.post("/api/v1/projects", headers=g, json={"title": "draft"}).status_code == 201


def test_admin_role_is_server_side(client):
    user = auth("plain", "plain@example.com")
    admin = auth("boss", "admin@example.com")
    assert client.get("/api/v1/admin/stats", headers=user).status_code == 403
    r = client.get("/api/v1/admin/stats", headers=admin)
    assert r.status_code == 200 and "total_users" in r.json()


def test_daily_reward_once(client):
    h = auth("d1", "d1@example.com")
    assert client.post("/api/v1/me/daily-reward", headers=h).status_code == 200
    assert client.post("/api/v1/me/daily-reward", headers=h).status_code == 409


def _user(db, uid="c1"):
    u = User(firebase_uid=uid, email=f"{uid}@x.com", credit_balance=0)
    db.add(u)
    db.commit()
    credits.grant(db, u, 10, "signup", f"signup:{u.id}")
    db.commit()
    return u


def test_spend_refund_are_idempotent(db):
    u = _user(db)
    credits.spend(db, u, 4, "job:1")
    credits.spend(db, u, 4, "job:1")  # retried request: no double charge
    credits.refund(db, u, 4, "refund:1")
    credits.refund(db, u, 4, "refund:1")  # no double refund
    db.commit()
    db.refresh(u)
    assert u.credit_balance == 10
    assert db.scalar(select(CreditTransaction).where(
        CreditTransaction.idempotency_key == "job:1")).amount == -4


def test_insufficient_credits(db):
    u = _user(db)
    with pytest.raises(credits.InsufficientCredits):
        credits.spend(db, u, 11, "job:big")


def test_concurrent_spends_cannot_overdraw(db):
    u = _user(db)
    uid = u.id
    ok, failed = [], []

    def worker(i: int):
        s = SessionLocal()
        try:
            usr = s.get(User, uid)
            credits.spend(s, usr, 3, f"job:c{i}")
            s.commit()
            ok.append(i)
        except credits.InsufficientCredits:
            s.rollback()
            failed.append(i)
        finally:
            s.close()

    threads = [threading.Thread(target=worker, args=(i,)) for i in range(8)]
    for t in threads:
        t.start()
    for t in threads:
        t.join()
    db.expire_all()
    assert len(ok) == 3 and len(failed) == 5
    assert db.get(User, uid).credit_balance == 1


def test_account_deletion(client, db):
    h = auth("del1", "del1@example.com")
    pid = client.post("/api/v1/projects", headers=h, json={"title": "x"}).json()["id"]
    assert client.delete("/api/v1/me", headers=h).status_code == 204
    u = db.scalar(select(User).where(User.firebase_uid == "deleted:" + db.scalar(
        select(User.id).where(User.firebase_uid.like("deleted:%")))))
    assert u is not None and u.email is None and u.deleted_at is not None
    from app.models import Project

    assert db.get(Project, pid) is None
