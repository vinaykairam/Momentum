from __future__ import annotations

from pathlib import Path

from pydantic_settings import BaseSettings, SettingsConfigDict

_BACKEND_DIR = Path(__file__).resolve().parent.parent.parent
_ENV_FILE = _BACKEND_DIR / ".env"


class Settings(BaseSettings):
    model_config = SettingsConfigDict(env_file=str(_ENV_FILE), env_file_encoding="utf-8")

    app_name: str = "Momentum"
    debug: bool = True
    database_url: str = "sqlite:///./momentum.db"
    redis_url: str = "redis://localhost:6379/0"
    secret_key: str = "change-me-in-production"
    cors_origins: list[str] = ["http://localhost:5173", "http://localhost:3000"]
    seed_demo_data: bool = False
    gemini_api_key: str | None = None
    gemini_model: str = "gemini-3.5-flash"
    # Point at a Gemini-compatible server (e.g. the local-llm gateway) instead of Google.
    gemini_base_url: str = "https://generativelanguage.googleapis.com"
    # Multiplies every Gemini request timeout; raise it for slower local models.
    gemini_timeout_scale: float = 1.0

    # --- Google sign-in ---
    # When true, every page and API call needs a signed-in Google account on the allowlist.
    auth_enabled: bool = True
    google_client_id: str | None = None
    google_client_secret: str | None = None
    # Comma-separated emails that may sign in. Empty means nobody can.
    allowed_emails: str = ""
    # The address people use to reach the app, e.g. https://momentum.example.com.
    # Optional: without it, the address is taken from the request headers.
    public_url: str | None = None
    session_days: int = 30


settings = Settings()
