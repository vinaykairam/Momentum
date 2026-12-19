package com.momentum.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.momentum.model.Item;
import com.momentum.model.ItemEffort;
import com.momentum.model.ItemStatus;
import com.momentum.model.ItemType;
import com.momentum.repo.ItemRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.ArrayList;
import java.util.List;

/** Gemini helpers that make items easier to start: a tiny first step, or a split into smaller steps. */
@Service
public class ItemCoach {

    private static final Logger log = LoggerFactory.getLogger(ItemCoach.class);
    static final int FIRST_STEP_MINUTES = 10;

    private final ItemRepository items;
    private final GeniusLab lab;
    private final WorkoutService workout;
    private final Gemini gemini;
    private final TransactionTemplate tx;

    public ItemCoach(ItemRepository items, GeniusLab lab, WorkoutService workout, Gemini gemini, TransactionTemplate tx) {
        this.items = items;
        this.lab = lab;
        this.workout = workout;
        this.gemini = gemini;
        this.tx = tx;
    }

    private static String clip(String text, int max) {
        return text.length() > max ? text.substring(0, max) : text;
    }

    static String context(Item item) {
        List<String> lines = new ArrayList<>(List.of("Item: " + item.title));
        if (item.description != null && !item.description.isEmpty()) lines.add("Details: " + clip(item.description, 1500));
        if (item.url != null && !item.url.isEmpty()) lines.add("Link: " + item.url);
        if (item.notes != null && !item.notes.isEmpty()) lines.add("Progress notes so far: " + clip(item.notes, 1500));
        return String.join("\n", lines);
    }

    private JsonNode geminiJson(String system, String user) {
        if (!gemini.available()) return null;
        try {
            return gemini.json(system, user, 0.4, 0, 30.0);
        } catch (Gemini.GeminiException e) {
            log.warn("Item coach Gemini call failed: {}", e.getMessage());
            return null;
        }
    }

    public String generateFirstStep(Item item) {
        String system = "You help a procrastinating person get started. Given a task from their to-do list, reply with "
                + "the single smallest concrete physical action that starts it and takes under " + FIRST_STEP_MINUTES + " "
                + "minutes. Make it so easy it feels silly not to do it (open the file, put on shoes, watch the first "
                + "5 minutes, write one sentence). Imperative, at most 15 words, no preamble. If progress notes "
                + "exist, the step continues from where they left off. "
                + "Return JSON only: {\"first_step\": \"...\"}";
        JsonNode parsed = geminiJson(system, context(item));
        String step = parsed == null ? "" : parsed.path("first_step").asText("").strip();
        return step.isEmpty() ? null : clip(step, 300);
    }

    List<String> generateSplit(Item item) {
        String system = "You break a to-do item that feels too big into 2 to 4 smaller, concrete steps, in order. "
                + "Each step must be doable in one sitting of 30 minutes or less and be a clear action "
                + "(start with a verb), at most 12 words. Skip anything already done according to the "
                + "progress notes. Return JSON only: {\"steps\": [\"...\", \"...\"]}";
        JsonNode parsed = geminiJson(system, context(item));
        List<String> steps = new ArrayList<>();
        if (parsed != null) {
            for (JsonNode step : parsed.path("steps")) {
                String text = step.asText("").strip();
                if (!text.isEmpty()) steps.add(clip(text, 500));
                if (steps.size() >= 4) break;
            }
        }
        return steps;
    }

    public boolean wantsFirstStep(Item item) {
        return ItemQueue.QUEUED.contains(item.status)
                && !lab.isLabStream(item.streamId)
                && !workout.isWorkoutStream(item.streamId);
    }

    /** Background task: writes a first step for an item that has none (or replaces it when forced). */
    public void fillFirstStep(long itemId, boolean force) {
        Item snapshot = tx.execute(status -> items.findById(itemId)
                .filter(item -> wantsFirstStep(item) && (force || item.firstStep == null || item.firstStep.isEmpty()))
                .orElse(null));
        if (snapshot == null) return;
        // The Gemini call runs outside a transaction so it doesn't hold a DB connection.
        String step = generateFirstStep(snapshot);
        if (step == null) return;
        tx.executeWithoutResult(status -> items.findById(itemId).ifPresent(item -> item.firstStep = step));
    }

    /** Replaces the item with smaller steps at the same place in its queue. Null if Gemini is unavailable. */
    public List<Item> split(Item item) {
        List<String> steps = generateSplit(item);
        if (steps.size() < 2) return null;

        for (Item sibling : items.findByStreamIdAndStatus(item.streamId, item.status)) {
            if (sibling.queuePosition > item.queuePosition) sibling.queuePosition += steps.size() - 1;
        }
        List<Item> created = new ArrayList<>();
        for (int offset = 0; offset < steps.size(); offset++) {
            Item child = new Item();
            child.streamId = item.streamId;
            child.title = steps.get(offset);
            child.description = "Step " + (offset + 1) + " of " + steps.size() + " from: " + item.title;
            child.url = item.url;
            child.itemType = ItemType.task;
            child.status = item.status;
            child.importance = item.importance;
            child.effortEstimate = ItemEffort.small;
            child.estimatedDuration = 30;
            child.queuePosition = item.queuePosition + offset;
            created.add(items.save(child));
        }
        item.status = ItemStatus.archived;
        String note = "Split into: " + String.join("; ", steps);
        item.notes = item.notes != null && !item.notes.isEmpty() ? item.notes + "\n\n" + note : note;
        return created;
    }
}
