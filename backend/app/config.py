"""Application settings, loaded from environment variables (see .env.example)."""
from __future__ import annotations

from functools import lru_cache
from typing import Literal

from pydantic import Field
from pydantic_settings import BaseSettings, SettingsConfigDict


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=".env", extra="ignore")

    # --- Runtime ---
    app_env: Literal["development", "test", "production"] = "development"
    # "demo" enables clearly-labelled development providers that use sample media.
    # "production" refuses to fall back to dev providers.
    generation_mode: Literal["demo", "production"] = "demo"
    api_base_url: str = "http://localhost:8000"
    cors_origins: str = "http://localhost:5173"
    log_level: str = "INFO"

    # --- Database / queue ---
    database_url: str = "postgresql+psycopg://sdm:sdm@localhost:5432/sdm"
    redis_url: str = "redis://localhost:6379/0"
    celery_broker_url: str = "redis://localhost:6379/1"
    celery_result_backend: str = "redis://localhost:6379/2"
    celery_eager: bool = False  # run tasks inline (tests / single-process dev)

    # --- Auth ---
    # "firebase" verifies Firebase ID tokens. "dev" accepts `Bearer dev:<uid>:<email>`
    # tokens and is refused when app_env == production.
    auth_mode: Literal["firebase", "dev"] = "dev"
    firebase_project_id: str = ""
    firebase_credentials_json: str = ""  # path to service-account JSON
    admin_emails: str = ""  # comma-separated bootstrap admins

    # --- Storage ---
    storage_backend: Literal["local", "s3"] = "local"
    local_storage_dir: str = "./data/media"
    media_signing_secret: str = "change-me-dev-only"
    signed_url_ttl_seconds: int = 3600
    s3_bucket: str = ""
    s3_region: str = ""
    s3_endpoint_url: str = ""
    s3_access_key_id: str = ""
    s3_secret_access_key: str = ""
    max_upload_mb: int = 200
    media_retention_days: int = 90

    # --- Rate limiting ---
    rate_limit_per_minute: int = 60
    generation_rate_limit_per_minute: int = 10

    # --- Credits ---
    free_signup_credits: int = 100
    guest_credits: int = 20
    daily_reward_credits: int = 5

    # --- Provider selection (overridable at runtime from admin AppConfig) ---
    script_provider: str = "dev"
    image_provider: str = "dev"
    video_provider: str = "dev"
    voice_provider: str = "dev"
    transcription_provider: str = "dev"
    lipsync_provider: str = "dev"
    moderation_provider: str = "keyword"

    # --- Provider credentials (never shipped to the Android app) ---
    openai_api_key: str = ""
    openai_base_url: str = "https://api.openai.com/v1"
    openai_script_model: str = "gpt-5.6"
    openai_image_model: str = "gpt-image-1"
    openai_tts_model: str = "gpt-4o-mini-tts"
    openai_transcribe_model: str = "whisper-1"
    gemini_api_key: str = ""
    gemini_base_url: str = "https://generativelanguage.googleapis.com/v1beta"
    gemini_script_model: str = "gemini-2.5-flash"
    gemini_video_model: str = ""  # must be set to a currently supported model; see docs/API_CONFIGURATION.md
    elevenlabs_api_key: str = ""
    elevenlabs_base_url: str = "https://api.elevenlabs.io"
    elevenlabs_model_id: str = "eleven_multilingual_v2"

    # --- Webhooks / notifications ---
    webhook_secret_runway: str = ""
    webhook_secret_generic: str = "change-me-dev-only"
    fcm_enabled: bool = False

    # --- Billing ---
    google_play_package_name: str = "com.shortdramamaker.ai"
    google_play_service_account_json: str = ""
    billing_enabled: bool = False

    ffmpeg_bin: str = "ffmpeg"
    ffprobe_bin: str = "ffprobe"
    work_dir: str = "./data/work"

    extra: dict = Field(default_factory=dict)

    @property
    def cors_origin_list(self) -> list[str]:
        return [o.strip() for o in self.cors_origins.split(",") if o.strip()]

    @property
    def admin_email_list(self) -> list[str]:
        return [e.strip().lower() for e in self.admin_emails.split(",") if e.strip()]


@lru_cache
def get_settings() -> Settings:
    s = Settings()
    if s.app_env == "production":
        if s.auth_mode == "dev":
            raise RuntimeError("AUTH_MODE=dev is not allowed in production")
        if s.media_signing_secret.startswith("change-me"):
            raise RuntimeError("MEDIA_SIGNING_SECRET must be set in production")
    return s
