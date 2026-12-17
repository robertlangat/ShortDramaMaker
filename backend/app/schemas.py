"""Pydantic request/response models, including the validated script JSON structure."""
from __future__ import annotations

from datetime import datetime
from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator

GENRES = [
    "romance", "comedy", "action", "thriller", "horror", "family_drama",
    "african_village", "workplace_comedy", "relationship_drama", "crime_mystery",
    "inspirational", "religious", "fantasy", "science_fiction", "educational", "childrens",
]
STYLES = [
    "cinematic_realistic", "photorealistic_drama", "cartoon_3d", "cartoon_2d", "anime_inspired",
    "african_cartoon", "clay", "comic_book", "watercolour", "stop_motion", "fantasy_cinematic",
    "documentary", "romantic_cinematic", "comedy_animation", "black_and_white", "childrens_animation",
]
CAMERA_SHOTS = [
    "close_up", "wide_shot", "medium_shot", "over_the_shoulder", "tracking_shot",
    "zoom_in", "zoom_out", "slow_motion", "aerial_shot", "cinematic_pan",
]
ASPECT_RATIOS = {"9:16": (1080, 1920), "16:9": (1920, 1080), "1:1": (1080, 1080),
                 "4:5": (1080, 1350), "4:3": (1440, 1080)}
DURATIONS = [15, 20, 30, 45, 60, 120, 180, 300]
LANGUAGES = ["en", "sw", "fr", "es", "ar", "pt", "hi", "de", "en-sw"]


# ---------------- Script JSON (validated before display/processing) ----------------
class DialogueLine(BaseModel):
    character: str = Field(min_length=1, max_length=120)
    line: str = Field(min_length=1, max_length=1000)
    emotion: str = Field(default="neutral", max_length=60)


class ScriptCharacter(BaseModel):
    name: str = Field(min_length=1, max_length=120)
    description: str = Field(max_length=2000)
    personality: str = Field(max_length=1000)
    age_group: str = Field(default="adult", max_length=40)
    relationships: str = Field(default="", max_length=1000)


class ScriptScene(BaseModel):
    number: int = Field(ge=1)
    description: str = Field(min_length=1, max_length=3000)
    location: str = Field(max_length=300)
    characters: list[str]
    dialogue: list[DialogueLine]
    camera_angle: str = Field(default="medium_shot")
    camera_movement: str = Field(default="static", max_length=60)
    lighting: str = Field(default="natural", max_length=120)
    emotions: str = Field(default="", max_length=300)
    actions: str = Field(default="", max_length=1000)
    duration_s: float = Field(gt=0, le=60)


class Script(BaseModel):
    title: str = Field(min_length=1, max_length=200)
    summary: str = Field(max_length=3000)
    hook: str = Field(max_length=1000)
    genre: str
    characters: list[ScriptCharacter] = Field(min_length=1, max_length=12)
    scenes: list[ScriptScene] = Field(min_length=1, max_length=80)
    plot_twists: list[str] = Field(default_factory=list)
    climax: str = Field(max_length=2000)
    ending: str = Field(max_length=2000)
    cliffhanger: str | None = Field(default=None, max_length=1000)

    @model_validator(mode="after")
    def _consistency(self) -> Script:
        names = {c.name for c in self.characters}
        for s in self.scenes:
            for d in s.dialogue:
                if d.character not in names and d.character.lower() != "narrator":
                    raise ValueError(f"scene {s.number}: unknown speaker '{d.character}'")
        nums = [s.number for s in self.scenes]
        if nums != list(range(1, len(nums) + 1)):
            raise ValueError("scene numbers must be sequential starting at 1")
        return self

    @property
    def total_duration(self) -> float:
        return sum(s.duration_s for s in self.scenes)


SCRIPT_JSON_SCHEMA: dict[str, Any] = {
    # Strict JSON schema handed to providers that support structured output.
    "type": "object",
    "additionalProperties": False,
    "required": ["title", "summary", "hook", "genre", "characters", "scenes",
                 "plot_twists", "climax", "ending", "cliffhanger"],
    "properties": {
        "title": {"type": "string"},
        "summary": {"type": "string"},
        "hook": {"type": "string"},
        "genre": {"type": "string"},
        "characters": {"type": "array", "items": {
            "type": "object", "additionalProperties": False,
            "required": ["name", "description", "personality", "age_group", "relationships"],
            "properties": {k: {"type": "string"} for k in
                           ["name", "description", "personality", "age_group", "relationships"]},
        }},
        "scenes": {"type": "array", "items": {
            "type": "object", "additionalProperties": False,
            "required": ["number", "description", "location", "characters", "dialogue",
                         "camera_angle", "camera_movement", "lighting", "emotions", "actions",
                         "duration_s"],
            "properties": {
                "number": {"type": "integer"},
                "description": {"type": "string"},
                "location": {"type": "string"},
                "characters": {"type": "array", "items": {"type": "string"}},
                "dialogue": {"type": "array", "items": {
                    "type": "object", "additionalProperties": False,
                    "required": ["character", "line", "emotion"],
                    "properties": {"character": {"type": "string"}, "line": {"type": "string"},
                                   "emotion": {"type": "string"}},
                }},
                "camera_angle": {"type": "string", "enum": CAMERA_SHOTS},
                "camera_movement": {"type": "string"},
                "lighting": {"type": "string"},
                "emotions": {"type": "string"},
                "actions": {"type": "string"},
                "duration_s": {"type": "number"},
            },
        }},
        "plot_twists": {"type": "array", "items": {"type": "string"}},
        "climax": {"type": "string"},
        "ending": {"type": "string"},
        "cliffhanger": {"type": ["string", "null"]},
    },
}


# ---------------- API models ----------------
class ORM(BaseModel):
    model_config = ConfigDict(from_attributes=True)


class UserOut(ORM):
    id: str
    email: str | None
    display_name: str | None
    photo_url: str | None
    role: str
    is_guest: bool
    credit_balance: int
    training_opt_in: bool


class UserUpdate(BaseModel):
    display_name: str | None = Field(default=None, max_length=200)
    photo_url: str | None = None
    training_opt_in: bool | None = None


class ScriptGenerateRequest(BaseModel):
    idea: str = Field(min_length=5, max_length=4000)
    genre: str = "family_drama"
    style: str = "cinematic_realistic"
    duration_s: int = Field(default=30, ge=10, le=600)
    language: str = "en"
    project_id: str | None = None
    include_cliffhanger: bool = False
    character_ids: list[str] = Field(default_factory=list)

    @field_validator("genre")
    @classmethod
    def _genre(cls, v: str) -> str:
        if v not in GENRES:
            raise ValueError(f"unsupported genre; choose one of {GENRES}")
        return v

    @field_validator("style")
    @classmethod
    def _style(cls, v: str) -> str:
        if v not in STYLES:
            raise ValueError("unsupported style")
        return v


RewriteOp = Literal["rewrite_dialogue", "change_ending", "add_humour", "add_suspense",
                    "translate", "shorten", "expand", "regenerate_scene", "custom"]


class ScriptRewriteRequest(BaseModel):
    project_id: str
    operation: RewriteOp
    scene_number: int | None = None
    instructions: str = Field(default="", max_length=2000)
    target_language: str | None = None


class ScriptSaveRequest(BaseModel):
    project_id: str
    content: Script
    note: str | None = None


class ScriptVersionOut(ORM):
    id: str
    project_id: str
    version: int
    content: dict[str, Any]
    note: str | None
    provider: str | None
    created_at: datetime


class CharacterIn(BaseModel):
    name: str = Field(min_length=1, max_length=120)
    description: str = Field(default="", max_length=4000)
    attributes: dict[str, Any] = Field(default_factory=dict)
    reference_image_keys: list[str] = Field(default_factory=list)
    voice_id: str | None = None
    voice_settings: dict[str, Any] = Field(default_factory=dict)
    appearance_locked: bool = False
    uses_real_person_photo: bool = False
    consent_confirmed: bool = False
    project_id: str | None = None


class CharacterGenerateRequest(BaseModel):
    description: str = Field(min_length=3, max_length=4000)
    name: str | None = None
    attributes: dict[str, Any] = Field(default_factory=dict)
    style: str = "cinematic_realistic"
    project_id: str | None = None


class CharacterOut(ORM):
    id: str
    name: str
    description: str
    attributes: dict[str, Any]
    reference_image_keys: list[str]
    reference_image_urls: list[str] = Field(default_factory=list)
    voice_id: str | None
    voice_settings: dict[str, Any]
    appearance_locked: bool
    uses_real_person_photo: bool
    consent_confirmed_at: datetime | None


class SceneIn(BaseModel):
    data: dict[str, Any] = Field(default_factory=dict)
    duration_s: float = Field(default=5.0, gt=0, le=60)


class SceneOut(ORM):
    id: str
    index: int
    data: dict[str, Any]
    duration_s: float
    status: str
    image_key: str | None
    video_key: str | None
    audio_key: str | None
    revision: int
    image_url: str | None = None
    video_url: str | None = None
    audio_url: str | None = None


class ProjectIn(BaseModel):
    title: str = Field(default="Untitled drama", max_length=300)
    kind: str = "ai_drama"
    idea: str | None = None
    genre: str | None = None
    style: str | None = None
    language: str = "en"
    target_duration_s: int = 30
    aspect_ratio: str = "9:16"
    settings: dict[str, Any] = Field(default_factory=dict)
    client_updated_at: datetime | None = None


class ProjectPatch(BaseModel):
    title: str | None = Field(default=None, max_length=300)
    is_favorite: bool | None = None
    genre: str | None = None
    style: str | None = None
    aspect_ratio: str | None = None
    target_duration_s: int | None = None
    settings: dict[str, Any] | None = None
    client_updated_at: datetime | None = None


class ProjectOut(ORM):
    id: str
    title: str
    kind: str
    status: str
    idea: str | None
    genre: str | None
    style: str | None
    language: str
    target_duration_s: int
    aspect_ratio: str
    is_favorite: bool
    is_public: bool
    current_script_version: int | None
    current_version: int
    final_duration_s: float | None
    series_id: str | None
    episode_number: int | None
    settings: dict[str, Any]
    created_at: datetime
    updated_at: datetime
    deleted_at: datetime | None
    scene_count: int = 0
    thumbnail_url: str | None = None
    final_video_url: str | None = None


class ProjectDetail(ProjectOut):
    scenes: list[SceneOut] = Field(default_factory=list)
    script: dict[str, Any] | None = None
    character_ids: list[str] = Field(default_factory=list)


class StoryboardGenerateRequest(BaseModel):
    project_id: str
    generate_images: bool = True


class ImageGenerateRequest(BaseModel):
    project_id: str
    scene_ids: list[str] | None = None


class VideoGenerateRequest(BaseModel):
    project_id: str
    scene_ids: list[str] | None = None


class QuickGenerateRequest(ScriptGenerateRequest):
    aspect_ratio: str = "9:16"
    background_music: bool = True
    subtitles: bool = True


class RegenerateSceneRequest(BaseModel):
    project_id: str
    scene_id: str
    changes: dict[str, Any] = Field(default_factory=dict)
    regenerate: list[Literal["image", "video", "audio", "lipsync"]] = Field(
        default_factory=lambda: ["image", "video", "audio"]
    )
    rerender: bool = True


class ExportSettings(BaseModel):
    aspect_ratio: str = "9:16"
    resolution: Literal["480p", "720p", "1080p", "2160p"] = "1080p"
    fps: Literal[24, 25, 30, 60] = 30
    subtitles: bool = True
    burn_subtitles: bool = True
    background_music: bool = True
    sound_effects: bool = True
    music_volume: float = Field(default=0.15, ge=0, le=1)
    transition: Literal["none", "fade", "dissolve", "slide", "zoom", "wipe", "fadeblack"] = "fade"
    watermark: bool = True
    keep_original_audio: bool = False

    @field_validator("aspect_ratio")
    @classmethod
    def _ar(cls, v: str) -> str:
        if v not in ASPECT_RATIOS:
            raise ValueError(f"aspect_ratio must be one of {list(ASPECT_RATIOS)}")
        return v


class RenderRequest(BaseModel):
    project_id: str
    export: ExportSettings = Field(default_factory=ExportSettings)
    timeline: dict[str, Any] | None = None  # optional editor timeline (non-destructive edits)


class SequelRequest(BaseModel):
    project_id: str
    mode: Literal["next_episode", "alternative_ending", "continue_from_scene", "recap",
                  "trailer", "new_season"] = "next_episode"
    from_scene: int | None = None
    instructions: str = Field(default="", max_length=2000)
    auto_generate_video: bool = False


class TranscribeRequest(BaseModel):
    upload_key: str
    language: str | None = None
    project_id: str | None = None


class VoiceGenerateRequest(BaseModel):
    text: str = Field(min_length=1, max_length=4000)
    voice_id: str = "narrator_neutral"
    speed: float = Field(default=1.0, ge=0.5, le=2.0)
    pitch: float | None = None
    emotion: str | None = None
    language: str = "en"
    project_id: str | None = None
    scene_id: str | None = None


class LipSyncRequest(BaseModel):
    project_id: str
    scene_id: str
    audio_key: str | None = None
    keep_original_audio: bool = False
    offset_ms: int = Field(default=0, ge=-2000, le=2000)


class AudioToVideoRequest(BaseModel):
    upload_key: str
    style: str = "cinematic_realistic"
    speaker_assignments: dict[str, str] = Field(default_factory=dict)  # speaker -> character_id
    keep_original_audio: bool = True
    background_music: bool = False
    sound_effects: bool = False
    subtitles: bool = True
    ai_voices: bool = False
    aspect_ratio: str = "9:16"
    lipsync_offset_ms: int = 0


class JobOut(ORM):
    id: str
    type: str
    status: str
    stage: str | None
    stages: list[dict[str, Any]]
    progress: float
    project_id: str | None
    result: dict[str, Any]
    error: str | None
    credit_cost: int
    credits_refunded: bool
    demo: bool
    created_at: datetime
    updated_at: datetime


class CostEstimate(BaseModel):
    operation: str
    credits: int
    breakdown: dict[str, int]
    balance: int
    sufficient: bool


class TemplateOut(ORM):
    id: str
    slug: str
    kind: str
    title: str
    category: str
    description: str
    is_featured: bool
    usage_count: int
    data: dict[str, Any]
    thumbnail_url: str | None = None


class TemplateIn(BaseModel):
    slug: str = Field(pattern=r"^[a-z0-9-]{2,120}$")
    kind: Literal["drama", "photo"] = "drama"
    title: str
    category: str
    description: str = ""
    thumbnail_key: str | None = None
    is_featured: bool = False
    active: bool = True
    data: dict[str, Any] = Field(default_factory=dict)


class CreditTxOut(ORM):
    id: str
    amount: int
    kind: str
    reference: str | None
    balance_after: int
    created_at: datetime


class UploadOut(BaseModel):
    id: str
    key: str
    url: str
    content_type: str
    size_bytes: int


class ReportIn(BaseModel):
    project_id: str | None = None
    reason: Literal["impersonation", "sexual", "violence", "hate", "minor_safety", "copyright",
                    "spam", "other"]
    details: str | None = Field(default=None, max_length=4000)


class PurchaseVerifyRequest(BaseModel):
    product_id: str
    purchase_token: str
    kind: Literal["consumable", "subscription"] = "consumable"


class DeviceTokenIn(BaseModel):
    token: str = Field(min_length=10, max_length=400)
    platform: str = "android"
