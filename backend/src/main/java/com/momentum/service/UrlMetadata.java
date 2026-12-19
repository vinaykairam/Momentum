package com.momentum.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Finds the URL in a capture and fetches the page or video title for it. */
@Service
public class UrlMetadata {

    static final Pattern YOUTUBE = Pattern.compile("(youtube\\.com|youtu\\.be)", Pattern.CASE_INSENSITIVE);
    static final Pattern URL = Pattern.compile("https?://[^\\s<>\"']+", Pattern.CASE_INSENSITIVE);
    private static final Pattern TITLE = Pattern.compile("<title[^>]*>([^<]+)</title>", Pattern.CASE_INSENSITIVE);
    private static final Pattern META_TAG = Pattern.compile("<meta[^>]+>", Pattern.CASE_INSENSITIVE);
    private static final Pattern META_CONTENT = Pattern.compile("content=[\"']([^\"']+)[\"']", Pattern.CASE_INSENSITIVE);
    private static final Pattern TRAILING_PUNCT = Pattern.compile("[.,;:!?)'\\]]+$");
    private static final Pattern ENTITY = Pattern.compile("&(#x[0-9a-fA-F]+|#[0-9]+|[a-zA-Z]+);");

    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NORMAL)
            .connectTimeout(Duration.ofSeconds(10))
            .build();

    public UrlMetadata(ObjectMapper mapper) {
        this.mapper = mapper;
    }

    public static String normalize(String url) {
        return TRAILING_PUNCT.matcher(url.strip()).replaceAll("");
    }

    public static String extractUrl(String content) {
        Matcher m = URL.matcher(content);
        return m.find() ? normalize(m.group()) : null;
    }

    /** Minimal HTML entity decoding for titles. */
    static String unescape(String text) {
        Matcher m = ENTITY.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String e = m.group(1);
            String replacement = switch (e) {
                case "amp" -> "&";
                case "lt" -> "<";
                case "gt" -> ">";
                case "quot" -> "\"";
                case "apos" -> "'";
                case "nbsp" -> "\u00a0";
                default -> {
                    try {
                        if (e.startsWith("#x")) yield new String(Character.toChars(Integer.parseInt(e.substring(2), 16)));
                        if (e.startsWith("#")) yield new String(Character.toChars(Integer.parseInt(e.substring(1))));
                    } catch (IllegalArgumentException ignored) {
                        // leave it as written
                    }
                    yield m.group();
                }
            };
            m.appendReplacement(out, Matcher.quoteReplacement(replacement));
        }
        m.appendTail(out);
        return out.toString();
    }

    private static String metaContent(String tag, String attribute, String value) {
        Pattern attr = Pattern.compile(attribute + "=[\"']" + Pattern.quote(value) + "[\"']", Pattern.CASE_INSENSITIVE);
        if (!attr.matcher(tag).find()) return null;
        Matcher m = META_CONTENT.matcher(tag);
        return m.find() ? unescape(m.group(1).strip()) : null;
    }

    static String pageTitle(String html) {
        Matcher tags = META_TAG.matcher(html);
        while (tags.find()) {
            String tag = tags.group();
            String title = metaContent(tag, "property", "og:title");
            if (title == null) title = metaContent(tag, "name", "twitter:title");
            if (title != null && !title.isEmpty()) return title;
        }
        Matcher m = TITLE.matcher(html);
        return m.find() ? unescape(m.group(1).strip()) : null;
    }

    private String get(String url, String userAgent) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("User-Agent", userAgent)
                .GET().build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() >= 400) throw new IllegalStateException("HTTP " + response.statusCode());
        return response.body();
    }

    /** Video title via YouTube oEmbed (no API key needed). */
    String youtubeTitle(String url) {
        try {
            String body = get("https://www.youtube.com/oembed?format=json&url="
                    + URLEncoder.encode(url, StandardCharsets.UTF_8), "Momentum/1.0");
            JsonNode title = mapper.readTree(body).get("title");
            return title != null && !title.isNull() ? title.asText().strip() : null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    /** Page or video title for a link capture, or null. */
    public String fetchTitle(String url) {
        String normalized = normalize(url);
        if (YOUTUBE.matcher(normalized).find()) {
            String title = youtubeTitle(normalized);
            if (title != null && !title.isEmpty()) return title;
        }
        try {
            String html = get(normalized, "Momentum/1.0 (+https://localhost)");
            return pageTitle(html.length() > 50000 ? html.substring(0, 50000) : html);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (Exception e) {
            return null;
        }
    }

    /** The content with the link's title added, for classifying a capture. */
    public String enrich(String content) {
        String url = extractUrl(content);
        if (url == null) return content;
        String title = fetchTitle(url);
        if (title == null || title.isEmpty()) return content;
        String stripped = content.strip();
        if (stripped.equals(url) || stripped.startsWith(url)) return title + "\n" + url;
        return stripped + "\n\nLink: " + title + " (" + url + ")";
    }
}
