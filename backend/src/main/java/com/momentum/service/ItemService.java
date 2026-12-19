package com.momentum.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.momentum.config.Background;
import com.momentum.dto.Dtos.ItemResponse;
import com.momentum.model.Item;
import com.momentum.model.ItemEffort;
import com.momentum.model.ItemImportance;
import com.momentum.model.ItemStatus;
import com.momentum.model.ItemType;
import com.momentum.model.Stream;
import com.momentum.repo.ItemRepository;
import com.momentum.repo.StreamRepository;
import com.momentum.web.ApiException;
import com.momentum.web.Body;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Item changes shared by the JSON API and the no-JS pages. */
@Service
public class ItemService {

    private final ItemRepository items;
    private final StreamRepository streams;
    private final ItemQueue queue;
    private final MomentumEngine engine;
    private final GeniusLab lab;
    private final ItemCoach coach;
    private final Background background;

    public ItemService(ItemRepository items, StreamRepository streams, ItemQueue queue, MomentumEngine engine,
                       GeniusLab lab, ItemCoach coach, Background background) {
        this.items = items;
        this.streams = streams;
        this.queue = queue;
        this.engine = engine;
        this.lab = lab;
        this.coach = coach;
        this.background = background;
    }

    public Item get(long id) {
        return items.findById(id).orElseThrow(() -> ApiException.notFound("Item not found"));
    }

    private Stream stream(long id) {
        return streams.findById(id).orElseThrow(() -> ApiException.notFound("Stream not found"));
    }

    private static LocalDate utcToday() {
        return OffsetDateTime.now(ZoneOffset.UTC).toLocalDate();
    }

    @Transactional(readOnly = true)
    public List<ItemResponse> list(Long streamId) {
        List<Item> found = streamId == null ? items.findAll() : items.findByStreamId(streamId);
        return found.stream().sorted(ItemQueue.ORDER).map(ItemResponse::of).toList();
    }

    @Transactional
    public ItemResponse create(Body body) {
        String title = body.str("title", 1, 500);
        if (title == null) throw ApiException.invalid("title: field required");
        Stream stream = stream(body.requiredId("stream_id"));

        Item item = new Item();
        item.streamId = stream.id;
        item.title = title;
        item.description = body.str("description");
        item.notes = body.str("notes");
        item.url = body.str("url");
        ItemType type = body.enumValue("item_type", ItemType.class);
        if (type != null) item.itemType = type;
        ItemStatus status = body.enumValue("status", ItemStatus.class);
        if (status != null) item.status = status;
        ItemImportance importance = body.enumValue("importance", ItemImportance.class);
        if (importance != null) item.importance = importance;
        ItemEffort effort = body.enumValue("effort_estimate", ItemEffort.class);
        if (effort != null) item.effortEstimate = effort;
        item.estimatedDuration = body.integer("estimated_duration", 1, null);
        item.queuePosition = queue.nextPosition(item.streamId, item.status);
        items.save(item);

        stream.lastActivityDate = utcToday();
        engine.refreshAll();
        return ItemResponse.of(item);
    }

    @Transactional
    public ItemResponse open(long id) {
        Item item = get(id);
        item.lastAccessed = OffsetDateTime.now(ZoneOffset.UTC);
        return ItemResponse.of(item);
    }

    /** PATCH: only fields present in the body change; a field sent as null is cleared. */
    @Transactional
    public ItemResponse update(long id, Body body) {
        Item item = get(id);
        Long newStreamId = body.id("stream_id");
        if (newStreamId != null) stream(newStreamId);

        ItemStatus previousStatus = item.status;
        if (body.has("stream_id") && newStreamId != null) item.streamId = newStreamId;
        if (body.has("title")) {
            String title = body.str("title", 1, 500);
            if (title == null) throw ApiException.invalid("title: must not be null");
            item.title = title;
        }
        if (body.has("description")) item.description = body.str("description");
        if (body.has("notes")) item.notes = body.str("notes");
        if (body.has("url")) item.url = body.str("url");
        if (body.has("item_type")) item.itemType = required(body.enumValue("item_type", ItemType.class), "item_type");
        if (body.has("status")) item.status = required(body.enumValue("status", ItemStatus.class), "status");
        if (body.has("importance")) item.importance = required(body.enumValue("importance", ItemImportance.class), "importance");
        if (body.has("effort_estimate")) item.effortEstimate = required(body.enumValue("effort_estimate", ItemEffort.class), "effort_estimate");
        if (body.has("estimated_duration")) item.estimatedDuration = body.integer("estimated_duration", 1, null);
        if (body.has("workout_log")) item.workoutLog = workoutLog(body.raw("workout_log"));

        if ((body.has("status") && item.status != previousStatus) || (body.has("stream_id") && newStreamId != null)) {
            item.queuePosition = queue.nextPosition(item.streamId, item.status);
        }

        streams.findById(item.streamId).ifPresent(stream -> {
            stream.lastActivityDate = utcToday();
            engine.refreshAll();
        });

        if (item.status == ItemStatus.completed && previousStatus != ItemStatus.completed && lab.isLabStream(item.streamId)) {
            background.run(lab::queueNextLesson);
        }
        return ItemResponse.of(item);
    }

    private static <T> T required(T value, String field) {
        if (value == null) throw ApiException.invalid(field + ": must not be null");
        return value;
    }

    /** Validates [{exercise, sets: [{reps, weight}]}] (reps or seconds; weight in lb, null for bodyweight). */
    static List<Map<String, Object>> workoutLog(JsonNode raw) {
        if (raw == null) return null;
        if (!raw.isArray() || raw.size() > 30) throw ApiException.invalid("workout_log: must be a list of at most 30 entries");
        List<Map<String, Object>> log = new ArrayList<>();
        for (JsonNode entry : raw) {
            String exercise = entry.path("exercise").isTextual() ? entry.path("exercise").asText() : null;
            if (exercise == null || exercise.isEmpty() || exercise.length() > 200) {
                throw ApiException.invalid("workout_log: each entry needs an exercise name (1-200 characters)");
            }
            JsonNode setsNode = entry.path("sets");
            if (setsNode.isMissingNode() || setsNode.isNull()) setsNode = null;
            if (setsNode != null && (!setsNode.isArray() || setsNode.size() > 20)) {
                throw ApiException.invalid("workout_log: sets must be a list of at most 20");
            }
            List<Map<String, Object>> sets = new ArrayList<>();
            if (setsNode != null) {
                for (JsonNode set : setsNode) {
                    Map<String, Object> clean = new LinkedHashMap<>();
                    clean.put("reps", nonNegative(set.get("reps"), "reps"));
                    clean.put("weight", nonNegative(set.get("weight"), "weight"));
                    sets.add(clean);
                }
            }
            Map<String, Object> clean = new LinkedHashMap<>();
            clean.put("exercise", exercise);
            clean.put("sets", sets);
            log.add(clean);
        }
        return log;
    }

    private static Double nonNegative(JsonNode value, String field) {
        if (value == null || value.isNull()) return null;
        if (!value.isNumber() || value.asDouble() < 0) throw ApiException.invalid("workout_log: " + field + " must be a number >= 0");
        return value.asDouble();
    }

    private void touchStream(long streamId) {
        streams.findById(streamId).ifPresent(stream -> stream.lastActivityDate = LocalDate.now());
        engine.refreshAll();
    }

    /** Writes a tiny first step for the item if it has none yet. */
    @Transactional
    public ItemResponse firstStep(long id) {
        Item item = get(id);
        if ((item.firstStep == null || item.firstStep.isEmpty()) && coach.wantsFirstStep(item)) {
            String step = coach.generateFirstStep(item);
            if (step != null) item.firstStep = step;
        }
        return ItemResponse.of(item);
    }

    /** Worked on it but not finished: counts as activity, rests until tomorrow, gets a fresh first step. */
    @Transactional
    public ItemResponse progress(long id, Body body) {
        Item item = get(id);
        if (body.has("notes")) {
            String notes = body.str("notes");
            if (notes != null) item.notes = notes.strip().isEmpty() ? null : notes.strip();
        }
        item.skipCount = 0;
        item.snoozedUntil = LocalDate.now().plusDays(1);
        item.lastAccessed = OffsetDateTime.now(ZoneOffset.UTC);
        touchStream(item.streamId);
        long itemId = item.id;
        background.run(() -> coach.fillFirstStep(itemId, true));
        return ItemResponse.of(item);
    }

    /** Not today: hides the item from Today for `days` and counts the skip. */
    @Transactional
    public ItemResponse snooze(long id, Body body) {
        Item item = get(id);
        Integer days = body.integer("days", 1, 60);
        String notes = body.str("notes");
        if (notes != null) item.notes = notes.strip().isEmpty() ? null : notes.strip();
        item.skipCount += 1;
        item.snoozedUntil = LocalDate.now().plusDays(days == null ? 1 : days);
        return ItemResponse.of(item);
    }

    /** Too big: Gemini breaks the item into 2-4 smaller steps that replace it in the queue. */
    @Transactional
    public List<ItemResponse> split(long id) {
        Item item = get(id);
        if (!ItemQueue.QUEUED.contains(item.status)) throw ApiException.badRequest("Only queued items can be split");
        if (lab.isLabStream(item.streamId)) throw ApiException.badRequest("Lab lessons can't be split");
        List<Item> created = coach.split(item);
        if (created == null) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Couldn't split this right now. Try again, or edit it by hand.");
        }
        item.queuePosition = queue.nextPosition(item.streamId, ItemStatus.archived);
        touchStream(item.streamId);
        // Only the step that will show on Today needs a first step straight away.
        long firstId = created.get(0).id;
        background.run(() -> coach.fillFirstStep(firstId, false));
        return created.stream().map(ItemResponse::of).toList();
    }

    @Transactional
    public ItemResponse reorder(long id, Body body) {
        String direction = body.str("direction");
        if (!"up".equals(direction) && !"down".equals(direction)) throw ApiException.invalid("direction: must be 'up' or 'down'");
        Item item = get(id);
        if (!ItemQueue.QUEUED.contains(item.status)) throw ApiException.badRequest("Only queued items can be reordered");
        queue.reorder(item, direction);
        return ItemResponse.of(item);
    }

    @Transactional
    public void delete(long id) {
        items.delete(get(id));
    }
}
