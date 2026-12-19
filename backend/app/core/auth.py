"""Google sign-in: signed session cookies and the email allowlist."""

from __future__ import annotations

import time

from fastapi import Request
from jose import JWTError, jwt

from app.core.config import settings

SESSION_COOKIE = "momentum_session"
STATE_COOKIE = "momentum_oauth_state"
_ALGORITHM = "HS256"


_KNOWN_DEFAULT_KEYS = {"change-me-in-production", "dev-secret-change-in-production"}


def secret_key_is_weak() -> bool:
    """Sessions are signed with SECRET_KEY, so a default or short key would let anyone forge one."""
    return settings.secret_key in _KNOWN_DEFAULT_KEYS or len(settings.secret_key) < 32


def allowed_emails() -> set[str]:
    """ALLOWED_EMAILS is a comma-separated list; matching ignores case and spaces."""
    return {e.strip().lower() for e in settings.allowed_emails.split(",") if e.strip()}


def is_allowed(email: str | None) -> bool:
    return bool(email) and email.strip().lower() in allowed_emails()


def sign(claims: dict, max_age_seconds: int) -> str:
    now = int(time.time())
    return jwt.encode({**claims, "iat": now, "exp": now + max_age_seconds}, settings.secret_key, algorithm=_ALGORITHM)


def unsign(token: str | None, purpose: str) -> dict | None:
    if not token:
        return None
    try:
        claims = jwt.decode(token, settings.secret_key, algorithms=[_ALGORITHM])
    except JWTError:
        return None
    return claims if claims.get("purpose") == purpose else None


def current_email(request: Request) -> str | None:
    """The signed-in email, or None. Re-checks the allowlist so removing someone takes effect at once."""
    if secret_key_is_weak():
        return None
    claims = unsign(request.cookies.get(SESSION_COOKIE), "session")
    if not claims:
        return None
    email = claims.get("email")
    return email if is_allowed(email) else None


def is_public_path(path: str) -> bool:
    return path == "/health" or path.startswith("/auth/")


def request_is_authorized(request: Request) -> bool:
    if not settings.auth_enabled or is_public_path(request.url.path):
        return True
    return current_email(request) is not None


def external_base_url(request: Request) -> str:
    """The URL the browser used to reach the app, for the Google redirect URI."""
    if settings.public_url:
        return settings.public_url.rstrip("/")
    proto = request.headers.get("x-forwarded-proto", request.url.scheme).split(",")[0].strip()
    host = request.headers.get("x-forwarded-host") or request.headers.get("host") or request.url.netloc
    return f"{proto}://{host.split(',')[0].strip()}"


def safe_next(target: str | None) -> str:
    """Only allow same-site relative paths after sign-in (no open redirects)."""
    if not target or not target.startswith("/") or target.startswith("//") or "\\" in target:
        return "/"
    return target
