package com.momentum.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.momentum.config.AppSettings;
import com.momentum.service.StaticHome;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Google sign-in routes (OAuth 2.0 authorization code flow). */
@RestController
@RequestMapping("/auth")
public class AuthController {

    private static final String GOOGLE_AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token";
    private static final Set<String> GOOGLE_ISSUERS = Set.of("accounts.google.com", "https://accounts.google.com");
    private static final int STATE_MAX_AGE = 10 * 60;
    private static final String RETRY = "<p><a href='/auth/login'>Try again</a></p>";

    private final Auth auth;
    private final AppSettings settings;
    private final ObjectMapper mapper;
    private final SecureRandom random = new SecureRandom();
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build();

    public AuthController(Auth auth, AppSettings settings, ObjectMapper mapper) {
        this.auth = auth;
        this.settings = settings;
        this.mapper = mapper;
    }

    private String redirectUri(HttpServletRequest request) {
        return auth.externalBaseUrl(request) + "/auth/callback";
    }

    private boolean secure(HttpServletRequest request) {
        return auth.externalBaseUrl(request).startsWith("https://");
    }

    private static ResponseEntity.BodyBuilder page(HttpStatus status) {
        return ResponseEntity.status(status).contentType(MediaType.TEXT_HTML);
    }

    private static String pageHtml(String title, String body) {
        String t = StaticHome.escape(title);
        return "<!doctype html><html lang='en'><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width, initial-scale=1'>"
                + "<title>" + t + " · Momentum</title>"
                + "<style>body{font-family:system-ui,sans-serif;max-width:28rem;margin:15vh auto;padding:0 1.5rem;"
                + "color:#222;line-height:1.5}a{color:inherit}</style></head><body>"
                + "<h1>" + t + "</h1>" + body + "</body></html>";
    }

    private static String cookie(String name, String value, long maxAge, boolean secure, String path) {
        return ResponseCookie.from(name, value).maxAge(maxAge).httpOnly(true).secure(secure)
                .sameSite("Lax").path(path).build().toString();
    }

    private static String deleteCookie(String name, String path) {
        return ResponseCookie.from(name, "").maxAge(0).path(path).build().toString();
    }

    private static String query(Map<String, String> params) {
        return params.entrySet().stream()
                .map(e -> e.getKey() + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    @GetMapping("/login")
    public ResponseEntity<String> login(HttpServletRequest request, @RequestParam(required = false) String next) {
        if (settings.googleClientId.isBlank() || settings.googleClientSecret.isBlank()) {
            return page(HttpStatus.SERVICE_UNAVAILABLE).body(pageHtml("Sign-in isn't set up",
                    "<p>Set <code>GOOGLE_CLIENT_ID</code> and <code>GOOGLE_CLIENT_SECRET</code> in "
                            + "<code>backend/.env</code> (see the README), or set <code>AUTH_ENABLED=false</code> "
                            + "for local use only.</p>"));
        }
        if (auth.secretKeyIsWeak()) {
            return page(HttpStatus.SERVICE_UNAVAILABLE).body(pageHtml("Sign-in isn't set up",
                    "<p>Set <code>SECRET_KEY</code> in <code>backend/.env</code> to a long random value, for example "
                            + "the output of <code>openssl rand -hex 32</code>.</p>"));
        }
        byte[] bytes = new byte[24];
        random.nextBytes(bytes);
        String state = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        Map<String, String> params = new LinkedHashMap<>();
        params.put("client_id", settings.googleClientId);
        params.put("redirect_uri", redirectUri(request));
        params.put("response_type", "code");
        params.put("scope", "openid email");
        params.put("state", state);
        params.put("prompt", "select_account");
        String stateToken = auth.sign(Map.of("purpose", "state", "state", state, "next", Auth.safeNext(next)), STATE_MAX_AGE);
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(GOOGLE_AUTH_URL + "?" + query(params)))
                .header(HttpHeaders.SET_COOKIE, cookie(Auth.STATE_COOKIE, stateToken, STATE_MAX_AGE, secure(request), "/auth"))
                .build();
    }

    @GetMapping("/callback")
    public ResponseEntity<String> callback(HttpServletRequest request,
                                           @RequestParam(required = false) String code,
                                           @RequestParam(required = false) String state,
                                           @RequestParam(required = false) String error) {
        JsonNode saved = auth.unsign(Auth.cookie(request, Auth.STATE_COOKIE), "state");
        if (error != null || code == null || state == null || saved == null
                || !MessageDigest.isEqual(saved.path("state").asText("").getBytes(StandardCharsets.UTF_8),
                state.getBytes(StandardCharsets.UTF_8))) {
            return page(HttpStatus.BAD_REQUEST).body(pageHtml("Sign-in didn't finish",
                    "<p>The sign-in request expired or was cancelled.</p>" + RETRY));
        }

        JsonNode claims;
        try {
            Map<String, String> form = new LinkedHashMap<>();
            form.put("code", code);
            form.put("client_id", settings.googleClientId);
            form.put("client_secret", settings.googleClientSecret);
            form.put("redirect_uri", redirectUri(request));
            form.put("grant_type", "authorization_code");
            HttpRequest tokenRequest = HttpRequest.newBuilder(URI.create(GOOGLE_TOKEN_URL))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(query(form)))
                    .build();
            HttpResponse<String> response = http.send(tokenRequest, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) throw new IllegalStateException("token endpoint " + response.statusCode());
            String idToken = mapper.readTree(response.body()).get("id_token").asText();
            // The token came straight from Google's token endpoint over TLS, so its signature
            // does not need checking here (Google's OpenID Connect docs allow this).
            claims = mapper.readTree(Base64.getUrlDecoder().decode(idToken.split("\\.")[1]));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return page(HttpStatus.BAD_GATEWAY).body(pageHtml("Sign-in didn't finish", "<p>Google didn't confirm the sign-in.</p>" + RETRY));
        } catch (Exception e) {
            return page(HttpStatus.BAD_GATEWAY).body(pageHtml("Sign-in didn't finish", "<p>Google didn't confirm the sign-in.</p>" + RETRY));
        }

        String email = claims.path("email").asText(null);
        JsonNode verified = claims.path("email_verified");
        boolean emailVerified = verified.isBoolean() ? verified.asBoolean() : "true".equalsIgnoreCase(verified.asText());
        if (!settings.googleClientId.equals(claims.path("aud").asText())
                || !GOOGLE_ISSUERS.contains(claims.path("iss").asText())
                || !emailVerified
                || !auth.isAllowed(email)) {
            String shown = StaticHome.escape(email != null ? email : "This account");
            return page(HttpStatus.FORBIDDEN)
                    .header(HttpHeaders.SET_COOKIE, deleteCookie(Auth.STATE_COOKIE, "/auth"))
                    .body(pageHtml("Not allowed", "<p>" + shown + " doesn't have access to this Momentum.</p>"
                            + "<p><a href='/auth/login'>Use a different Google account</a></p>"));
        }

        long maxAge = settings.sessionDays * 24L * 60 * 60;
        String next = saved.path("next").asText("");
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(URI.create(next.isEmpty() ? "/" : next))
                .header(HttpHeaders.SET_COOKIE, cookie(Auth.SESSION_COOKIE,
                        auth.sign(Map.of("purpose", "session", "email", email.toLowerCase()), maxAge),
                        maxAge, secure(request), "/"))
                .header(HttpHeaders.SET_COOKIE, deleteCookie(Auth.STATE_COOKIE, "/auth"))
                .build();
    }

    @GetMapping("/logout")
    public ResponseEntity<String> logout() {
        return page(HttpStatus.OK)
                .header(HttpHeaders.SET_COOKIE, deleteCookie(Auth.SESSION_COOKIE, "/"))
                .body(pageHtml("Signed out", "<p><a href='/auth/login'>Sign in again</a></p>"));
    }

    /** Used by nginx auth_request: 204 when signed in, 401 otherwise. */
    @GetMapping("/check")
    public ResponseEntity<Void> check(HttpServletRequest request) {
        boolean ok = !settings.authEnabled || auth.currentEmail(request) != null;
        return ResponseEntity.status(ok ? HttpStatus.NO_CONTENT : HttpStatus.UNAUTHORIZED).build();
    }

    @GetMapping("/me")
    public ResponseEntity<Map<String, Object>> me(HttpServletRequest request) {
        String email = auth.currentEmail(request);
        if (settings.authEnabled && email == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("detail", "Not signed in"));
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("email", email);
        body.put("auth_enabled", settings.authEnabled);
        return ResponseEntity.ok(body);
    }
}
