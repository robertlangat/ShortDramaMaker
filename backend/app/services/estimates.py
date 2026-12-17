"""Credit cost estimates shown to users before expensive jobs start."""
from __future__ import annotations

import math
from typing import Any

from sqlalchemy.orm import Session

from app.services.credits import costs


def estimate(db: Session, operation: str, *, duration_s: float = 30, scenes: int | None = None,
             dialogue_lines: int | None = None, lipsync: bool = False,
             audio_minutes: float = 0) -> dict[str, Any]:
    c = costs(db)
    n_scenes = scenes or max(2, round(duration_s / 7.5))
    lines = dialogue_lines if dialogue_lines is not None else n_scenes * 2
    b: dict[str, int] = {}
    if operation in ("script", "quick_generate", "sequel"):
        b["script"] = c["script"]
    if operation == "script_rewrite":
        b["script_rewrite"] = c["script_rewrite"]
    if operation in ("storyboard", "images", "quick_generate", "audio_to_video"):
        b["storyboard_images"] = c["storyboard_image"] * n_scenes
    if operation in ("videos", "quick_generate", "audio_to_video"):
        b["video"] = c["video_scene_per_second"] * math.ceil(duration_s)
    if operation in ("voices", "quick_generate"):
        b["voices"] = c["voice_line"] * lines
    if lipsync or operation == "lipsync":
        b["lipsync"] = c["lipsync_scene"] * n_scenes
    if operation in ("transcribe", "audio_to_video"):
        b["transcription"] = c["transcription_per_minute"] * max(1, math.ceil(audio_minutes))
    if operation in ("render", "quick_generate", "audio_to_video", "regenerate_scene"):
        b["render"] = c["render"]
    if operation == "regenerate_scene":
        b["scene"] = c["storyboard_image"] + c["video_scene_per_second"] * math.ceil(duration_s) \
            + c["voice_line"] * lines
    if operation == "character_image":
        b["character_image"] = c["character_image"]
    if operation == "voice":
        b["voice"] = c["voice_line"]
    return {"credits": sum(b.values()), "breakdown": b}
