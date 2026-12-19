package com.momentum;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.momentum.config.AppSettings;
import com.momentum.dto.Dtos.StreamSuggestionOption;
import com.momentum.service.TestAccess;
import com.momentum.web.Auth;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PureLogicTest {

    private Auth auth(String key) {
        AppSettings settings = new AppSettings();
        settings.secretKey = key;
        settings.allowedEmails = "Me@Example.com, other@example.com";
        return new Auth(settings, new ObjectMapper());
    }

    @Test
    void sessionTokensRoundTripAndRejectTampering() {
        Auth auth = auth("x".repeat(40));
        String token = auth.sign(Map.of("purpose", "session", "email", "me@example.com"), 60);
        assertEquals("me@example.com", auth.unsign(token, "session").path("email").asText());
        assertNull(auth.unsign(token, "state"), "wrong purpose");
        assertNull(auth.unsign(token + "x", "session"), "bad signature");
        assertNull(auth(("y".repeat(40))).unsign(token, "session"), "other key");
        assertNull(auth.unsign(auth.sign(Map.of("purpose", "session"), -5), "session"), "expired");
        assertTrue(auth.isAllowed(" me@example.com "));
        assertTrue(auth("dev-secret-change-in-production").secretKeyIsWeak());
    }

    @Test
    void safeNextBlocksOpenRedirects() {
        assertEquals("/items?x=1", Auth.safeNext("/items?x=1"));
        assertEquals("/", Auth.safeNext("//evil.com"));
        assertEquals("/", Auth.safeNext("https://evil.com"));
        assertEquals("/", Auth.safeNext("/\\evil.com"));
    }

    @Test
    void lessonSectionReadsTheIdea() {
        String lesson = "THE STORY\nNapier was tired.\n\nTHE IDEA\nLogs turn products into sums.\nSecond line.\n\nWORKED EXAMPLE\n2+2";
        assertEquals("Logs turn products into sums.\nSecond line.", TestAccess.lessonSection(lesson, "THE IDEA"));
        assertEquals("", TestAccess.lessonSection("no headings here", "THE IDEA"));
    }

    @Test
    void lessonTitlesParse() {
        assertEquals("Physics 3", TestAccess.parseTitle("Physics 3: Motion"));
        assertEquals("Math 7", TestAccess.parseTitle("Lesson 7: Fractions"));
        assertNull(TestAccess.parseTitle("Something else"));
    }

    @Test
    void workoutNumbersAndLogFormatting() {
        assertEquals("25", TestAccess.num(25.0));
        assertEquals("2.5", TestAccess.num(2.5));
        assertEquals("10", TestAccess.num(10));
        List<Map<String, Object>> log = List.of(
                Map.of("exercise", "Goblet squat", "sets", List.of(
                        Map.of("reps", 10.0, "weight", 25.0), Map.of("reps", 8.0, "weight", 25.0))),
                Map.of("exercise", "Side plank", "sets", List.of(Map.of("reps", 30.0))));
        assertEquals("Goblet squat: 10, 8 @ 25 lb; Side plank: 30 (bodyweight)", TestAccess.formatLog(log));
    }

    @Test
    void htmlRendering() {
        assertEquals("&lt;b&gt; &amp; &quot;q&quot; &#x27;", com.momentum.service.StaticHome.escape("<b> & \"q\" '"));
        assertEquals("<h3>THE IDEA</h3><p>Body\ntext</p>", TestAccess.renderTextBlock("THE IDEA\n\nBody\ntext"));
    }

    @Test
    void suggestionConfidence() {
        var strong = new StreamSuggestionOption(1, "Learn", 0.9, "fits");
        var weak = new StreamSuggestionOption(2, "Build", 0.85, "also fits");
        assertEquals("confident", TestAccess.buildResponse(List.of(strong), "").status());
        assertEquals("ambiguous", TestAccess.buildResponse(List.of(strong, weak), "").status());
        assertEquals("unavailable", TestAccess.buildResponse(List.of(), "").status());
        assertNotNull(TestAccess.buildResponse(List.of(strong), "").recommended());
    }
}
