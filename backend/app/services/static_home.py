"""Server-rendered HTML for browsers that can't run the React app (e.g. e-ink readers).

nginx inserts the Today fragment into index.html with SSI. Browsers that can run the
app hide it, and React replaces it on mount. Item pages and the Done form are plain HTML.
"""

from __future__ import annotations

from html import escape
from typing import TYPE_CHECKING

from app.schemas.focus import FocusRecommendation

if TYPE_CHECKING:
    from app.models import Item

NOJS_STYLES = """
.nojs {
  --nojs-scale: 2.5;
  --nojs-fg: #0a0a0a;
  --nojs-muted: #737373;
  --nojs-border: rgba(0, 0, 0, 0.12);
  max-width: 100%;
  margin: 0 auto;
  padding: calc(2rem * var(--nojs-scale)) calc(1.25rem * var(--nojs-scale))
    calc(2.5rem * var(--nojs-scale));
  background: #fafafa;
  color: var(--nojs-fg);
  font-family: "SF Pro Display", "Inter", system-ui, -apple-system, sans-serif;
}
.nojs * { box-sizing: border-box; }
.nojs a { color: inherit; }
.nojs-header {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 1rem;
  margin: 0 0 3.5rem;
}
.nojs h1 {
  margin: 0;
  font-size: calc(1.875rem * var(--nojs-scale));
  font-weight: 400;
  letter-spacing: -0.025em;
  line-height: 1.2;
}
.nojs-small-link {
  font-size: calc(1rem * var(--nojs-scale));
  color: var(--nojs-muted);
  text-decoration: none;
  padding: calc(0.375rem * var(--nojs-scale)) 0;
}
.nojs-empty {
  padding: 4rem 0;
  text-align: center;
  font-size: calc(1.5rem * var(--nojs-scale));
  color: var(--nojs-muted);
}
.nojs-divider {
  height: 1px;
  margin: 2rem 1rem;
  border: none;
  background: var(--nojs-border);
}
.nojs-group {
  padding: 1.5rem 0.75rem;
  border: 1px solid var(--nojs-border);
  border-radius: 1.25rem;
}
.nojs-group-title {
  margin: 0 0 1.25rem;
  padding: 0 0.5rem;
  font-size: calc(1.125rem * var(--nojs-scale));
  color: var(--nojs-muted);
  letter-spacing: 0.02em;
}
.nojs-group .nojs-item + .nojs-item { border-top: 1px solid var(--nojs-border); }
.nojs-item {
  display: block;
  padding: 1rem 0.5rem;
  text-decoration: none;
}
.nojs-stream {
  display: block;
  font-size: calc(1.125rem * var(--nojs-scale));
  color: var(--nojs-muted);
  line-height: 1.35;
}
.nojs-action {
  display: block;
  margin-top: 0.5rem;
  font-size: calc(1.5rem * var(--nojs-scale));
  font-weight: 500;
  line-height: 1.4;
}
.nojs-meta {
  display: block;
  margin-top: 0.5rem;
  font-size: calc(1rem * var(--nojs-scale));
  color: var(--nojs-muted);
}
.nojs-link {
  display: block;
  margin-top: 0.75rem;
  font-size: calc(1rem * var(--nojs-scale));
  overflow-wrap: break-word;
  word-wrap: break-word;
}
.nojs-body {
  margin-top: 1.25rem;
  font-size: calc(1.125rem * var(--nojs-scale));
  line-height: 1.55;
}
.nojs-body h3 {
  margin: 1.75em 0 0.5em;
  font-size: calc(1rem * var(--nojs-scale));
  font-weight: 600;
  letter-spacing: 0.04em;
}
.nojs-body p {
  margin: 0 0 0.9em;
  white-space: pre-line;
  overflow-wrap: break-word;
  word-wrap: break-word;
}
.nojs-label { font-weight: 600; }
.nojs-done {
  display: block;
  width: 100%;
  margin-top: 2.5rem;
  padding: calc(0.75rem * var(--nojs-scale));
  font: inherit;
  font-size: calc(1.25rem * var(--nojs-scale));
  color: #fafafa;
  background: var(--nojs-fg);
  border: none;
  border-radius: 0.75rem;
}
.nojs-status {
  margin-top: 2.5rem;
  font-size: calc(1.125rem * var(--nojs-scale));
  color: var(--nojs-muted);
}
"""


def format_stream_label(stream_name: str, parent_stream_name: str | None) -> str:
    if parent_stream_name:
        return f"{parent_stream_name} · {stream_name}"
    return stream_name


def group_focus_recommendations(
    focus: list[FocusRecommendation],
) -> list[tuple[str | None, list[FocusRecommendation], bool]]:
    groups: list[list] = []
    parent_index: dict[str, int] = {}

    for item in focus:
        if item.parent_stream_name:
            parent = item.parent_stream_name
            index = parent_index.get(parent)
            if index is None:
                parent_index[parent] = len(groups)
                groups.append([parent, [item], True])
            else:
                groups[index][1].append(item)
        else:
            groups.append([None, [item], False])

    return [(parent, items, grouped) for parent, items, grouped in groups]


def _is_heading(block: str) -> bool:
    """Lesson section headings are short all-caps lines, e.g. "THE STORY"."""
    return "\n" not in block and len(block) <= 60 and block.isupper()


def render_text_block(text: str) -> str:
    parts: list[str] = []
    for block in text.strip().split("\n\n"):
        block = block.strip()
        if not block:
            continue
        if _is_heading(block):
            parts.append(f"<h3>{escape(block)}</h3>")
        else:
            parts.append(f"<p>{escape(block)}</p>")
    return "".join(parts)


def _render_focus_link(rec: FocusRecommendation, *, nested: bool) -> str:
    stream_label = (
        escape(rec.stream_name) if nested else escape(format_stream_label(rec.stream_name, rec.parent_stream_name))
    )
    inner = f'<span class="nojs-stream">{stream_label}</span><span class="nojs-action">{escape(rec.action)}</span>'
    if rec.item_id is None:
        return f'<div class="nojs-item">{inner}</div>'
    return f'<a class="nojs-item" href="/nojs/items/{rec.item_id}">{inner}</a>'


def render_today_fragment(focus: list[FocusRecommendation]) -> str:
    """The Today list, inserted into index.html by nginx (no <html>/<body>)."""
    if not focus:
        body = '<p class="nojs-empty">Nothing queued for today.</p>'
    else:
        sections: list[str] = []
        for index, (parent_name, group_items, is_grouped) in enumerate(group_focus_recommendations(focus)):
            if index > 0:
                sections.append('<hr class="nojs-divider" aria-hidden="true">')
            links = "".join(_render_focus_link(rec, nested=is_grouped) for rec in group_items)
            if is_grouped and parent_name:
                sections.append(
                    f'<section class="nojs-group"><p class="nojs-group-title">{escape(parent_name)}</p>{links}</section>'
                )
            else:
                sections.append(f"<section>{links}</section>")
        body = "".join(sections)

    return (
        f"<style>{NOJS_STYLES}</style>"
        '<main class="nojs">'
        '<header class="nojs-header"><h1>Today</h1>'
        '<a class="nojs-small-link" href="/">Reload page</a></header>'
        f"{body}</main>"
    )


def render_item_page(item: Item, stream_label: str) -> str:
    """Full content of one item, with a plain-form Done button."""
    parts = [
        '<header class="nojs-header"><a class="nojs-small-link" href="/">&larr; Today</a></header>',
        f'<span class="nojs-stream">{escape(stream_label)}</span>',
        f"<h1>{escape(item.title)}</h1>",
    ]
    if item.estimated_duration:
        parts.append(f'<span class="nojs-meta">About {item.estimated_duration} min</span>')
    if item.url:
        url = escape(item.url)
        parts.append(f'<a class="nojs-link" href="{url}">{url}</a>')

    body: list[str] = []
    if item.first_step:
        body.append(f'<p><span class="nojs-label">First step:</span> {escape(item.first_step)}</p>')
    if item.description:
        body.append(render_text_block(item.description))
    if item.notes:
        body.append(f"<h3>NOTES</h3>{render_text_block(item.notes)}")
    if body:
        parts.append(f'<div class="nojs-body">{"".join(body)}</div>')

    status = item.status.value if hasattr(item.status, "value") else str(item.status)
    if status in ("completed", "archived"):
        parts.append(f'<p class="nojs-status">This item is {escape(status)}.</p>')
    else:
        parts.append(
            f'<form method="post" action="/nojs/items/{item.id}/done">'
            '<button class="nojs-done" type="submit">Done</button></form>'
        )

    return f"""<!doctype html>
<html lang="en">
  <head>
    <meta charset="UTF-8" />
    <meta name="viewport" content="width=device-width, initial-scale=1.0" />
    <meta name="color-scheme" content="light" />
    <title>{escape(item.title)} · Momentum</title>
    <style>body {{ margin: 0; background: #fafafa; }}{NOJS_STYLES}</style>
  </head>
  <body>
    <main class="nojs">{"".join(parts)}</main>
  </body>
</html>
"""
