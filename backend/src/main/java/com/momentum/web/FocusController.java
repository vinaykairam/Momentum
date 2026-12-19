package com.momentum.web;

import com.fasterxml.jackson.databind.JsonNode;
import com.momentum.config.AppSettings;
import com.momentum.dto.Dtos.CaptureResponse;
import com.momentum.dto.Dtos.DailyFocusResponse;
import com.momentum.dto.Dtos.DashboardResponse;
import com.momentum.dto.Dtos.Flashcard;
import com.momentum.dto.Dtos.StreamSuggestionResponse;
import com.momentum.service.CaptureService;
import com.momentum.service.GeniusLab;
import com.momentum.service.MomentumEngine;
import com.momentum.service.StreamClassifier;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

@RestController
public class FocusController {

    private final MomentumEngine engine;
    private final GeniusLab lab;
    private final StreamClassifier classifier;
    private final CaptureService capture;
    private final AppSettings settings;

    public FocusController(MomentumEngine engine, GeniusLab lab, StreamClassifier classifier, CaptureService capture,
                           AppSettings settings) {
        this.engine = engine;
        this.lab = lab;
        this.classifier = classifier;
        this.capture = capture;
        this.settings = settings;
    }

    @GetMapping("/health")
    public Map<String, String> health() {
        return Map.of("status", "ok", "app", settings.appName);
    }

    @GetMapping("/api/focus/today")
    public DailyFocusResponse today() {
        return new DailyFocusResponse(engine.dailyFocus(5), OffsetDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
    }

    @GetMapping("/api/dashboard")
    public DashboardResponse dashboard() {
        return new DashboardResponse(engine.dailyFocus(5));
    }

    /** A card for every completed Lab lesson, in every subject. */
    @GetMapping("/api/flashcards")
    public List<Flashcard> flashcards() {
        return lab.flashcards();
    }

    @PostMapping("/api/capture/suggest-stream")
    public StreamSuggestionResponse suggestStream(@RequestBody JsonNode json) {
        String content = new Body(json).str("content", 1, 8000);
        if (content == null) throw ApiException.invalid("content: field required");
        return classifier.suggest(content);
    }

    @PostMapping("/api/capture")
    @ResponseStatus(HttpStatus.CREATED)
    public CaptureResponse capture(@RequestBody JsonNode json) {
        Body body = new Body(json);
        String content = body.str("content", 1, Integer.MAX_VALUE);
        if (content == null) throw ApiException.invalid("content: field required");
        return capture.capture(content, body.requiredId("stream_id"));
    }
}
