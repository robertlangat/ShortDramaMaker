"""The complete user journey from the specification, run end-to-end against the real API,
Postgres, Redis, the Celery task code and FFmpeg, using the clearly-labelled demo providers.
Exported files are validated with ffprobe."""
from __future__ import annotations

import subprocess
from pathlib import Path

from app.rendering import ffmpeg
from app.services.storage import get_storage
from tests.conftest import auth, wait_job

H = auth("journey-user", "creator@example.com")


def _probe_key(key: str, tmp: Path) -> dict:
    p = get_storage().get_to_file(key, tmp / Path(key).name)
    return ffmpeg.probe(p)


def test_full_user_journey(client, tmp_path):
    # 1. Register a new user (first authenticated call provisions the account + credits)
    me = client.get("/api/v1/me", headers=H).json()
    assert me["credit_balance"] == 1000 and not me["is_guest"]

    # 2-3. Enter a story idea and generate a script
    idea = ("A wealthy businessman pretends to be a poor security guard to discover whether "
            "his girlfriend truly loves him.")
    est = client.get("/api/v1/credits/estimate",
                     params={"operation": "script", "duration_s": 30}, headers=H).json()
    assert est["credits"] > 0 and est["sufficient"]
    job = client.post("/api/v1/scripts/generate", headers=H, json={
        "idea": idea, "genre": "romance", "style": "cinematic_realistic", "duration_s": 30,
    }).json()
    job = wait_job(client, job, H)
    assert job["status"] == "succeeded", job["error"]
    assert job["demo"] is True  # demo provider output is always flagged
    pid = job["project_id"]
    project = client.get(f"/api/v1/projects/{pid}", headers=H).json()
    script = project["script"]
    assert script and len(script["scenes"]) == 4
    assert abs(sum(s["duration_s"] for s in script["scenes"]) - 30) < 0.05

    # 4. Generate two characters (from the script) + 5. a four-scene storyboard
    job = wait_job(client, client.post("/api/v1/storyboards/generate", headers=H,
                                       json={"project_id": pid}).json(), H)
    assert job["status"] == "succeeded", job["error"]
    chars = client.get("/api/v1/characters", params={"project_id": pid}, headers=H).json()
    assert len(chars) == 2 and all(c["reference_image_keys"] for c in chars)
    char_refs = {c["id"]: c["reference_image_keys"][0] for c in chars}
    project = client.get(f"/api/v1/projects/{pid}", headers=H).json()
    assert len(project["scenes"]) == 4 and all(s["image_key"] for s in project["scenes"])

    # 6. Generate video clips
    job = wait_job(client, client.post("/api/v1/videos/generate", headers=H,
                                       json={"project_id": pid}).json(), H)
    assert job["status"] == "succeeded", job["error"]
    # 7. Generate dialogue
    job = wait_job(client, client.post("/api/v1/voices/generate", headers=H, json={
        "text": "test line", "voice_id": "female_warm"}).json(), H)
    assert job["status"] == "succeeded"
    from app.db import SessionLocal
    from app.models import Project
    from app.services import production as prod

    db = SessionLocal()
    p = db.get(Project, pid)
    wd = tmp_path / "voices"
    wd.mkdir()
    prod.generate_voices(db, None, p, wd)  # all scenes' dialogue, per-character voices
    # 8. Synchronize audio (lip-sync step; demo provider muxes audio)
    prod.lipsync_scenes(db, None, p, wd)
    db.refresh(p)
    assert all(s.audio_key and s.lipsync_key for s in p.scenes)
    db.close()

    # 9-10. Render a 30-second video and export at 1080x1920
    job = wait_job(client, client.post("/api/v1/videos/render", headers=H, json={
        "project_id": pid, "export": {"aspect_ratio": "9:16", "resolution": "1080p",
                                      "fps": 30}}).json(), H)
    assert job["status"] == "succeeded", job["error"]
    info = _probe_key(job["result"]["video_key"], tmp_path)
    assert (info["width"], info["height"]) == (1080, 1920)
    assert info["video_codec"] == "h264" and info["audio_codec"] == "aac"
    assert info["fps"] == 30 and info["pix_fmt"] == "yuv420p"
    assert abs(info["duration"] - 30.0) < 0.25, info["duration"]
    assert job["result"]["upscaled"] is True  # generated at 720p, exported at 1080p
    srt = get_storage().get_to_file(job["result"]["srt_key"], tmp_path / "v1.srt").read_text()
    assert "-->" in srt
    v1_project = client.get(f"/api/v1/projects/{pid}", headers=H).json()
    v1_clips = {s["id"]: s["video_key"] for s in v1_project["scenes"]}

    # 11. Regenerate one scene (changing its dialogue + background)
    target = v1_project["scenes"][1]
    job = wait_job(client, client.post("/api/v1/videos/regenerate-scene", headers=H, json={
        "project_id": pid, "scene_id": target["id"],
        "changes": {"location": "Rainy bus stop at night",
                    "dialogue": [{"character": target["data"]["dialogue"][0]["character"],
                                  "line": "I was never poor. I was afraid.",
                                  "emotion": "vulnerable"}]}}).json(), H)
    assert job["status"] == "succeeded", job["error"]
    v2_project = client.get(f"/api/v1/projects/{pid}", headers=H).json()
    for s in v2_project["scenes"]:
        if s["id"] == target["id"]:
            assert s["video_key"] != v1_clips[s["id"]]
        else:
            assert s["video_key"] == v1_clips[s["id"]], "unaffected clips must be preserved"

    # 12. Export the updated video
    info2 = _probe_key(job["result"]["video_key"], tmp_path)
    assert (info2["width"], info2["height"]) == (1080, 1920)
    assert v2_project["current_version"] == 2
    versions = client.get(f"/api/v1/projects/{pid}/versions", headers=H).json()
    assert [v["version"] for v in versions] == [2, 1]

    # 13. Generate episode two
    job = wait_job(client, client.post("/api/v1/videos/sequel", headers=H, json={
        "project_id": pid, "mode": "next_episode", "auto_generate_video": True}).json(), H)
    assert job["status"] == "succeeded", job["error"]
    ep2_id = job["result"]["project_id"]
    ep2 = client.get(f"/api/v1/projects/{ep2_id}", headers=H).json()
    ep1 = client.get(f"/api/v1/projects/{pid}", headers=H).json()
    assert ep1["episode_number"] == 1
    assert ep2["episode_number"] == 2 and ep2["series_id"] == ep1["series_id"] is not None

    # 14. Character references and story continuity
    ep2_chars = client.get("/api/v1/characters", params={"project_id": ep2_id},
                           headers=H).json()
    assert {c["id"]: c["reference_image_keys"][0] for c in ep2_chars} == char_refs
    series = client.get(f"/api/v1/series/{ep2['series_id']}", headers=H).json()
    eps = series["story_bible"]["episodes"]
    assert [e["episode"] for e in eps] == [1, 2]
    assert {c["name"] for c in series["story_bible"]["characters"]} == {c["name"] for c in chars}
    info3 = _probe_key(job["result"]["video_key"], tmp_path)
    assert info3["height"] == 1920

    # credits: every job was charged once and nothing was refunded
    txs = client.get("/api/v1/credits/transactions", headers=H).json()
    assert all(t["kind"] in ("signup", "generation") for t in txs)
    assert client.get("/api/v1/me", headers=H).json()["credit_balance"] == txs[0]["balance_after"]


def test_ffprobe_binary_available():
    assert subprocess.run(["ffprobe", "-version"], capture_output=True).returncode == 0
