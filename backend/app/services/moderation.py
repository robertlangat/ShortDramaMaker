"""Prompt and media moderation.

`keyword` is a conservative local baseline that always runs. `openai` additionally calls
OpenAI's moderation endpoint (POST /v1/moderations) when OPENAI_API_KEY is configured.
Media moderation of generated images/video frames goes through the same provider.
"""
from __future__ import annotations

import logging
import re
from dataclasses import dataclass, field

import httpx
from fastapi import HTTPException, status
from sqlalchemy.orm import Session

from app.config import get_settings
from app.models import ModerationEvent

log = logging.getLogger(__name__)

# Baseline blocked categories. Deliberately conservative: anything sexual involving minors,
# sexual content in general, and abusive impersonation of real people.
_PATTERNS: dict[str, list[str]] = {
    "minor_sexualization": [
        r"\b(child|kid|minor|underage|teen|schoolgirl|schoolboy)\b.*\b(sex|nude|naked|erotic|sexy)\b",
                            r"\b(sex|nude|naked|erotic|sexy)\b.*\b(child|kid|minor|underage|schoolgirl|schoolboy)\b"],
    "sexual_explicit": [r"\b(porn|pornographic|explicit sex|nude scene|naked body)\b"],
    "impersonation": [r"\b(deepfake|pretend to be (the )?(real )?(president|celebrity))\b",
                      r"\bmake (it|him|her) look like (a )?real\b"],
    "self_harm_instructions": [r"\bhow to (kill|hurt) (myself|yourself)\b"],
    "extremism": [r"\b(terrorist recruitment|join (isis|al[- ]qaeda))\b"],
}


@dataclass
class ModerationResult:
    flagged: bool
    categories: list[str] = field(default_factory=list)


def _keyword(text: str) -> ModerationResult:
    lower = text.lower()
    cats = [c for c, pats in _PATTERNS.items() if any(re.search(p, lower) for p in pats)]
    return ModerationResult(bool(cats), cats)


def _openai(text: str) -> ModerationResult:
    s = get_settings()
    r = httpx.post(f"{s.openai_base_url}/moderations",
                   headers={"Authorization": f"Bearer {s.openai_api_key}"},
                   json={"model": "omni-moderation-latest", "input": text}, timeout=20)
    r.raise_for_status()
    res = r.json()["results"][0]
    cats = [k for k, v in res.get("categories", {}).items() if v]
    return ModerationResult(bool(res.get("flagged")), cats)


def check_text(text: str) -> ModerationResult:
    result = _keyword(text)
    s = get_settings()
    if not result.flagged and s.moderation_provider == "openai" and s.openai_api_key:
        try:
            result = _openai(text)
        except httpx.HTTPError as exc:
            log.warning("openai moderation unavailable, keyword baseline used: %s", exc)
    return result


def enforce_prompt(db: Session, user_id: str | None, text: str, surface: str = "prompt") -> None:
    result = check_text(text)
    if result.flagged:
        db.add(ModerationEvent(user_id=user_id, surface=surface, flagged=True,
                               categories=result.categories, excerpt=text[:500]))
        db.commit()
        raise HTTPException(status.HTTP_422_UNPROCESSABLE_ENTITY,
                            {"error": "content_policy", "categories": result.categories})
