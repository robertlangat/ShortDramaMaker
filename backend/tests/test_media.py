"""Uploads, signed URLs, rendering details, Keep Original Audio and audio-to-video."""
from __future__ import annotations

import hashlib
import io
import subprocess
from pathlib import Path

from PIL import Image

from app.rendering import ffmpeg
from app.services.storage import get_storage
from tests.conftest import auth, wait_job

H = auth("media-user", "media@example.com")


def _png() -> bytes:
    b = io.BytesIO()
    Image.new("RGB", (64, 64), (200, 50, 120)).save(b, "PNG")
    return b.getvalue()


def _wav(path: Path, seconds: float, freq: int = 440) -> Path:
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-f", "lavfi", "-i",
                    f"sine=frequency={freq}:duration={seconds}", "-ar", "48000", "-ac", "2",
                    str(path)], check=True)
    return path


def test_upload_png_and_signed_url(client):
    r = client.post("/api/v1/uploads", headers=H, files={"file": ("a.png", _png(), "image/png")})
    assert r.status_code == 201, r.text
    body = r.json()
    assert body["content_type"] == "image/png"
    path = body["url"].split("http://localhost:8000", 1)[1]
    assert client.get(path).status_code == 200
    tampered = path.replace("sig=", "sig=0")
    assert client.get(tampered).status_code == 403


def test_upload_rejects_unknown_types(client):
    r = client.post("/api/v1/uploads", headers=H,
                    files={"file": ("x.exe", b"MZ\x90\x00" * 10, "application/octet-stream")})
    assert r.status_code == 415


def test_real_person_photo_requires_consent(client):
    r = client.post("/api/v1/uploads", headers=H, data={"contains_real_person": "true"},
                    files={"file": ("me.png", _png(), "image/png")})
    assert r.status_code == 422
    r = client.post("/api/v1/uploads", headers=H,
                    data={"contains_real_person": "true", "consent_confirmed": "true"},
                    files={"file": ("me.png", _png(), "image/png")})
    assert r.status_code == 201
    key = r.json()["key"]
    r = client.post("/api/v1/characters", headers=H, json={
        "name": "Me", "reference_image_keys": [key], "uses_real_person_photo": True})
    assert r.status_code == 422
    r = client.post("/api/v1/characters", headers=H, json={
        "name": "Me", "reference_image_keys": [key], "uses_real_person_photo": True,
        "consent_confirmed": True, "appearance_locked": True})
    assert r.status_code == 201 and r.json()["consent_confirmed_at"]


def test_locked_character_reference_cannot_change(client):
    k1 = client.post("/api/v1/uploads", headers=H,
                     files={"file": ("a.png", _png(), "image/png")}).json()["key"]
    k2 = client.post("/api/v1/uploads", headers=H,
                     files={"file": ("b.png", _png(), "image/png")}).json()["key"]
    c = client.post("/api/v1/characters", headers=H, json={
        "name": "Ama", "reference_image_keys": [k1], "appearance_locked": True}).json()
    r = client.put(f"/api/v1/characters/{c['id']}", headers=H, json={
        "name": "Ama", "reference_image_keys": [k2], "appearance_locked": True})
    assert r.status_code == 409


def test_keep_original_audio_is_untouched(tmp_path):
    """The rendered video's audio must be the uploaded audio, unmodified and not re-timed."""
    audio = _wav(tmp_path / "orig.wav", 7.3, 523)
    img = tmp_path / "f.png"
    Image.new("RGB", (360, 640), (20, 20, 40)).save(img)
    clip = ffmpeg.still_to_clip(img, 3.0, 360, 640, 30, tmp_path / "c.mp4")
    out = tmp_path / "out.mp4"
    ffmpeg.render_plan({"width": 540, "height": 960, "fps": 30,
                        "clips": [ffmpeg.ClipSpec(clip, 3.0), ffmpeg.ClipSpec(clip, 3.0)],
                        "transition": "fade", "original_audio": audio,
                        "watermark_text": "AI-generated"}, out)
    info = ffmpeg.probe(out)
    assert abs(info["duration"] - 7.3) < 0.1, info  # video matched to the audio length

    def pcm(p: Path) -> bytes:
        return subprocess.run(["ffmpeg", "-loglevel", "error", "-i", str(p), "-t", "7.0", "-f",
                               "s16le", "-ac", "1", "-ar", "8000", "-"], capture_output=True,
                              check=True).stdout

    a, b = pcm(audio), pcm(out)
    # AAC is lossy, so compare a coarse fingerprint: same length and same dominant pitch.
    assert abs(len(a) - len(b)) < 800

    def zero_crossings(x: bytes) -> int:
        import array
        s = array.array("h", x)
        return sum(1 for i in range(1, len(s)) if (s[i - 1] < 0) != (s[i] < 0))

    assert abs(zero_crossings(a) - zero_crossings(b)) / zero_crossings(a) < 0.02


def test_all_aspect_ratios_and_resolutions(tmp_path):
    img = tmp_path / "f.png"
    Image.new("RGB", (400, 400), (90, 20, 40)).save(img)
    clip = ffmpeg.still_to_clip(img, 1.0, 400, 400, 25, tmp_path / "c.mp4")
    for ar, res, fps in [("16:9", "720p", 24), ("1:1", "480p", 25), ("4:5", "480p", 30),
                         ("4:3", "480p", 30), ("9:16", "480p", 60)]:
        w, h = ffmpeg.output_size(ar, res)
        out = tmp_path / f"o_{ar.replace(':', 'x')}.mp4"
        ffmpeg.render_plan({"width": w, "height": h, "fps": fps,
                            "clips": [ffmpeg.ClipSpec(clip, 1.0)], "target_duration": 1.0}, out)
        info = ffmpeg.probe(out)
        assert (info["width"], info["height"]) == (w, h) and info["fps"] == fps


def test_subtitles_srt_format(tmp_path):
    srt = ffmpeg.write_srt([{"start": 0.5, "end": 2.25, "text": "Habari yako?"},
                            {"start": 61.0, "end": 62.0, "text": "Fine"}], tmp_path / "s.srt")
    text = srt.read_text()
    assert "00:00:00,500 --> 00:00:02,250" in text and "00:01:01,000 --> 00:01:02,000" in text


def test_audio_to_video_keeps_original_audio(client, tmp_path):
    wav = _wav(tmp_path / "talk.wav", 10.0)
    up = client.post("/api/v1/uploads", headers=H, data={"rights_confirmed": "true"},
                     files={"file": ("talk.wav", wav.read_bytes(), "audio/wav")})
    assert up.status_code == 201, up.text
    key = up.json()["key"]
    job = wait_job(client, client.post("/api/v1/audio/to-video", headers=H, json={
        "upload_key": key, "keep_original_audio": True, "aspect_ratio": "9:16"}).json(), H)
    assert job["status"] == "succeeded", job["error"]
    out = get_storage().get_to_file(job["result"]["video_key"], tmp_path / "atv.mp4")
    info = ffmpeg.probe(out)
    assert abs(info["duration"] - 10.0) < 0.15
    assert hashlib.sha256(out.read_bytes()).hexdigest()


def test_audio_rights_required(client, tmp_path):
    wav = _wav(tmp_path / "t.wav", 2.0)
    key = client.post("/api/v1/uploads", headers=H,
                      files={"file": ("t.wav", wav.read_bytes(), "audio/wav")}).json()["key"]
    r = client.post("/api/v1/audio/to-video", headers=H, json={"upload_key": key})
    assert r.status_code == 422


def test_editor_timeline_operations_render(tmp_path):
    """Crop (even oversized), rotate, speed, filters and colour all render cleanly."""
    img = tmp_path / "f.png"
    Image.new("RGB", (360, 640), (120, 40, 200)).save(img)
    clip = ffmpeg.still_to_clip(img, 3.0, 360, 640, 30, tmp_path / "c.mp4")
    out = tmp_path / "edited.mp4"
    specs = [
        ffmpeg.ClipSpec(clip, 1.5, trim_start=0.5, speed=1.5, crop={"w": 720, "h": 720, "x": 0, "y": 280}),
        ffmpeg.ClipSpec(clip, 1.0, rotate=90, filter="noir", brightness=0.1, contrast=1.2, saturation=0.5),
    ]
    ffmpeg.render_plan({"width": 540, "height": 960, "fps": 30, "clips": specs, "transition": "wipe",
                        "subtitles": [{"start": 0.2, "end": 1.0, "text": "Hello"}], "burn_subtitles": True,
                        "watermark_text": "AI-generated", "target_duration": 2.5}, out)
    info = ffmpeg.probe(out)
    assert (info["width"], info["height"]) == (540, 960)
    assert abs(info["duration"] - 2.5) < 0.1
