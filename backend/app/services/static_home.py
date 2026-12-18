from __future__ import annotations

from html import escape
from typing import TYPE_CHECKING

from app.schemas.focus import FocusRecommendation

if TYPE_CHECKING:
    from app.models import Item

# The e-ink page shows only this stream and its sub-streams (e.g. Lab).
LEARN_STREAM_NAME = "Learn"

EINK_STYLES = """
:root {
  color-scheme: light;
  --eink-scale: 2.5;
  --background: #fafafa;
  --foreground: #0a0a0a;
  --muted: #737373;
  --border: rgba(0, 0, 0, 0.12);
}

* {
  box-sizing: border-box;
}

body {
  margin: 0;
  min-height: 100vh;
  background: var(--background);
  color: var(--foreground);
  font-family: "SF Pro Display", "Inter", system-ui, -apple-system, sans-serif;
  -webkit-font-smoothing: antialiased;
}

main {
  max-width: 100%;
  margin: 0 auto;
  padding: calc(2rem * var(--eink-scale)) calc(1.25rem * var(--eink-scale))
    calc(2.5rem * var(--eink-scale));
}

.page-header {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 1rem;
  margin: 0 0 3.5rem;
}

h1 {
  margin: 0;
  font-size: calc(1.875rem * var(--eink-scale));
  font-weight: 400;
  letter-spacing: -0.025em;
  line-height: 1.2;
}

.reload-link {
  font-size: calc(1rem * var(--eink-scale));
  color: var(--muted);
  text-decoration: none;
  padding: calc(0.375rem * var(--eink-scale)) 0;
  min-height: calc(1.5rem * var(--eink-scale));
  display: inline-flex;
  align-items: center;
}

.reload-link:active {
  color: var(--foreground);
}

.empty-state {
  padding: 4rem 0;
  text-align: center;
  font-size: calc(1.5rem * var(--eink-scale));
  color: var(--muted);
}

.stream-divider {
  height: 1px;
  margin: 2rem 1rem;
  border: none;
  background: var(--border);
}

.stream-group {
  padding: 1.5rem 0.75rem;
  border: 1px solid var(--border);
  border-radius: 1.25rem;
  background: rgba(0, 0, 0, 0.02);
}

.stream-group-title {
  margin: 0 0 1.25rem;
  padding: 0 0.5rem;
  font-size: calc(1.125rem * var(--eink-scale));
  font-weight: 400;
  color: var(--muted);
  letter-spacing: 0.02em;
}

.stream-group-items .focus-item + .focus-item {
  border-top: 1px solid var(--border);
}

.stream-group-items .focus-item:first-child {
  padding-top: 1.25rem;
}

.focus-item {
  display: block;
  padding: 0.25rem 0.5rem 1rem;
}

.stream-group-items .focus-item {
  padding-left: 0.5rem;
  padding-right: 0.5rem;
}

.focus-stream {
  display: block;
  font-size: calc(1.125rem * var(--eink-scale));
  color: var(--muted);
  line-height: 1.35;
}

.focus-action {
  display: block;
  margin-top: 0.5rem;
  font-size: calc(1.5rem * var(--eink-scale));
  font-weight: 500;
  line-height: 1.4;
  letter-spacing: -0.01em;
}

.focus-meta {
  display: block;
  margin-top: 0.5rem;
  font-size: calc(1rem * var(--eink-scale));
  color: var(--muted);
}

.focus-link {
  display: block;
  margin-top: 0.75rem;
  font-size: calc(1rem * var(--eink-scale));
  color: var(--foreground);
  overflow-wrap: anywhere;
}

.focus-body {
  margin-top: 1.25rem;
  font-size: calc(1.125rem * var(--eink-scale));
  line-height: 1.55;
}

.focus-body h3 {
  margin: 1.75em 0 0.5em;
  font-size: calc(1rem * var(--eink-scale));
  font-weight: 600;
  letter-spacing: 0.04em;
}

.focus-body h3:first-child {
  margin-top: 0;
}

.focus-body p {
  margin: 0 0 0.9em;
  white-space: pre-line;
  overflow-wrap: anywhere;
}

.focus-label {
  font-weight: 600;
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


def render_focus_item(item: FocusRecommendation, *, nested: bool, detail: Item | None = None) -> str:
    stream_label = (
        escape(item.stream_name)
        if nested
        else escape(format_stream_label(item.stream_name, item.parent_stream_name))
    )
    html = [
        '<article class="focus-item">',
        f'<span class="focus-stream">{stream_label}</span>',
        f'<span class="focus-action">{escape(item.action)}</span>',
    ]

    minutes = item.estimated_minutes or (detail.estimated_duration if detail else None)
    if minutes:
        html.append(f'<span class="focus-meta">About {minutes} min</span>')

    if detail is not None:
        if detail.url:
            url = escape(detail.url)
            html.append(f'<a class="focus-link" href="{url}">{url}</a>')
        body: list[str] = []
        first_step = detail.first_step or item.first_step
        if first_step:
            body.append(f'<p><span class="focus-label">First step:</span> {escape(first_step)}</p>')
        if detail.description:
            body.append(render_text_block(detail.description))
        if detail.notes:
            body.append(f"<h3>NOTES</h3>{render_text_block(detail.notes)}")
        if body:
            html.append(f'<div class="focus-body">{"".join(body)}</div>')

    html.append("</article>")
    return "".join(html)


def render_today_page(focus: list[FocusRecommendation], items: dict[int, Item] | None = None) -> str:
    items = items or {}
    if not focus:
        body = '<p class="empty-state">Nothing to learn today.</p>'
    else:
        sections: list[str] = []
        groups = group_focus_recommendations(focus)
        for index, (parent_name, group_items, is_grouped) in enumerate(groups):
            if index > 0:
                sections.append('<hr class="stream-divider" aria-hidden="true">')

            item_html = "".join(
                render_focus_item(rec, nested=is_grouped, detail=items.get(rec.item_id or -1))
                for rec in group_items
            )
            if is_grouped and parent_name:
                sections.append(
                    f'<section class="stream-group">'
                    f'<p class="stream-group-title">{escape(parent_name)}</p>'
                    f'<div class="stream-group-items">{item_html}</div>'
                    f"</section>"
                )
            else:
                sections.append(f'<section>{item_html}</section>')

        body = "".join(sections)

    return f"""<!doctype html>
<html lang="en">
  <head>
    <meta charset="UTF-8" />
    <meta name="viewport" content="width=device-width, initial-scale=1.0" />
    <meta name="color-scheme" content="light" />
    <title>Learn · Momentum</title>
    <style>{EINK_STYLES}</style>
  </head>
  <body>
    <main>
      <header class="page-header">
        <h1>Learn</h1>
        <a class="reload-link" href="/eink">Reload page</a>
      </header>
      {body}
    </main>
  </body>
</html>
"""
