package com.momentum.service;

import com.momentum.config.AppSettings;
import com.momentum.config.Background;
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
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** One-off work when the app starts: optional demo data, default descriptions, the first Lab lesson. */
@Component
public class Startup {

    static final List<String> WORKOUT_SUB_STREAMS = List.of("Cardio", "5x5 Strong Lifts");

    static final Map<String, String> DEFAULT_STREAM_DESCRIPTIONS = Map.of(
            "Workout", "Exercise and training routines",
            "Cardio", "Running, dance, cycling, swimming, aerobics, and cardio fitness",
            "5x5 Strong Lifts", "Barbell strength training, squats, bench press, deadlifts, 5x5 program",
            "Study", "Courses, tutorials, technical learning, reading, certifications, lectures",
            "Garage Projects", "Woodworking, welding, DIY, tools, workshop builds, home projects");

    private final AppSettings settings;
    private final StreamRepository streams;
    private final ItemRepository items;
    private final MomentumEngine engine;
    private final GeniusLab lab;
    private final Background background;
    private final TransactionTemplate tx;

    public Startup(AppSettings settings, StreamRepository streams, ItemRepository items, MomentumEngine engine,
                   GeniusLab lab, Background background, TransactionTemplate tx) {
        this.settings = settings;
        this.streams = streams;
        this.items = items;
        this.engine = engine;
        this.lab = lab;
        this.background = background;
        this.tx = tx;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onReady() {
        tx.executeWithoutResult(status -> {
            if (settings.seedDemoData) seedDemoData();
            for (Stream stream : streams.findAll()) {
                if ((stream.description == null || stream.description.isEmpty())
                        && DEFAULT_STREAM_DESCRIPTIONS.containsKey(stream.name)) {
                    stream.description = DEFAULT_STREAM_DESCRIPTIONS.get(stream.name);
                }
            }
        });
        // Create the Lab stream and first lesson without blocking startup.
        // (Today's workout is written by WorkoutService's schedule.)
        background.run(lab::queueNextLesson);
    }

    private Stream stream(String name, Long parentId, StreamCategory category, StreamType type, double weight,
                          LocalDate lastActivity) {
        Stream s = new Stream();
        s.name = name;
        s.parentId = parentId;
        s.description = DEFAULT_STREAM_DESCRIPTIONS.get(name);
        s.category = category;
        s.type = type;
        s.priorityWeight = weight;
        s.lastActivityDate = lastActivity;
        return streams.saveAndFlush(s);
    }

    private void seedDemoData() {
        if (streams.count() > 0) return;
        LocalDate today = LocalDate.now();
        Stream workout = stream("Workout", null, StreamCategory.weekday, StreamType.short_term, 1.0, null);
        Stream study = stream("Study", null, StreamCategory.weekday, StreamType.long_term, 1.1, today.minusDays(5));
        Stream garage = stream("Garage Projects", null, StreamCategory.weekend, StreamType.long_term, 0.9, today.minusDays(24));
        Stream cardio = stream(WORKOUT_SUB_STREAMS.get(0), workout.id, workout.category, workout.type, workout.priorityWeight, today.minusDays(1));
        Stream lifts = stream(WORKOUT_SUB_STREAMS.get(1), workout.id, workout.category, workout.type, workout.priorityWeight, today.minusDays(2));

        record Demo(Stream stream, String title, ItemType type, ItemStatus status, int minutes) {
        }
        for (Demo d : List.of(
                new Demo(cardio, "30 Minute Run", ItemType.task, ItemStatus.next, 30),
                new Demo(lifts, "Squat / Bench / Rows", ItemType.task, ItemStatus.next, 60),
                new Demo(study, "Watch Kubernetes Lesson", ItemType.youtube, ItemStatus.next, 30),
                new Demo(garage, "Welding Cart — Install Wheels", ItemType.project, ItemStatus.active, 45))) {
            Item item = new Item();
            item.streamId = d.stream.id;
            item.title = d.title;
            item.itemType = d.type;
            item.status = d.status;
            item.importance = ItemImportance.high;
            item.effortEstimate = ItemEffort.medium;
            item.estimatedDuration = d.minutes;
            items.save(item);
        }
        engine.refreshAll();
    }
}
