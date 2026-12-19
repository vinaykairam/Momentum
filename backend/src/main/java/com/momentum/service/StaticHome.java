package com.momentum.service;

import com.momentum.dto.Dtos.FocusRecommendation;
import com.momentum.model.Item;
import com.momentum.model.ItemStatus;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Server-rendered HTML for browsers that can't run the React app (e.g. e-ink readers).
 *
 * <p>nginx inserts the Today fragment into index.html with SSI. Browsers that can run the app
 * hide it, and React replaces it on mount. Item pages and the Done form are plain HTML.
 */
public final class StaticHome {

    private StaticHome() {
    }

    static final String STYLES = """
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
            """;

    /** HTML-escapes text (quotes included), like Python's html.escape. */
    public static String escape(String text) {
        if (text == null) return "";
        StringBuilder out = new StringBuilder(text.length() + 16);
        for (char c : text.toCharArray()) {
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#x27;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }

    public static String streamLabel(String streamName, String parentStreamName) {
        return parentStreamName != null ? parentStreamName + " · " + streamName : streamName;
    }

    record Group(String parent, List<FocusRecommendation> items, boolean grouped) {
    }

    /** Items sharing a parent stream are grouped together, at the position of the first one. */
    static List<Group> groups(List<FocusRecommendation> focus) {
        List<Group> groups = new ArrayList<>();
        Map<String, Integer> parentIndex = new HashMap<>();
        for (FocusRecommendation rec : focus) {
            String parent = rec.parentStreamName();
            if (parent != null) {
                Integer index = parentIndex.get(parent);
                if (index == null) {
                    parentIndex.put(parent, groups.size());
                    groups.add(new Group(parent, new ArrayList<>(List.of(rec)), true));
                } else {
                    groups.get(index).items().add(rec);
                }
            } else {
                groups.add(new Group(null, List.of(rec), false));
            }
        }
        return groups;
    }

    static String renderTextBlock(String text) {
        StringBuilder out = new StringBuilder();
        for (String block : text.strip().split("\n\n", -1)) {
            block = block.strip();
            if (block.isEmpty()) continue;
            if (!block.contains("\n") && GeniusLab.isHeading(block)) {
                out.append("<h3>").append(escape(block)).append("</h3>");
            } else {
                out.append("<p>").append(escape(block)).append("</p>");
            }
        }
        return out.toString();
    }

    private static String focusLink(FocusRecommendation rec, boolean nested) {
        String label = nested ? escape(rec.streamName()) : escape(streamLabel(rec.streamName(), rec.parentStreamName()));
        String inner = "<span class=\"nojs-stream\">" + label + "</span><span class=\"nojs-action\">"
                + escape(rec.action()) + "</span>";
        if (rec.itemId() == null) return "<div class=\"nojs-item\">" + inner + "</div>";
        return "<a class=\"nojs-item\" href=\"/nojs/items/" + rec.itemId() + "\">" + inner + "</a>";
    }

    /** The Today list, inserted into index.html by nginx (no html/body). */
    public static String todayFragment(List<FocusRecommendation> focus) {
        StringBuilder body = new StringBuilder();
        if (focus.isEmpty()) {
            body.append("<p class=\"nojs-empty\">Nothing queued for today.</p>");
        } else {
            List<Group> groups = groups(focus);
            for (int i = 0; i < groups.size(); i++) {
                Group group = groups.get(i);
                if (i > 0) body.append("<hr class=\"nojs-divider\" aria-hidden=\"true\">");
                StringBuilder links = new StringBuilder();
                for (FocusRecommendation rec : group.items()) links.append(focusLink(rec, group.grouped()));
                if (group.grouped() && group.parent() != null) {
                    body.append("<section class=\"nojs-group\"><p class=\"nojs-group-title\">")
                            .append(escape(group.parent())).append("</p>").append(links).append("</section>");
                } else {
                    body.append("<section>").append(links).append("</section>");
                }
            }
        }
        return "<style>" + STYLES + "</style>"
                + "<main class=\"nojs\">"
                + "<header class=\"nojs-header\"><h1>Today</h1>"
                + "<a class=\"nojs-small-link\" href=\"/\">Reload page</a></header>"
                + body + "</main>";
    }

    /** Full content of one item, with a plain-form Done button. */
    public static String itemPage(Item item, String streamLabel) {
        StringBuilder parts = new StringBuilder();
        parts.append("<header class=\"nojs-header\"><a class=\"nojs-small-link\" href=\"/\">&larr; Today</a></header>");
        parts.append("<span class=\"nojs-stream\">").append(escape(streamLabel)).append("</span>");
        parts.append("<h1>").append(escape(item.title)).append("</h1>");
        if (item.estimatedDuration != null && item.estimatedDuration != 0) {
            parts.append("<span class=\"nojs-meta\">About ").append(item.estimatedDuration).append(" min</span>");
        }
        if (item.url != null && !item.url.isEmpty()) {
            String url = escape(item.url);
            parts.append("<a class=\"nojs-link\" href=\"").append(url).append("\">").append(url).append("</a>");
        }

        StringBuilder body = new StringBuilder();
        if (item.firstStep != null && !item.firstStep.isEmpty()) {
            body.append("<p><span class=\"nojs-label\">First step:</span> ").append(escape(item.firstStep)).append("</p>");
        }
        if (item.description != null && !item.description.isEmpty()) body.append(renderTextBlock(item.description));
        if (item.notes != null && !item.notes.isEmpty()) body.append("<h3>NOTES</h3>").append(renderTextBlock(item.notes));
        if (!body.isEmpty()) parts.append("<div class=\"nojs-body\">").append(body).append("</div>");

        if (item.status == ItemStatus.completed || item.status == ItemStatus.archived) {
            parts.append("<p class=\"nojs-status\">This item is ").append(escape(item.status.name())).append(".</p>");
        } else {
            parts.append("<form method=\"post\" action=\"/nojs/items/").append(item.id).append("/done\">")
                    .append("<button class=\"nojs-done\" type=\"submit\">Done</button></form>");
        }

        return """
                <!doctype html>
                <html lang="en">
                  <head>
                    <meta charset="UTF-8" />
                    <meta name="viewport" content="width=device-width, initial-scale=1.0" />
                    <meta name="color-scheme" content="light" />
                    <title>%s · Momentum</title>
                    <style>body { margin: 0; background: #fafafa; }%s</style>
                  </head>
                  <body>
                    <main class="nojs">%s</main>
                  </body>
                </html>
                """.formatted(escape(item.title), STYLES, parts);
    }
}
