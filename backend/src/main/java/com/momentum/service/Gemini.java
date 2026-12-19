package com.momentum.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.momentum.config.AppSettings;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Minimal client for Gemini's generateContent REST API. */
@Component
public class Gemini {

    /** A failed call. {@code body} holds the error response text, when there was one. */
    public static class GeminiException extends Exception {
        public final String body;

        public GeminiException(String message, String body, Throwable cause) {
            super(message, cause);
            this.body = body;
        }
    }

    private static final Pattern FENCE = Pattern.compile("```(?:json)?\\s*([\\s\\S]*?)```");

    private final AppSettings settings;
    private final ObjectMapper mapper;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    public Gemini(AppSettings settings, ObjectMapper mapper) {
        this.settings = settings;
        this.mapper = mapper;
    }

    public boolean available() {
        return settings.hasGeminiKey();
    }

    /**
     * The model's reply text (all parts joined).
     *
     * @param system         system instruction, or null
     * @param jsonResponse   ask for a JSON reply
     * @param thinkingBudget 0 turns thinking off (much faster for small tasks); null leaves the default
     */
    public String generate(String system, String user, double temperature, boolean jsonResponse,
                           Integer thinkingBudget, double timeoutSeconds) throws GeminiException {
        ObjectNode body = mapper.createObjectNode();
        if (system != null) {
            body.putObject("systemInstruction").putArray("parts").addObject().put("text", system);
        }
        ObjectNode content = body.putArray("contents").addObject();
        content.put("role", "user");
        content.putArray("parts").addObject().put("text", user);
        ObjectNode config = body.putObject("generationConfig");
        config.put("temperature", temperature);
        if (jsonResponse) config.put("responseMimeType", "application/json");
        if (thinkingBudget != null) config.putObject("thinkingConfig").put("thinkingBudget", thinkingBudget);

        String base = settings.geminiBaseUrl.replaceAll("/+$", "");
        String url = base + "/v1beta/models/" + settings.geminiModel + ":generateContent?key="
                + URLEncoder.encode(settings.geminiApiKey, StandardCharsets.UTF_8);
        String responseText = null;
        try {
            HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofMillis((long) (timeoutSeconds * settings.geminiTimeoutScale * 1000)))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            responseText = response.body();
            if (response.statusCode() >= 400) {
                throw new GeminiException("Gemini answered " + response.statusCode(), responseText, null);
            }
            JsonNode candidates = mapper.readTree(responseText).path("candidates");
            if (!candidates.isArray() || candidates.isEmpty()) return "";
            JsonNode parts = candidates.get(0).path("content").path("parts");
            StringBuilder text = new StringBuilder();
            if (parts instanceof ArrayNode array) {
                for (JsonNode part : array) text.append(part.path("text").asText(""));
            }
            return text.toString().trim();
        } catch (GeminiException e) {
            throw e;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new GeminiException("Interrupted", null, e);
        } catch (IOException | RuntimeException e) {
            throw new GeminiException(String.valueOf(e.getMessage()), responseText, e);
        }
    }

    /** Parses a JSON reply, tolerating a ```json fence around it. */
    public JsonNode parseJson(String raw) throws GeminiException {
        String text = raw.strip();
        Matcher fence = FENCE.matcher(text);
        if (fence.find()) text = fence.group(1).strip();
        try {
            return mapper.readTree(text);
        } catch (IOException e) {
            throw new GeminiException("Reply was not JSON", raw, e);
        }
    }

    /** generate() with a JSON reply, parsed. */
    public JsonNode json(String system, String user, double temperature, Integer thinkingBudget,
                         double timeoutSeconds) throws GeminiException {
        return parseJson(generate(system, user, temperature, true, thinkingBudget, timeoutSeconds));
    }
}
