"""Job lifecycle: idempotency, failure refunds, transient retries, cancellation, recovery."""
from __future__ import annotations

from app.models import Job, User
from app.providers import dev
from app.providers.base import ProviderError
from app.services import jobs
from app.tasks import worker
from tests.conftest import auth, wait_job

H = auth("jobs-user", "jobs@example.com")


def _script_job(client, **extra):
    body = {"idea": "Two rivals share a taxi in the rain", "duration_s": 15, **extra}
    return client.post("/api/v1/scripts/generate", headers=H, json=body)


def test_idempotency_key_prevents_duplicates(client):
    hdr = {**H, "Idempotency-Key": "same-request-123"}
    body = {"idea": "Two rivals share a taxi in the rain", "duration_s": 15}
    a = client.post("/api/v1/scripts/generate", headers=hdr, json=body).json()
    before = client.get("/api/v1/me", headers=H).json()["credit_balance"]
    b = client.post("/api/v1/scripts/generate", headers=hdr, json=body).json()
    assert a["id"] == b["id"]
    assert client.get("/api/v1/me", headers=H).json()["credit_balance"] == before


def test_provider_failure_refunds_credits(client, monkeypatch):
    def boom(self, *a, **k):
        raise ProviderError("upstream rejected the request", transient=False)

    monkeypatch.setattr(dev.DevScriptProvider, "generate_script", boom)
    start = client.get("/api/v1/me", headers=H).json()["credit_balance"]
    job = wait_job(client, _script_job(client).json(), H)
    assert job["status"] == "failed" and job["credits_refunded"]
    assert "upstream rejected" in job["error"]
    assert client.get("/api/v1/me", headers=H).json()["credit_balance"] == start
    kinds = [t["kind"] for t in client.get("/api/v1/credits/transactions", headers=H).json()]
    assert kinds[:2] == ["refund", "generation"]


def test_transient_errors_are_retried(client, monkeypatch):
    calls = {"n": 0}
    real = dev.DevScriptProvider.generate_script
    monkeypatch.setattr("app.services.production.time.sleep", lambda s: None)

    def flaky(self, *a, **k):
        calls["n"] += 1
        if calls["n"] == 1:
            raise ProviderError("503 from provider", transient=True)
        return real(self, *a, **k)

    monkeypatch.setattr(dev.DevScriptProvider, "generate_script", flaky)
    # script generation goes through scripts.generate -> wrap via with_retry in worker? it
    # retries at the validation layer; exercise with_retry directly as well:
    from app.services.production import with_retry

    calls["n"] = 0
    assert with_retry(lambda: flaky(dev.DevScriptProvider(), "s", "p", {}))[0]["title"]
    assert calls["n"] == 2


def test_invalid_script_output_is_rejected(client, monkeypatch):
    def bad(self, *a, **k):
        from app.providers.base import Usage
        return {"title": "x", "scenes": []}, Usage()

    monkeypatch.setattr(dev.DevScriptProvider, "generate_script", bad)
    job = wait_job(client, _script_job(client).json(), H)
    assert job["status"] == "failed" and "validation" in job["error"]
    assert job["credits_refunded"]


def test_cancel_queued_job_refunds(client, db, monkeypatch):
    monkeypatch.setattr(jobs, "enqueue", lambda job: None)  # keep it queued
    job = _script_job(client).json()
    assert job["status"] == "queued"
    r = client.post(f"/api/v1/jobs/{job['id']}/cancel", headers=H).json()
    assert r["status"] == "cancelled" and r["credits_refunded"]
    assert client.post(f"/api/v1/jobs/{job['id']}/cancel", headers=H).status_code == 409


def test_cancel_running_job_stops_at_next_stage(client, db, monkeypatch):
    monkeypatch.setattr(jobs, "enqueue", lambda job: None)
    job = _script_job(client).json()
    j = db.get(Job, job["id"])
    j.cancel_requested = True
    j.status = "running"
    db.commit()
    worker.execute(j.id)
    db.expire_all()
    assert db.get(Job, j.id).status == "cancelled"


def test_recovery_requeues_stale_job_and_skips_done_stages(client, db, monkeypatch):
    from datetime import timedelta

    from app.models import utcnow

    monkeypatch.setattr(jobs, "enqueue", lambda job: None)
    job = _script_job(client).json()
    j = db.get(Job, job["id"])
    j.status = "running"  # simulate a worker that died mid-job
    db.commit()
    db.execute(Job.__table__.update().where(Job.id == j.id)
               .values(updated_at=utcnow() - timedelta(hours=1)))
    db.commit()
    assert worker.recover_stale_jobs() == 1  # eager celery runs the job inline
    db.expire_all()
    j = db.get(Job, job["id"])
    assert j.status == "succeeded" and j.attempts == 1


def test_jobs_continue_without_client_and_notify(client, db):
    from app.models import Notification

    job = wait_job(client, client.post("/api/v1/videos/quick-generate", headers=H, json={
        "idea": "A chef and a food critic swap places for a day", "duration_s": 15,
        "genre": "comedy"}).json(), H)
    assert job["status"] == "succeeded", job["error"]
    assert [s["status"] for s in job["stages"]] == ["done"] * 8
    assert job["progress"] == 1.0
    uid = db.query(User).filter_by(firebase_uid="jobs-user").one().id
    assert db.query(Notification).filter_by(user_id=uid).count() == 1
    assert job["result"]["video_url"].startswith("http")


def test_photo_to_drama_uses_uploaded_characters(client):
    import io

    from PIL import Image

    buf = io.BytesIO()
    Image.new("RGB", (64, 64), (10, 120, 200)).save(buf, "PNG")
    up = client.post("/api/v1/uploads", headers=H,
                     data={"contains_real_person": "true", "consent_confirmed": "true"},
                     files={"file": ("me.png", buf.getvalue(), "image/png")}).json()
    ids = []
    for name in ("Wanjiru", "Otieno"):
        c = client.post("/api/v1/characters", headers=H, json={
            "name": name, "reference_image_keys": [up["key"]], "uses_real_person_photo": True,
            "consent_confirmed": True, "appearance_locked": True, "voice_id": "female_warm"}).json()
        ids.append(c["id"])
    job = wait_job(client, client.post("/api/v1/videos/quick-generate", headers=H, json={
        "idea": "A birthday surprise goes hilariously wrong", "duration_s": 15,
        "genre": "comedy", "character_ids": ids}).json(), H)
    assert job["status"] == "succeeded", job["error"]
    project = client.get(f"/api/v1/projects/{job['project_id']}", headers=H).json()
    assert set(project["character_ids"]) == set(ids)
    assert {c["name"] for c in project["script"]["characters"]} == {"Wanjiru", "Otieno"}
    cast = client.get("/api/v1/characters", params={"project_id": project["id"]}, headers=H).json()
    assert all(c["reference_image_keys"][0] == up["key"] for c in cast)  # locked refs untouched


def test_project_voices_endpoint(client):
    job = wait_job(client, client.post("/api/v1/scripts/generate", headers=H, json={
        "idea": "Two neighbours argue over a mango tree", "duration_s": 15}).json(), H)
    pid = job["project_id"]
    wait_job(client, client.post("/api/v1/storyboards/generate", headers=H,
                                 json={"project_id": pid, "generate_images": False}).json(), H)
    job = wait_job(client, client.post("/api/v1/voices/project", headers=H,
                                       json={"project_id": pid}).json(), H)
    assert job["status"] == "succeeded", job["error"]
    scenes = client.get(f"/api/v1/projects/{pid}", headers=H).json()["scenes"]
    assert all(s["audio_key"] for s in scenes)
    assert all(s["data"]["line_timings"] for s in scenes)
