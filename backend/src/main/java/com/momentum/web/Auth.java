package com.momentum.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.momentum.config.AppSettings;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Map;
import java.util.Set;

/** Google sign-in: signed session cookies (HS256 JWTs) and the email allowlist. */
@Component
public class Auth {

    public static final String SESSION_COOKIE = "momentum_session";
    public static final String STATE_COOKIE = "momentum_oauth_state";
    private static final Set<String> KNOWN_DEFAULT_KEYS = Set.of("change-me-in-production", "dev-secret-change-in-production");
    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64D = Base64.getUrlDecoder();
    private static final String HEADER = B64.encodeToString("{\"alg\":\"HS256\",\"typ\":\"JWT\"}".getBytes(StandardCharsets.UTF_8));

    private final AppSettings settings;
    private final ObjectMapper mapper;

    public Auth(AppSettings settings, ObjectMapper mapper) {
        this.settings = settings;
        this.mapper = mapper;
    }

    /** Sessions are signed with SECRET_KEY, so a default or short key would let anyone forge one. */
    public boolean secretKeyIsWeak() {
        return KNOWN_DEFAULT_KEYS.contains(settings.secretKey) || settings.secretKey.length() < 32;
    }

    public boolean isAllowed(String email) {
        return email != null && !email.isBlank() && settings.allowedEmailSet().contains(email.strip().toLowerCase());
    }

    private byte[] hmac(String data) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(settings.secretKey.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public String sign(Map<String, String> claims, long maxAgeSeconds) {
        long now = System.currentTimeMillis() / 1000;
        ObjectNode payload = mapper.createObjectNode();
        claims.forEach(payload::put);
        payload.put("iat", now);
        payload.put("exp", now + maxAgeSeconds);
        String body = HEADER + "." + B64.encodeToString(payload.toString().getBytes(StandardCharsets.UTF_8));
        return body + "." + B64.encodeToString(hmac(body));
    }

    /** The token's claims if it is validly signed, unexpired and made for {@code purpose}; else null. */
    public JsonNode unsign(String token, String purpose) {
        if (token == null || token.isEmpty()) return null;
        String[] parts = token.split("\\.");
        if (parts.length != 3) return null;
        try {
            JsonNode header = mapper.readTree(B64D.decode(parts[0]));
            if (!"HS256".equals(header.path("alg").asText())) return null;
            byte[] expected = hmac(parts[0] + "." + parts[1]);
            if (!MessageDigest.isEqual(expected, B64D.decode(parts[2]))) return null;
            JsonNode claims = mapper.readTree(B64D.decode(parts[1]));
            if (claims.has("exp") && claims.get("exp").asLong() < System.currentTimeMillis() / 1000) return null;
            return purpose.equals(claims.path("purpose").asText(null)) ? claims : null;
        } catch (Exception e) {
            return null;
        }
    }

    public static String cookie(HttpServletRequest request, String name) {
        if (request.getCookies() == null) return null;
        for (Cookie c : request.getCookies()) {
            if (name.equals(c.getName())) return c.getValue();
        }
        return null;
    }

    /** The signed-in email, or null. Re-checks the allowlist so removing someone takes effect at once. */
    public String currentEmail(HttpServletRequest request) {
        if (secretKeyIsWeak()) return null;
        JsonNode claims = unsign(cookie(request, SESSION_COOKIE), "session");
        if (claims == null) return null;
        String email = claims.path("email").asText(null);
        return isAllowed(email) ? email : null;
    }

    public static boolean isPublicPath(String path) {
        return path.equals("/health") || path.startsWith("/auth/");
    }

    public boolean isAuthorized(HttpServletRequest request) {
        return !settings.authEnabled || isPublicPath(request.getRequestURI()) || currentEmail(request) != null;
    }

    /** The URL the browser used to reach the app, for the Google redirect URI. */
    public String externalBaseUrl(HttpServletRequest request) {
        if (settings.publicUrl != null && !settings.publicUrl.isBlank()) return settings.publicUrl.replaceAll("/+$", "");
        String proto = request.getHeader("X-Forwarded-Proto");
        proto = (proto == null || proto.isBlank() ? request.getScheme() : proto).split(",")[0].strip();
        String host = request.getHeader("X-Forwarded-Host");
        if (host == null || host.isBlank()) host = request.getHeader("Host");
        if (host == null || host.isBlank()) host = request.getServerName() + ":" + request.getServerPort();
        return proto + "://" + host.split(",")[0].strip();
    }

    /** Only same-site relative paths after sign-in (no open redirects). */
    public static String safeNext(String target) {
        if (target == null || !target.startsWith("/") || target.startsWith("//") || target.contains("\\")) return "/";
        return target;
    }
}
