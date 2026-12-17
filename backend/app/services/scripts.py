"""Script generation: prompt construction, provider call, strict validation, versioning."""
from __future__ import annotations

import json
from typing import Any

from pydantic import ValidationError
from sqlalchemy import func, select
from sqlalchemy.orm import Session

from app.models import Character, Project, ScriptVersion
from app.providers.base import ProviderError
from app.providers.registry import get_provider
from app.schemas import CAMERA_SHOTS, SCRIPT_JSON_SCHEMA, Script

SYSTEM_PROMPT = (
    "You are a professional short-drama screenwriter for vertical social video. "
    "Write original, emotionally engaging stories with a strong opening hook in the first "
    "3 seconds, clear character goals, and natural dialogue. Keep content suitable for a "
    "general audience: no sexual content, no graphic violence, nothing involving real, "
    "identifiable people. Each scene's duration_s must be realistic for its dialogue, and the "
    "scene durations must add up to the requested total. Use only these camera_angle values: "
    + ", ".join(CAMERA_SHOTS) + ". Respond only with JSON matching the schema."
)

OPERATION_HINTS = {
    "rewrite_dialogue": "Rewrite the dialogue to sound more natural and emotional.",
    "change_ending": "Write a different, satisfying ending; update climax and ending scenes.",
    "add_humour": "Add tasteful humour while keeping the plot intact.",
    "add_suspense": "Increase suspense and tension; end scenes on small hooks.",
    "translate": "Translate all dialogue and descriptions to the target language.",
    "shorten": "Shorten the script to fewer, tighter scenes.",
    "expand": "Expand the script with additional scenes that deepen the story.",
    "regenerate_scene": "Rewrite only the specified scene; keep all other scenes identical.",
    "custom": "Apply the user's instructions.",
    "continue": "Write the NEXT episode continuing this story.",
}


class ScriptInvalid(ProviderError):
    pass


def validate_script(raw: dict[str, Any]) -> Script:
    try:
        return Script.model_validate(raw)
    except ValidationError as exc:
        raise ScriptInvalid(f"script failed validation: {exc.errors()[:3]}", transient=True) \
            from exc


def _rescale(script: Script, target: float) -> Script:
    total = script.total_duration
    if total <= 0 or abs(total - target) < 0.5:
        return script
    factor = target / total
    for sc in script.scenes:
        sc.duration_s = round(max(1.0, sc.duration_s * factor), 2)
    drift = target - script.total_duration
    script.scenes[-1].duration_s = round(max(1.0, script.scenes[-1].duration_s + drift), 2)
    return script


def generate(db: Session, context: dict[str, Any], attempts: int = 2) -> tuple[Script, str]:
    provider = get_provider(db, "script")
    prompt = (
        f"Write a {context.get('duration_s', 30)}-second {context.get('genre')} short drama in "
        f"the '{context.get('style')}' visual style, language '{context.get('language', 'en')}'.\n"
        f"Idea: {context.get('idea', '')}\n"
        + (f"Operation: {OPERATION_HINTS.get(context['operation'], '')}\n"
           if context.get("operation") else "")
        + (f"User instructions: {context['instructions']}\n" if context.get("instructions") else "")
        + "CONTEXT_JSON:" + json.dumps(context, default=str)
    )
    last_exc: Exception | None = None
    for _ in range(attempts):
        raw, _usage = provider.generate_script(SYSTEM_PROMPT, prompt, SCRIPT_JSON_SCHEMA)
        try:
            script = validate_script(raw)
            return _rescale(script, float(context.get("duration_s", script.total_duration))), \
                provider.name
        except ScriptInvalid as exc:
            last_exc = exc
            prompt += f"\nYour previous answer was invalid: {exc}. Fix it."
    assert last_exc is not None
    raise last_exc


def save_version(db: Session, project: Project, script: Script, note: str | None,
                 provider: str | None) -> ScriptVersion:
    current = db.scalar(select(func.max(ScriptVersion.version))
                        .where(ScriptVersion.project_id == project.id)) or 0
    v = ScriptVersion(project_id=project.id, version=current + 1,
                      content=script.model_dump(mode="json"), note=note, provider=provider)
    db.add(v)
    project.current_script_version = v.version
    if project.title in (None, "", "Untitled drama"):
        project.title = script.title[:300]
    db.flush()
    return v


def current_script(db: Session, project: Project) -> dict[str, Any] | None:
    if project.current_script_version is None:
        return None
    v = db.scalar(select(ScriptVersion).where(ScriptVersion.project_id == project.id,
                                              ScriptVersion.version ==
                                              project.current_script_version))
    return v.content if v else None


def character_names(db: Session, ids: list[str], owner_id: str) -> list[str]:
    if not ids:
        return []
    rows = db.scalars(select(Character).where(Character.id.in_(ids),
                                              Character.owner_id == owner_id)).all()
    return [c.name for c in rows]
