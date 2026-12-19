package com.momentum.config;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** Settings from environment variables (backend/.env), with the same names the Python backend used. */
@Component
public class AppSettings {

    @Value("${APP_NAME:Momentum}")
    public String appName;

    @Value("${SECRET_KEY:change-me-in-production}")
    public String secretKey;

    /** JSON list, e.g. ["http://localhost:8080"]. */
    @Value("${CORS_ORIGINS:[\"http://localhost:5173\",\"http://localhost:3000\"]}")
    public String corsOriginsJson;

    @Value("${SEED_DEMO_DATA:false}")
    public boolean seedDemoData;

    @Value("${GEMINI_API_KEY:}")
    public String geminiApiKey;

    @Value("${GEMINI_MODEL:gemini-3.5-flash}")
    public String geminiModel;

    /** Point at a Gemini-compatible server instead of Google. */
    @Value("${GEMINI_BASE_URL:https://generativelanguage.googleapis.com}")
    public String geminiBaseUrl;

    /** Multiplies every Gemini request timeout. */
    @Value("${GEMINI_TIMEOUT_SCALE:1}")
    public double geminiTimeoutScale;

    /** When true, every page and API call needs a signed-in Google account on the allowlist. */
    @Value("${AUTH_ENABLED:true}")
    public boolean authEnabled;

    @Value("${GOOGLE_CLIENT_ID:}")
    public String googleClientId;

    @Value("${GOOGLE_CLIENT_SECRET:}")
    public String googleClientSecret;

    /** Comma-separated emails that may sign in. Empty means nobody can. */
    @Value("${ALLOWED_EMAILS:}")
    public String allowedEmails;

    /** The address people use to reach the app; optional (otherwise taken from the request). */
    @Value("${PUBLIC_URL:}")
    public String publicUrl;

    @Value("${SESSION_DAYS:30}")
    public int sessionDays;

    public boolean hasGeminiKey() {
        return geminiApiKey != null && !geminiApiKey.isBlank();
    }

    public List<String> corsOrigins() {
        try {
            return new ObjectMapper().readValue(corsOriginsJson, new TypeReference<List<String>>() { });
        } catch (Exception e) {
            return Arrays.stream(corsOriginsJson.split(",")).map(String::trim).filter(s -> !s.isEmpty()).toList();
        }
    }

    public Set<String> allowedEmailSet() {
        return Arrays.stream(allowedEmails.split(","))
                .map(e -> e.trim().toLowerCase())
                .filter(e -> !e.isEmpty())
                .collect(Collectors.toSet());
    }
}
