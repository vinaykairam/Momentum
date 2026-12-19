package com.momentum.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.momentum.model.Item;
import com.momentum.model.ItemEffort;
import com.momentum.model.ItemImportance;
import com.momentum.model.ItemStatus;
import com.momentum.model.ItemType;
import com.momentum.model.Stream;
import com.momentum.model.StreamCategory;
import com.momentum.model.StreamType;
import com.momentum.repo.ItemRepository;
import com.momentum.repo.StreamRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Workout: a stream with one AI-written workout per day, so there's nothing to plan.
 *
 * <p>Every day the app writes that day's workout (30-40 minutes, strength and mobility, no cardio)
 * as an Item in the "Workout" stream. A workout that isn't done stays until it is: the next one is
 * only written on a day after the last one was completed. Gemini sees recent workouts, the reps and
 * weights logged for each set, and the notes written on them, so it rotates muscle groups,
 * progresses from real numbers and backs off when something hurts. It progresses from calisthenics
 * to dumbbells to the barbell as workouts get completed.
 *
 * <p>The stream description holds the trainee profile (injuries, equipment) and is passed to
 * Gemini as-is, so editing it on the Streams page changes future workouts.
 */
@Service
public class WorkoutService {

    private static final Logger log = LoggerFactory.getLogger(WorkoutService.class);

    public static final String STREAM_NAME = "Workout";
    static final String DEFAULT_PROFILE =
            "Daily 30-40 minute strength workout. Back injury and several other injuries, so every "
                    + "exercise has to be mindful and joint-friendly (list specific injuries here to tailor it). "
                    + "No cardio: gets that from walking the dogs. Equipment: 300 lb barbell plate set, squat rack, "
                    + "and 2 dumbbell handles that share the plates with the barbell. Started with calisthenics.";
    static final String FALLBACK_PREFIX = "Today's workout could not be written";

    private static final String PHASE_1 = "Phase 1, calisthenics: bodyweight exercises only, with easier and harder versions. Priorities "
            + "are learning to brace and keep a neutral spine, core stability (the McGill big 3: curl-up, side "
            + "plank, bird dog), glute and hip strength, and mobility.";
    private static final String PHASE_2 = "Phase 2, adding dumbbells: keep the bodyweight base and add light dumbbell work (rows, presses, "
            + "goblet squats, split squats, carries). Choose loads that leave 3 or more reps in reserve.";
    private static final String PHASE_3 = "Phase 3, adding the barbell: keep dumbbell and bodyweight work, and add barbell lifts in the "
            + "rack with the safety pins set, using back-friendly versions (e.g. box squat to the pins, floor "
            + "press, rack pulls from the pins, light Romanian deadlifts, rows). Progress load slowly and "
            + "conservatively; technique over weight, always 2 or more reps in reserve.";

    private static final DateTimeFormatter HISTORY_DAY = DateTimeFormatter.ofPattern("EEE MMM dd", Locale.US);
    private static final DateTimeFormatter PROMPT_DAY = DateTimeFormatter.ofPattern("EEEE, MMMM dd", Locale.US);

    record Generated(String focus, String workout, List<Map<String, Object>> plan) {
    }

    private final ReentrantLock lock = new ReentrantLock();
    private final StreamRepository streams;
    private final ItemRepository items;
    private final ItemQueue queue;
    private final Gemini gemini;
    private final TransactionTemplate tx;

    public WorkoutService(StreamRepository streams, ItemRepository items, ItemQueue queue, Gemini gemini, TransactionTemplate tx) {
        this.streams = streams;
        this.items = items;
        this.queue = queue;
        this.gemini = gemini;
        this.tx = tx;
    }

    static String phase(int completed) {
        if (completed < 20) return PHASE_1;
        if (completed < 50) return PHASE_2;
        return PHASE_3;
    }

    /** The local calendar date of a stored timestamp (the container's TZ decides "today"). */
    static LocalDate localDate(OffsetDateTime value) {
        return value == null ? null : value.atZoneSameInstant(ZoneId.systemDefault()).toLocalDate();
    }

    Stream getOrCreateStream() {
        return streams.findFirstByNameOrderByIdAsc(STREAM_NAME).orElseGet(() -> {
            Stream stream = new Stream();
            stream.name = STREAM_NAME;
            stream.description = DEFAULT_PROFILE;
            stream.category = StreamCategory.everyday;
            stream.type = StreamType.long_term;
            stream.priorityWeight = 1.0;
            return streams.saveAndFlush(stream);
        });
    }

    public boolean isWorkoutStream(Long streamId) {
        return streamId != null && streams.findById(streamId).map(s -> STREAM_NAME.equals(s.name)).orElse(false);
    }

    /** Numbers as Python's "{:g}" wrote them: 25.0 -> "25", 2.5 -> "2.5". */
    static String num(Object value) {
        if (value instanceof Number n) {
            BigDecimal d = new BigDecimal(n.toString()).stripTrailingZeros();
            return d.scale() < 0 ? d.setScale(0).toPlainString() : d.toPlainString();
        }
        return String.valueOf(value);
    }

    private static boolean truthy(Object value) {
        if (value == null) return false;
        if (value instanceof Number n) return n.doubleValue() != 0;
        if (value instanceof String s) return !s.isEmpty();
        return true;
    }

    /** e.g. "Goblet squat: 10, 10, 8 @ 25 lb; Side plank: 30, 30 (bodyweight)". */
    @SuppressWarnings("unchecked")
    static String formatLog(List<Map<String, Object>> logEntries) {
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> entry : logEntries) {
            Object rawSets = entry.get("sets");
            List<Map<String, Object>> sets = new ArrayList<>();
            if (rawSets instanceof List<?> list) {
                for (Object s : list) {
                    if (s instanceof Map<?, ?> m && (m.get("reps") != null || m.get("weight") != null)) {
                        sets.add((Map<String, Object>) m);
                    }
                }
            }
            if (sets.isEmpty()) continue;
            List<String> reps = sets.stream().map(s -> s.get("reps") != null ? num(s.get("reps")) : "?").toList();
            Set<String> weights = new TreeSet<>();
            for (Map<String, Object> s : sets) if (truthy(s.get("weight"))) weights.add(num(s.get("weight")));
            String load = weights.isEmpty() ? " (bodyweight)" : " @ " + String.join("/", weights) + " lb";
            parts.add(entry.getOrDefault("exercise", "?") + ": " + String.join(", ", reps) + load);
        }
        return String.join("; ", parts);
    }

    static String formatPlan(List<Map<String, Object>> plan) {
        List<String> parts = new ArrayList<>();
        for (Map<String, Object> ex : plan) {
            String load = truthy(ex.get("weight_lb")) ? " @ " + num(ex.get("weight_lb")) + " lb" : "";
            parts.add(ex.getOrDefault("name", "?") + " " + num(ex.getOrDefault("sets", "?")) + "x"
                    + ex.getOrDefault("reps", "?") + load);
        }
        return String.join("; ", parts);
    }

    static List<String> historyLines(List<Item> workouts) {
        List<Item> sorted = workouts.stream().sorted(Comparator.comparing(i -> i.id)).toList();
        List<Item> recent = sorted.subList(Math.max(0, sorted.size() - 10), sorted.size());
        List<String> lines = new ArrayList<>();
        for (int index = 0; index < recent.size(); index++) {
            Item item = recent.get(index);
            LocalDate day = localDate(item.createdAt);
            String state = item.status == ItemStatus.completed ? "done" : "skipped";
            String line = day != null
                    ? "- " + HISTORY_DAY.format(day) + ": " + item.title + " (" + state + ")"
                    : "- " + item.title + " (" + state + ")";
            boolean detailed = index >= recent.size() - 6; // full numbers for the last 6 only
            String logged = detailed && item.workoutLog != null ? formatLog(item.workoutLog) : "";
            if (!logged.isEmpty()) {
                line += ". Logged sets (reps or seconds per set): " + logged;
            } else if (detailed && state.equals("done") && item.workoutPlan != null && !item.workoutPlan.isEmpty()) {
                line += ". Planned (no log entered): " + formatPlan(item.workoutPlan);
            }
            if (item.notes != null && !item.notes.isEmpty()) {
                String notes = item.notes.strip();
                line += ". Their notes: " + (notes.length() > 400 ? notes.substring(0, 400) : notes);
            }
            lines.add(line);
        }
        return lines;
    }

    static List<Map<String, Object>> cleanPlan(JsonNode raw) {
        List<Map<String, Object>> plan = new ArrayList<>();
        if (raw == null || !raw.isArray()) return plan;
        for (JsonNode ex : raw) {
            if (!ex.isObject()) continue;
            String name = ex.path("name").isValueNode() ? ex.path("name").asText().strip() : "";
            if (name.isEmpty()) continue;
            int sets = 3;
            JsonNode setsNode = ex.get("sets");
            if (setsNode != null && setsNode.isNumber()) {
                sets = setsNode.asInt() == 0 ? 3 : setsNode.asInt();
            } else if (setsNode != null && setsNode.isTextual()) {
                try {
                    sets = Integer.parseInt(setsNode.asText().strip());
                } catch (NumberFormatException ignored) {
                    sets = 3;
                }
            }
            sets = Math.max(1, Math.min(10, sets));
            JsonNode repsNode = ex.get("reps");
            String reps = repsNode == null || repsNode.isNull() ? "" : repsNode.isNumber() ? num(repsNode.numberValue()) : repsNode.asText();
            reps = reps.strip();
            JsonNode weight = ex.get("weight_lb");
            Map<String, Object> clean = new LinkedHashMap<>();
            clean.put("name", name.length() > 120 ? name.substring(0, 120) : name);
            clean.put("sets", sets);
            clean.put("reps", reps.length() > 30 ? reps.substring(0, 30) : reps);
            clean.put("weight_lb", weight != null && weight.isNumber() && weight.asDouble() > 0 ? weight.numberValue() : null);
            plan.add(clean);
            if (plan.size() >= 12) break;
        }
        return plan;
    }

    private JsonNode geminiJson(String system, String prompt) {
        if (!gemini.available()) return null;
        try {
            return gemini.json(system, prompt, 0.6, null, 90.0);
        } catch (Gemini.GeminiException e) {
            log.warn("Workout Gemini call failed: {}", e.getMessage());
            return null;
        }
    }

    Generated generate(String profile, int completed, List<String> history, LocalDate today) {
        if (!gemini.available()) return null;
        String system = "You are a careful strength coach and physical therapist writing today's workout for one "
                + "trainee who has injuries. Safety comes first: a workout that's a bit too easy is fine, one "
                + "that flares up an injury is not.";
        String prompt = "Write the workout for " + PROMPT_DAY.format(today) + ".\n\n"
                + "Trainee profile (their own words): " + profile + "\n\n"
                + "They have completed " + completed + " workouts so far. Current stage: " + phase(completed) + "\n\n"
                + "Recent workouts, oldest first:\n"
                + (history.isEmpty() ? "- none yet: this is the first one, keep it gentle" : String.join("\n", history))
                + "\n\nRules:\n"
                + "- 30 to 40 minutes total, including a 5 minute warm-up and a short cool-down.\n"
                + "- They train every day, so rotate the emphasis (for example upper-body push, upper-body pull, "
                + "legs and hips, core and mobility) and don't hit the same muscles hard on back-to-back days.\n"
                + "- No cardio or conditioning, no jumping, no running: they get cardio from walking their dogs.\n"
                + "- Back-friendly: neutral spine, brace before every rep, no loaded spinal flexion (no sit-ups, "
                + "crunches, good mornings or toe-touches under load), no ballistic or jerky movements, controlled "
                + "tempo. Prefer exercises that train the core to resist movement.\n"
                + "- If their notes mention pain, soreness or a flare-up, make today gentler and avoid that area.\n"
                + "- For every exercise give sets, reps (or seconds), rest, one short form cue, and an easier "
                + "option for a bad day.\n"
                + "- If weights are used: the barbell and the 2 dumbbell handles share one plate set, so pick "
                + "loads that don't need constant plate swapping, say the total weight per dumbbell or bar, and "
                + "say to start lighter than they think.\n"
                + "- Stop any exercise that causes sharp, pinching or radiating pain (normal muscle effort is ok).\n"
                + "- Progress from the logged numbers: keep a core set of exercises coming back each week so "
                + "progress is measurable. When they hit every target rep at a load and their notes are fine, add "
                + "1-2 reps, a harder variation, or the smallest weight jump; if they fell short or noted pain, "
                + "repeat or reduce. Without logs, progress cautiously.\n\n"
                + "Reply with JSON: {\"focus\": \"<2-6 word emphasis, e.g. Pull + core stability>\", "
                + "\"workout\": \"<the workout as plain text>\", "
                + "\"exercises\": [{\"name\": \"<exercise>\", \"sets\": <number>, \"reps\": \"<target, e.g. 8-10 or 30 s>\", "
                + "\"weight_lb\": <number per dumbbell or total bar weight, or null for bodyweight>}]} "
                + "where exercises lists only the main WORKOUT section exercises (not warm-up or cool-down), "
                + "in order, matching the text exactly: weight_lb is the weight written in that exercise's line, "
                + "or null when the line names no weight.\n\n"
                + "Format of the workout text: short and scannable, like a gym whiteboard. No paragraphs, no intro, "
                + "no motivation, no explanations, no markdown symbols like # or *. Sections WARM-UP, WORKOUT, "
                + "COOL-DOWN, each name in capitals on its own line, then one line per exercise, for example:\n"
                + "WORKOUT\n"
                + "1. Goblet squat - 3 x 8-10 @ 25 lb, rest 90 s. Chest up, sit back. Easier: box squat\n"
                + "2. Side plank - 3 x 20-30 s per side, rest 45 s. Straight line. Easier: from knees\n"
                + "Warm-up and cool-down lines are just the move and the time or reps. End with one line: "
                + "Stop if sharp or radiating pain.";
        JsonNode data = geminiJson(system, prompt);
        if (data == null || !data.isObject()) return null;
        String focus = data.path("focus").asText("").strip();
        if (focus.length() > 80) focus = focus.substring(0, 80);
        String text = data.path("workout").asText("").strip();
        List<Map<String, Object>> plan = cleanPlan(data.get("exercises"));
        if (text.isEmpty()) return null;
        return new Generated(focus.isEmpty() ? "Full body" : focus, text, plan.isEmpty() ? null : plan);
    }

    /** Exercise list for a workout written before plans existed. */
    List<Map<String, Object>> extractPlan(String text) {
        JsonNode data = geminiJson("You extract structured data from workout descriptions.",
                "List the main WORKOUT section exercises (not warm-up or cool-down) in this workout, in order. "
                        + "Reply with JSON: {\"exercises\": [{\"name\": \"<exercise>\", \"sets\": <number>, "
                        + "\"reps\": \"<target, e.g. 8-10 or 30 s>\", \"weight_lb\": <number or null>}]}\n\n" + text);
        List<Map<String, Object>> plan = data != null && data.isObject() ? cleanPlan(data.get("exercises")) : List.of();
        return plan.isEmpty() ? null : plan;
    }

    /** Checks for a new day every 15 minutes (and once at startup). */
    @Scheduled(initialDelay = 5_000, fixedDelay = 15 * 60 * 1000)
    public void dailyCheck() {
        ensureTodaysWorkout();
    }

    /**
     * Makes sure there's a workout to do. Safe to call repeatedly. An unfinished workout is kept
     * (never skipped). A new one is written only when the last workout was completed on an earlier
     * day, so there's at most one new workout per day.
     */
    public void ensureTodaysWorkout() {
        lock.lock();
        try {
            tx.executeWithoutResult(status -> ensureInTx());
        } catch (Exception e) {
            log.error("Creating today's workout failed", e);
        } finally {
            lock.unlock();
        }
    }

    private void ensureInTx() {
        Stream stream = getOrCreateStream();
        LocalDate today = LocalDate.now();
        String profile = stream.description == null || stream.description.isEmpty() ? DEFAULT_PROFILE : stream.description;
        List<Item> workouts = items.findByStreamId(stream.id);
        Set<ItemStatus> done = Set.of(ItemStatus.completed, ItemStatus.archived);
        List<Item> pending = workouts.stream().filter(w -> !done.contains(w.status)).toList();
        List<Item> completed = workouts.stream().filter(w -> w.status == ItemStatus.completed).toList();
        List<String> history = historyLines(workouts.stream().filter(w -> done.contains(w.status)).toList());

        if (!pending.isEmpty()) {
            for (Item item : pending) {
                String description = item.description == null ? "" : item.description;
                if (description.startsWith(FALLBACK_PREFIX)) {
                    // Written while Gemini was unavailable: try again.
                    Generated result = generate(profile, completed.size(), history, today);
                    if (result != null) {
                        item.title = result.focus();
                        item.description = result.workout();
                        item.workoutPlan = result.plan();
                    }
                } else if ((item.workoutPlan == null || item.workoutPlan.isEmpty()) && !description.isEmpty()) {
                    item.workoutPlan = extractPlan(description);
                }
            }
            return;
        }

        if (completed.stream().anyMatch(w -> today.equals(localDate(w.updatedAt)))) {
            return; // today's workout is done; the next one comes tomorrow
        }

        Generated result = generate(profile, completed.size(), history, today);
        Item item = new Item();
        item.streamId = stream.id;
        if (result != null) {
            item.title = result.focus();
            item.description = result.workout();
            item.workoutPlan = result.plan();
        } else {
            item.title = "Bodyweight basics";
            item.description = FALLBACK_PREFIX + " automatically (Gemini unavailable); the app will retry.\n\n"
                    + "Until then, a gentle routine: 5 minutes of easy mobility, then 3 rounds of "
                    + "10 bird dogs per side, 20-30 second side planks per side, 10 glute bridges, "
                    + "8-10 incline push-ups against a bench or the rack, and 10 bodyweight box squats. "
                    + "Stop anything that causes sharp or radiating pain.";
        }
        item.itemType = ItemType.task;
        item.status = ItemStatus.next;
        item.importance = ItemImportance.high;
        item.effortEstimate = ItemEffort.medium;
        item.estimatedDuration = 35;
        item.queuePosition = queue.nextPosition(stream.id, ItemStatus.next);
        items.save(item);
    }
}
