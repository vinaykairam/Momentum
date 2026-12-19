"""Google sign-in routes (OAuth 2.0 authorization code flow)."""

from __future__ import annotations

import base64
import html
import json
import secrets
from urllib.parse import urlencode

import httpx
from fastapi import APIRouter, Request, Response
from fastapi.responses import HTMLResponse, JSONResponse, RedirectResponse

from app.core.auth import (
    SESSION_COOKIE,
    STATE_COOKIE,
    current_email,
    external_base_url,
    is_allowed,
    safe_next,
    secret_key_is_weak,
    sign,
    unsign,
)
from app.core.config import settings

router = APIRouter(prefix="/auth", tags=["auth"])

GOOGLE_AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token"
GOOGLE_ISSUERS = {"accounts.google.com", "https://accounts.google.com"}
STATE_MAX_AGE = 10 * 60


def _redirect_uri(request: Request) -> str:
    return f"{external_base_url(request)}/auth/callback"


def _secure(request: Request) -> bool:
    return external_base_url(request).startswith("https://")


def _page(title: str, body: str, status_code: int) -> HTMLResponse:
    return HTMLResponse(
        status_code=status_code,
        content=(
            "<!doctype html><html lang='en'><head><meta charset='utf-8'>"
            "<meta name='viewport' content='width=device-width, initial-scale=1'>"
            f"<title>{html.escape(title)} · Momentum</title>"
            "<style>body{font-family:system-ui,sans-serif;max-width:28rem;margin:15vh auto;padding:0 1.5rem;"
            "color:#222;line-height:1.5}a{color:inherit}</style></head><body>"
            f"<h1>{html.escape(title)}</h1>{body}</body></html>"
        ),
    )


def _decode_id_token_payload(id_token: str) -> dict:
    # The token came straight from Google's token endpoint over TLS, so its
    # signature does not need checking here (Google's OpenID Connect docs allow this).
    payload = id_token.split(".")[1]
    return json.loads(base64.urlsafe_b64decode(payload + "=" * (-len(payload) % 4)))


@router.get("/login")
def login(request: Request, next: str | None = None) -> Response:
    if not settings.google_client_id or not settings.google_client_secret:
        return _page(
            "Sign-in isn't set up",
            "<p>Set <code>GOOGLE_CLIENT_ID</code> and <code>GOOGLE_CLIENT_SECRET</code> in "
            "<code>backend/.env</code> (see the README), or set <code>AUTH_ENABLED=false</code> "
            "for local use only.</p>",
            503,
        )
    if secret_key_is_weak():
        return _page(
            "Sign-in isn't set up",
            "<p>Set <code>SECRET_KEY</code> in <code>backend/.env</code> to a long random value, for example "
            "the output of <code>openssl rand -hex 32</code>.</p>",
            503,
        )
    state = secrets.token_urlsafe(24)
    query = urlencode(
        {
            "client_id": settings.google_client_id,
            "redirect_uri": _redirect_uri(request),
            "response_type": "code",
            "scope": "openid email",
            "state": state,
            "prompt": "select_account",
        }
    )
    response = RedirectResponse(f"{GOOGLE_AUTH_URL}?{query}", status_code=302)
    response.set_cookie(
        STATE_COOKIE,
        sign({"purpose": "state", "state": state, "next": safe_next(next)}, STATE_MAX_AGE),
        max_age=STATE_MAX_AGE,
        httponly=True,
        secure=_secure(request),
        samesite="lax",
        path="/auth",
    )
    return response


@router.get("/callback")
def callback(request: Request, code: str | None = None, state: str | None = None, error: str | None = None) -> Response:
    retry = "<p><a href='/auth/login'>Try again</a></p>"
    saved = unsign(request.cookies.get(STATE_COOKIE), "state")
    if error or not code or not state or not saved or not secrets.compare_digest(saved["state"], state):
        return _page("Sign-in didn't finish", "<p>The sign-in request expired or was cancelled.</p>" + retry, 400)

    try:
        token_response = httpx.post(
            GOOGLE_TOKEN_URL,
            data={
                "code": code,
                "client_id": settings.google_client_id,
                "client_secret": settings.google_client_secret,
                "redirect_uri": _redirect_uri(request),
                "grant_type": "authorization_code",
            },
            timeout=15,
        )
        token_response.raise_for_status()
        claims = _decode_id_token_payload(token_response.json()["id_token"])
    except (httpx.HTTPError, KeyError, ValueError, IndexError):
        return _page("Sign-in didn't finish", "<p>Google didn't confirm the sign-in.</p>" + retry, 502)

    email = claims.get("email")
    if (
        claims.get("aud") != settings.google_client_id
        or claims.get("iss") not in GOOGLE_ISSUERS
        or not claims.get("email_verified")
        or not is_allowed(email)
    ):
        shown = html.escape(email or "This account")
        response = _page(
            "Not allowed",
            f"<p>{shown} doesn't have access to this Momentum.</p>"
            "<p><a href='/auth/login'>Use a different Google account</a></p>",
            403,
        )
        response.delete_cookie(STATE_COOKIE, path="/auth")
        return response

    max_age = settings.session_days * 24 * 60 * 60
    response = RedirectResponse(saved.get("next") or "/", status_code=302)
    response.set_cookie(
        SESSION_COOKIE,
        sign({"purpose": "session", "email": email.lower()}, max_age),
        max_age=max_age,
        httponly=True,
        secure=_secure(request),
        samesite="lax",
        path="/",
    )
    response.delete_cookie(STATE_COOKIE, path="/auth")
    return response


@router.get("/logout")
def logout() -> Response:
    response = _page("Signed out", "<p><a href='/auth/login'>Sign in again</a></p>", 200)
    response.delete_cookie(SESSION_COOKIE, path="/")
    return response


@router.get("/check")
def check(request: Request) -> Response:
    """Used by nginx auth_request: 204 when signed in, 401 otherwise."""
    if not settings.auth_enabled or current_email(request):
        return Response(status_code=204)
    return Response(status_code=401)


@router.get("/me")
def me(request: Request) -> JSONResponse:
    email = current_email(request)
    if settings.auth_enabled and not email:
        return JSONResponse({"detail": "Not signed in"}, status_code=401)
    return JSONResponse({"email": email, "auth_enabled": settings.auth_enabled})
