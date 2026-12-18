"""Plain-HTML pages for browsers without (working) JavaScript, e.g. e-ink readers."""

from __future__ import annotations

from fastapi import APIRouter, BackgroundTasks, Depends, HTTPException
from fastapi.responses import HTMLResponse, RedirectResponse
from sqlalchemy.orm import Session

from app.api.routes.items import update_item
from app.core.database import get_db
from app.models import Item, Stream
from app.models.item import ItemStatus
from app.schemas.item import ItemUpdate
from app.services.momentum_engine import generate_daily_focus, refresh_all_stream_momentum
from app.services.static_home import format_stream_label, render_item_page, render_today_fragment

router = APIRouter(prefix="/nojs", tags=["nojs"])


@router.get("/today", response_class=HTMLResponse)
def today_fragment(db: Session = Depends(get_db)) -> HTMLResponse:
    """Inserted into index.html by nginx SSI; shown only when the React app can't run."""
    refresh_all_stream_momentum(db)
    db.commit()
    return HTMLResponse(content=render_today_fragment(generate_daily_focus(db)))


@router.get("/items/{item_id}", response_class=HTMLResponse)
def item_page(item_id: int, db: Session = Depends(get_db)) -> HTMLResponse:
    item = db.get(Item, item_id)
    if not item:
        raise HTTPException(status_code=404, detail="Item not found")
    stream = db.get(Stream, item.stream_id)
    parent = db.get(Stream, stream.parent_id) if stream and stream.parent_id else None
    label = format_stream_label(stream.name, parent.name if parent else None) if stream else ""
    return HTMLResponse(content=render_item_page(item, label))


@router.post("/items/{item_id}/done")
def mark_done(item_id: int, background_tasks: BackgroundTasks, db: Session = Depends(get_db)) -> RedirectResponse:
    """Same completion path as Focus mode's Done (so Lab queues the next lesson)."""
    update_item(item_id, ItemUpdate(status=ItemStatus.completed), background_tasks, db)
    return RedirectResponse(url="/", status_code=303)
