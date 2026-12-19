package com.momentum.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.momentum.config.AppSettings;
import com.momentum.dto.Dtos.StreamSuggestionOption;
import com.momentum.dto.Dtos.StreamSuggestionResponse;
import com.momentum.model.Item;
import com.momentum.model.Stream;
import com.momentum.repo.ItemRepository;
import com.momentum.repo.StreamRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Suggests which stream a capture belongs in: Gemini first, keyword matching as a fallback. */
@Service
public class StreamClassifier {

    private static final double CONFIDENT_THRESHOLD = 0.78;
    private static final double AMBIGUOUS_MARGIN = 0.12;
    private static final int MAX_OPTIONS = 4;
    private static final Pattern WORD = Pattern.compile("\\w+", Pattern.UNICODE_CHARACTER_CLASS);

    record StreamContext(long streamId, String label, String name, String description, String category,
                         String type, List<String> recentItems) {
    }

    private final StreamRepository streams;
    private final ItemRepository items;
    private final GeniusLab lab;
    private final WorkoutService workout;
    private final UrlMetadata urls;
    private final Gemini gemini;
    private final AppSettings settings;

    public StreamClassifier(StreamRepository streams, ItemRepository items, GeniusLab lab, WorkoutService workout,
                            UrlMetadata urls, Gemini gemini, AppSettings settings) {
        this.streams = streams;
        this.items = items;
        this.lab = lab;
        this.workout = workout;
        this.urls = urls;
        this.gemini = gemini;
        this.settings = settings;
    }

    private List<StreamContext> contexts(List<Stream> list) {
        Map<Long, Stream> byId = MomentumEngine.byId(streams.findAll());
        return list.stream().map(s -> new StreamContext(
                s.id,
                MomentumEngine.label(s, byId),
                s.name,
                s.description == null ? "" : s.description.strip(),
                s.category.name(),
                s.type.name(),
                items.findTop3ByStreamIdOrderByCreatedAtDesc(s.id).stream().map(i -> i.title).toList()
        )).toList();
    }

    private static String catalog(List<StreamContext> contexts) {
        List<String> blocks = new ArrayList<>();
        for (StreamContext c : contexts) {
            List<String> lines = new ArrayList<>(List.of(
                    "id: " + c.streamId, "label: " + c.label, "name: " + c.name,
                    "category: " + c.category, "type: " + c.type));
            if (!c.description.isEmpty()) lines.add("description: " + c.description);
            if (!c.recentItems.isEmpty()) lines.add("recent_items: " + String.join(", ", c.recentItems));
            blocks.add(String.join("\n", lines));
        }
        return String.join("\n\n", blocks);
    }

    private static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        Matcher m = WORD.matcher(text);
        while (m.find()) out.add(m.group());
        return out;
    }

    static List<StreamSuggestionOption> heuristic(String content, List<StreamContext> contexts) {
        String text = content.toLowerCase(Locale.ROOT);
        List<String> captureWords = words(text).stream().filter(w -> w.length() > 2).toList();
        Set<String> captureSet = new HashSet<>(captureWords);
        record Scored(double score, StreamContext ctx) {
        }
        List<Scored> scored = new ArrayList<>();
        for (StreamContext c : contexts) {
            List<String> parts = new ArrayList<>(List.of(c.name, c.label, c.description));
            parts.addAll(c.recentItems);
            String haystack = String.join(" ", parts).toLowerCase(Locale.ROOT);
            Set<String> hayWords = new HashSet<>(words(haystack));

            Set<String> common = new HashSet<>(captureSet);
            common.retainAll(hayWords);
            int hits = common.size();
            hits += (int) captureWords.stream().filter(haystack::contains).count();
            hits += (int) hayWords.stream().filter(w -> w.length() > 3 && text.contains(w)).count();
            if (hits == 0) continue;
            scored.add(new Scored(Math.min(0.5 + hits * 0.1, 0.9), c));
        }
        return scored.stream()
                .sorted(Comparator.comparingDouble(Scored::score).reversed())
                .limit(MAX_OPTIONS)
                .map(s -> new StreamSuggestionOption(s.ctx.streamId, s.ctx.label, Math.round(s.score * 100) / 100.0,
                        "Matched keywords related to " + s.ctx.label))
                .toList();
    }

    private List<StreamSuggestionOption> callGemini(String content, List<StreamContext> contexts) throws Gemini.GeminiException {
        String system = "You classify captured tasks into life streams. "
                + "Return JSON only with shape: "
                + "{\"rankings\":[{\"stream_id\":number,\"confidence\":0-1,\"reason\":\"short\"}]}. "
                + "Use only stream ids from the catalog. Prefer sub-streams over parents when both fit. "
                + "Order rankings by confidence descending.";
        String user = "Streams catalog:\n\n" + catalog(contexts) + "\n\nCapture:\n" + content.strip();
        // Flash models think by default (thousands of tokens, 10s+ per call). Picking a stream doesn't need it.
        JsonNode parsed = gemini.json(system, user, 0.2, 0, 30.0);
        Map<Long, String> labels = new HashMap<>();
        contexts.forEach(c -> labels.put(c.streamId, c.label));
        List<StreamSuggestionOption> options = new ArrayList<>();
        for (JsonNode row : parsed.path("rankings")) {
            long id = row.path("stream_id").asLong(-1);
            if (!labels.containsKey(id)) continue;
            double confidence = Math.max(0.0, Math.min(row.path("confidence").asDouble(0), 1.0));
            String reason = row.path("reason").asText("").strip();
            options.add(new StreamSuggestionOption(id, labels.get(id), Math.round(confidence * 100) / 100.0,
                    reason.isEmpty() ? "Best match for this capture" : reason));
            if (options.size() >= MAX_OPTIONS) break;
        }
        return options;
    }

    static StreamSuggestionResponse buildResponse(List<StreamSuggestionOption> options, String reasoning) {
        if (options.isEmpty()) {
            return StreamSuggestionResponse.unavailable(
                    reasoning.isEmpty() ? "Could not suggest a stream. Pick one manually." : reasoning);
        }
        StreamSuggestionOption top = options.get(0);
        double second = options.size() > 1 ? options.get(1).confidence() : 0.0;
        boolean ambiguous = top.confidence() < CONFIDENT_THRESHOLD
                || (second != 0.0 && top.confidence() - second < AMBIGUOUS_MARGIN);
        String why = reasoning.isEmpty() ? top.reason() : reasoning;
        if (ambiguous) return new StreamSuggestionResponse("ambiguous", top, options, why);
        return new StreamSuggestionResponse("confident", top, List.of(top), why);
    }

    @Transactional(readOnly = true)
    public StreamSuggestionResponse suggest(String content) {
        // Lab lessons and workouts are written by the app, never captured.
        List<Stream> candidates = streams.findByActiveTrueOrderByNameAsc().stream()
                .filter(s -> !lab.isLabStream(s.id) && !workout.isWorkoutStream(s.id))
                .toList();
        if (candidates.isEmpty()) return StreamSuggestionResponse.unavailable("Add a stream before capturing items.");

        List<StreamContext> contexts = contexts(candidates);
        if (candidates.size() == 1) {
            StreamContext c = contexts.get(0);
            StreamSuggestionOption only = new StreamSuggestionOption(c.streamId, c.label, 1.0, "Only active stream");
            return new StreamSuggestionResponse("confident", only, List.of(only), only.reason());
        }

        String enriched = urls.enrich(content);
        List<StreamSuggestionOption> options = List.of();
        String failure = null;
        if (gemini.available()) {
            try {
                options = callGemini(enriched, contexts);
            } catch (Gemini.GeminiException e) {
                failure = e.body != null ? e.body.substring(0, Math.min(200, e.body.length())) : e.getMessage();
            } catch (RuntimeException e) {
                failure = e.getMessage();
            }
        }
        if (!options.isEmpty()) return buildResponse(options, options.get(0).reason());

        options = heuristic(enriched, contexts);
        String reasoning;
        if (!options.isEmpty()) {
            reasoning = "";
        } else if (!gemini.available()) {
            reasoning = "Keyword match (set GEMINI_API_KEY for smarter suggestions).";
        } else if (failure != null && failure.toLowerCase(Locale.ROOT).contains("no longer available")) {
            reasoning = "Model '" + settings.geminiModel + "' is retired for your API key. "
                    + "Set GEMINI_MODEL=gemini-3.5-flash in backend/.env and restart.";
        } else {
            reasoning = "AI suggestion failed; using keyword match.";
        }
        return buildResponse(options, reasoning);
    }
}
