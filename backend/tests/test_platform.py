"""Moderation, webhooks, admin, billing verification, AdMob SSV, provider adapters."""
from __future__ import annotations

import base64
import hashlib
import hmac
import json
from pathlib import Path

import httpx
import pytest

from app.providers import gemini, openai_provider
from app.providers.base import ProviderError, ProviderNotConfigured
from app.schemas import SCRIPT_JSON_SCHEMA, PurchaseVerifyRequest, Script
from app.services import billing
from tests.conftest import auth

H = auth("plat-user", "plat@example.com")
ADMIN = auth("plat-admin", "admin@example.com")


def test_prompt_moderation_blocks(client):
    r = client.post("/api/v1/scripts/generate", headers=H, json={
        "idea": "make a deepfake of a real person saying things", "duration_s": 15})
    assert r.status_code == 422 and r.json()["detail"]["error"] == "content_policy"
    events = client.get("/api/v1/admin/moderation-events", headers=ADMIN).json()
    assert len(events) == 1


def test_projects_are_private_by_default(client):
    other = auth("someone-else", "else@example.com")
    p = client.post("/api/v1/projects", headers=H, json={"title": "mine"}).json()
    assert p["is_public"] is False
    assert client.get(f"/api/v1/projects/{p['id']}", headers=other).status_code == 404


def test_project_management(client):
    ids = [client.post("/api/v1/projects", headers=H, json={"title": t}).json()["id"]
           for t in ("Alpha", "Beta")]
    client.patch(f"/api/v1/projects/{ids[0]}", headers=H, json={"is_favorite": True})
    favs = client.get("/api/v1/projects", params={"filter": "favourites"}, headers=H).json()
    assert [p["title"] for p in favs] == ["Alpha"]
    assert [p["title"] for p in client.get("/api/v1/projects", params={"q": "bet"},
                                           headers=H).json()] == ["Beta"]
    dup = client.post(f"/api/v1/projects/{ids[1]}/duplicate", headers=H).json()
    assert dup["title"] == "Beta (copy)"
    client.delete(f"/api/v1/projects/{ids[1]}", headers=H)
    deleted = client.get("/api/v1/projects", params={"filter": "deleted"}, headers=H).json()
    assert [p["id"] for p in deleted] == [ids[1]]
    client.post(f"/api/v1/projects/{ids[1]}/restore", headers=H)
    assert len(client.get("/api/v1/projects", headers=H).json()) == 3


def test_offline_sync_conflict(client):
    pid = client.post("/api/v1/projects", headers=H, json={"title": "s"}).json()["id"]
    newer = "2026-12-17T10:00:00Z"
    older = "2026-12-17T09:00:00Z"
    assert client.patch(f"/api/v1/projects/{pid}", headers=H,
                        json={"title": "new", "client_updated_at": newer}).status_code == 200
    r = client.patch(f"/api/v1/projects/{pid}", headers=H,
                     json={"title": "old", "client_updated_at": older})
    assert r.status_code == 409


def test_storyboard_editing(client):
    pid = client.post("/api/v1/projects", headers=H, json={"title": "sb"}).json()["id"]
    a = client.post(f"/api/v1/projects/{pid}/scenes", headers=H,
                    json={"data": {"description": "A"}, "duration_s": 4}).json()
    b = client.post(f"/api/v1/projects/{pid}/scenes", headers=H,
                    json={"data": {"description": "B"}, "duration_s": 4}).json()
    d = client.post(f"/api/v1/scenes/{a['id']}/duplicate", headers=H).json()
    order = client.post(f"/api/v1/projects/{pid}/scenes/reorder", headers=H,
                        json={"scene_ids": [b["id"], d["id"], a["id"]]}).json()
    assert [s["data"]["description"] for s in order] == ["B", "A", "A"]
    client.delete(f"/api/v1/scenes/{d['id']}", headers=H)
    scenes = client.get(f"/api/v1/projects/{pid}", headers=H).json()["scenes"]
    assert [s["index"] for s in scenes] == [0, 1]
    e = client.patch(f"/api/v1/scenes/{a['id']}", headers=H,
                     json={"data": {"camera_angle": "close_up"}, "duration_s": 6}).json()
    assert e["data"]["camera_angle"] == "close_up" and e["duration_s"] == 6


def test_script_validation_rejects_bad_structure():
    good = {"title": "t", "summary": "s", "hook": "h", "genre": "romance", "climax": "c",
            "ending": "e", "characters": [{"name": "A", "description": "", "personality": ""}],
            "scenes": [{"number": 1, "description": "d", "location": "l", "characters": ["A"],
                        "dialogue": [{"character": "A", "line": "hi"}], "duration_s": 5}]}
    assert Script.model_validate(good).total_duration == 5
    bad = json.loads(json.dumps(good))
    bad["scenes"][0]["dialogue"][0]["character"] = "Ghost"
    with pytest.raises(ValueError):
        Script.model_validate(bad)
    bad2 = json.loads(json.dumps(good))
    bad2["scenes"][0]["number"] = 3
    with pytest.raises(ValueError):
        Script.model_validate(bad2)


def test_webhook_signature_and_dedupe(client):
    body = json.dumps({"id": "evt_1", "task_id": "t1", "status": "SUCCEEDED"}).encode()
    sig = "sha256=" + hmac.new(b"whsec-test", body, hashlib.sha256).hexdigest()
    url = "/api/v1/webhooks/generic"
    assert client.post(url, content=body, headers={"X-Signature": "sha256=00"}).status_code == 401
    assert client.post(url, content=body, headers={"X-Signature": sig}).json()["status"] == "ok"
    assert client.post(url, content=body,
                       headers={"X-Signature": sig}).json()["status"] == "duplicate"


def test_admin_config_and_audit(client):
    r = client.put("/api/v1/admin/config/providers", headers=ADMIN, json={"video": "nonexistent"})
    assert r.status_code == 400
    r = client.put("/api/v1/admin/config/credit_costs", headers=ADMIN, json={"script": 7})
    assert r.status_code == 200
    est = client.get("/api/v1/credits/estimate", params={"operation": "script"},
                     headers=H).json()
    assert est["credits"] == 7
    logs = client.get("/api/v1/admin/audit-logs", headers=ADMIN).json()
    assert logs[0]["action"] == "config.set"
    assert client.put("/api/v1/admin/config/credit_costs", headers=H, json={}).status_code == 403


def test_admin_template_upload_without_app_release(client):
    r = client.post("/api/v1/admin/templates", headers=ADMIN, json={
        "slug": "market-day", "kind": "photo", "title": "Market day", "category": "comedy",
        "data": {"idea": "Two traders compete for the last customer"}})
    assert r.status_code == 201
    slugs = [t["slug"] for t in client.get("/api/v1/templates").json()]
    assert "market-day" in slugs
    tid = r.json()["id"]
    client.post(f"/api/v1/templates/{tid}/use", headers=H)
    trending = client.get("/api/v1/templates", params={"sort": "trending"}).json()
    assert trending[0]["slug"] == "market-day" and trending[0]["usage_count"] == 1


def test_app_config_reports_capabilities(client):
    cfg = client.get("/api/v1/config").json()
    assert cfg["generation_mode"] == "demo"
    assert cfg["capabilities"]["video"]["demo"] is True
    assert "9:16" in cfg["aspect_ratios"] and cfg["flags"]["ads_enabled"] is False


def test_play_purchase_verification(client, db):
    from app.models import User

    client.get("/api/v1/me", headers=H)
    u = db.query(User).filter_by(firebase_uid="plat-user").one()
    req = PurchaseVerifyRequest(product_id="credits_100", purchase_token="tok-1")
    tx = billing.verify_and_grant(db, u, req, lookup=lambda r: {"purchaseState": 0,
                                                                "obfuscatedExternalAccountId": u.id})
    db.commit()
    again = billing.verify_and_grant(db, u, req, lookup=lambda r: pytest.fail("no re-lookup"))
    assert tx.id == again.id and tx.amount == 100
    with pytest.raises(Exception):
        billing.verify_and_grant(db, u, PurchaseVerifyRequest(product_id="credits_100",
                                                              purchase_token="tok-2"),
                                 lookup=lambda r: {"purchaseState": 1})
    r = client.post("/api/v1/billing/verify", headers=H,
                    json={"product_id": "credits_100", "purchase_token": "x"})
    assert r.status_code == 503  # disabled until production credentials are configured


def test_admob_ssv_signature(db):
    from cryptography.hazmat.primitives import hashes, serialization
    from cryptography.hazmat.primitives.asymmetric import ec

    from app.models import User

    u = User(firebase_uid="ad-user", email="ad@x.com", credit_balance=0)
    db.add(u)
    db.commit()
    key = ec.generate_private_key(ec.SECP256R1())
    pem = key.public_key().public_bytes(serialization.Encoding.PEM,
                                        serialization.PublicFormat.SubjectPublicKeyInfo).decode()
    msg = (f"ad_network=5450213213286189855&ad_unit=1234&reward_amount=1&reward_item=credit"
           f"&timestamp=1700000000000&transaction_id=abc123&user_id={u.id}")
    sig = base64.urlsafe_b64encode(key.sign(msg.encode(), ec.ECDSA(hashes.SHA256()))) \
        .decode().rstrip("=")
    query = f"{msg}&signature={sig}&key_id=42"
    tx = billing.admob_ssv(db, query, keys={"42": pem})
    db.commit()
    assert tx.amount == 3
    assert billing.admob_ssv(db, query, keys={"42": pem}).id == tx.id  # replay grants nothing
    with pytest.raises(Exception):
        billing.admob_ssv(db, query.replace("reward_amount=1", "reward_amount=99"),
                          keys={"42": pem})


# ------------------------------------------------------------------ provider adapters
class _Mock:
    def __init__(self, handler):
        self.handler = handler
        self.requests: list[httpx.Request] = []

    def __call__(self, timeout=None):
        def h(req):
            self.requests.append(req)
            return self.handler(req)
        return httpx.Client(transport=httpx.MockTransport(h))


def _script_payload():
    return {"title": "T", "summary": "S", "hook": "H", "genre": "romance",
            "characters": [{"name": "A", "description": "d", "personality": "p",
                            "age_group": "adult", "relationships": ""}],
            "scenes": [{"number": 1, "description": "d", "location": "l", "characters": ["A"],
                        "dialogue": [{"character": "A", "line": "hi", "emotion": "calm"}],
                        "camera_angle": "close_up", "camera_movement": "static",
                        "lighting": "soft", "emotions": "", "actions": "", "duration_s": 5}],
            "plot_twists": [], "climax": "c", "ending": "e", "cliffhanger": None}


def test_openai_script_adapter_request_shape(monkeypatch):
    from app.config import get_settings

    monkeypatch.setattr(get_settings(), "openai_api_key", "sk-test")
    mock = _Mock(lambda r: httpx.Response(200, json={
        "choices": [{"message": {"content": json.dumps(_script_payload()), "refusal": None},
                     "finish_reason": "stop"}], "usage": {"total_tokens": 321}}))
    monkeypatch.setattr(openai_provider, "client", mock)
    data, usage = openai_provider.OpenAIScriptProvider().generate_script(
        "sys", "prompt", SCRIPT_JSON_SCHEMA)
    req = mock.requests[0]
    body = json.loads(req.content)
    assert req.url.path == "/v1/chat/completions"
    assert req.headers["authorization"] == "Bearer sk-test"
    assert body["response_format"]["type"] == "json_schema"
    assert body["response_format"]["json_schema"]["strict"] is True
    assert Script.model_validate(data).title == "T" and usage.units == 321


def test_openai_rate_limit_is_transient(monkeypatch):
    from app.config import get_settings

    monkeypatch.setattr(get_settings(), "openai_api_key", "sk-test")
    monkeypatch.setattr(openai_provider, "client",
                        _Mock(lambda r: httpx.Response(429, json={"error": "slow down"})))
    with pytest.raises(ProviderError) as e:
        openai_provider.OpenAIScriptProvider().generate_script("s", "p", {})
    assert e.value.transient


def test_missing_credentials_do_not_crash(monkeypatch):
    from app.config import get_settings

    monkeypatch.setattr(get_settings(), "openai_api_key", "")
    with pytest.raises(ProviderNotConfigured):
        openai_provider.OpenAIVoiceProvider().synthesize("hi", "alloy", Path("/tmp/x.mp3"))
    with pytest.raises(ProviderNotConfigured):
        gemini.VeoVideoProvider().generate_clip("p", 8, 720, 1280, Path("/tmp/x.mp4"))


def test_veo_adapter_long_running_flow(monkeypatch, tmp_path):
    from app.config import get_settings

    s = get_settings()
    monkeypatch.setattr(s, "gemini_api_key", "g-key")
    monkeypatch.setattr(s, "gemini_video_model", "veo-test-model")
    state = {"polls": 0}

    def handler(req: httpx.Request):
        assert req.headers["x-goog-api-key"] == "g-key"
        if req.method == "POST":
            body = json.loads(req.content)
            assert req.url.path.endswith("/models/veo-test-model:predictLongRunning")
            assert body["parameters"]["aspectRatio"] == "9:16"
            assert body["parameters"]["durationSeconds"] == "8"
            return httpx.Response(200, json={"name": "operations/op1"})
        if req.url.path.endswith("operations/op1"):
            state["polls"] += 1
            if state["polls"] < 2:
                return httpx.Response(200, json={"name": "operations/op1", "done": False})
            return httpx.Response(200, json={"done": True, "response": {
                "generateVideoResponse": {"generatedSamples": [
                    {"video": {"uri": "https://generativelanguage.googleapis.com/v1beta/files/v:download"}}]}}})
        return httpx.Response(200, content=b"\x00\x00\x00\x18ftypmp42fake")

    monkeypatch.setattr(gemini, "client", _Mock(handler))
    p = gemini.VeoVideoProvider()
    p.poll_interval_s = 0
    res = p.generate_clip("a scene", 7.5, 720, 1280, tmp_path / "v.mp4")
    assert res.meta["native_duration"] == 8 and state["polls"] == 2
    assert (tmp_path / "v.mp4").read_bytes().startswith(b"\x00\x00\x00\x18ftyp")


def test_production_mode_refuses_demo_providers(monkeypatch):
    from app.config import get_settings
    from app.providers.registry import get_provider

    monkeypatch.setattr(get_settings(), "generation_mode", "production")
    with pytest.raises(ProviderNotConfigured):
        get_provider(None, "video")
