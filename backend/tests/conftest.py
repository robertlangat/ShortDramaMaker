from __future__ import annotations

import os
import shutil
import tempfile
from pathlib import Path

_tmp = Path(tempfile.mkdtemp(prefix="sdm_test_"))
os.environ.update({
    "APP_ENV": "test",
    "DATABASE_URL": os.environ.get("TEST_DATABASE_URL",
                                   "postgresql+psycopg://sdm:sdm@localhost:5432/sdm_test"),
    "REDIS_URL": os.environ.get("TEST_REDIS_URL", "redis://localhost:6379/15"),
    "CELERY_EAGER": "true",
    "CELERY_BROKER_URL": "memory://",
    "CELERY_RESULT_BACKEND": "cache+memory://",
    "AUTH_MODE": "dev",
    "GENERATION_MODE": "demo",
    "LOCAL_STORAGE_DIR": str(_tmp / "media"),
    "WORK_DIR": str(_tmp / "work"),
    "ADMIN_EMAILS": "admin@example.com",
    "MEDIA_SIGNING_SECRET": "test-secret",
    "WEBHOOK_SECRET_GENERIC": "whsec-test",
    "RATE_LIMIT_PER_MINUTE": "10000",
    "GENERATION_RATE_LIMIT_PER_MINUTE": "10000",
    "FREE_SIGNUP_CREDITS": "1000",
})

import pytest  # noqa: E402
from alembic.config import Config  # noqa: E402
from fastapi.testclient import TestClient  # noqa: E402
from sqlalchemy import text  # noqa: E402

from alembic import command  # noqa: E402
from app.db import Base, SessionLocal, get_engine  # noqa: E402

BACKEND = Path(__file__).resolve().parents[1]


@pytest.fixture(scope="session", autouse=True)
def _schema():
    engine = get_engine()
    with engine.begin() as c:
        c.execute(text("DROP SCHEMA public CASCADE; CREATE SCHEMA public;"))
    cfg = Config(str(BACKEND / "alembic.ini"))
    cfg.set_main_option("script_location", str(BACKEND / "alembic"))
    command.upgrade(cfg, "head")  # exercises the real migration
    yield
    shutil.rmtree(_tmp, ignore_errors=True)


@pytest.fixture(autouse=True)
def _clean():
    yield
    engine = get_engine()
    names = ", ".join(t.name for t in Base.metadata.sorted_tables)
    with engine.begin() as c:
        c.execute(text(f"TRUNCATE {names} CASCADE"))
    import redis

    redis.Redis.from_url(os.environ["REDIS_URL"]).flushdb()


@pytest.fixture()
def db():
    s = SessionLocal()
    yield s
    s.close()


@pytest.fixture(scope="session")
def client():
    from app.main import app

    with TestClient(app) as c:
        yield c


def auth(uid: str = "u1", email: str | None = "user@example.com") -> dict[str, str]:
    return {"Authorization": f"Bearer dev:{uid}:{email or 'guest'}"}


def wait_job(client, job: dict, headers: dict) -> dict:
    # Celery runs eagerly in tests, so the job is already settled; just re-read it.
    r = client.get(f"/api/v1/jobs/{job['id']}", headers=headers)
    assert r.status_code == 200, r.text
    return r.json()
