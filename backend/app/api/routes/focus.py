from datetime import datetime, timezone

from fastapi import APIRouter, Depends, HTTPException
from sqlalchemy.orm import Session

from app.core.database import get_db
from app.schemas.focus import CaptureRequest, CaptureResponse, DailyFocusResponse, DashboardResponse, Flashcard
from app.schemas.stream_suggestion import StreamSuggestionRequest, StreamSuggestionResponse
from app.services import genius_lab
from app.services.capture import capture_item
from app.services.stream_classifier import suggest_stream_for_capture
from app.services.momentum_engine import (
    generate_daily_focus,
    refresh_all_stream_momentum,
)

router = APIRouter(tags=["focus"])


@router.get("/focus/today", response_model=DailyFocusResponse)
def get_todays_focus(db: Session = Depends(get_db)) -> DailyFocusResponse:
    recommendations = generate_daily_focus(db)
    return DailyFocusResponse(
        recommendations=recommendations,
        generated_at=datetime.now(timezone.utc).isoformat(),
    )


@router.get("/dashboard", response_model=DashboardResponse)
def get_dashboard(db: Session = Depends(get_db)) -> DashboardResponse:
    refresh_all_stream_momentum(db)
    db.commit()
    return DashboardResponse(todays_focus=generate_daily_focus(db))


@router.get("/flashcards", response_model=list[Flashcard])
def get_flashcards(db: Session = Depends(get_db)) -> list[dict]:
    """A card for every completed Lab lesson, in every subject."""
    return genius_lab.flashcards(db)


@router.post("/capture/suggest-stream", response_model=StreamSuggestionResponse)
def suggest_stream(payload: StreamSuggestionRequest, db: Session = Depends(get_db)) -> StreamSuggestionResponse:
    return suggest_stream_for_capture(payload.content, db)


@router.post("/capture", response_model=CaptureResponse, status_code=201)
def capture(payload: CaptureRequest, db: Session = Depends(get_db)) -> CaptureResponse:
    try:
        result = capture_item(payload.content, db, stream_id=payload.stream_id)
    except ValueError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    return result
