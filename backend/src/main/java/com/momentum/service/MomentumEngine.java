package com.momentum.service;

import com.momentum.dto.Dtos.FocusRecommendation;
import com.momentum.model.Item;
import com.momentum.model.ItemEffort;
import com.momentum.model.ItemStatus;
import com.momentum.model.MomentumState;
import com.momentum.model.Stream;
import com.momentum.model.StreamCategory;
import com.momentum.repo.ItemRepository;
import com.momentum.repo.StreamRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Momentum scores per stream, and the Today list built from them. */
@Service
public class MomentumEngine {

    private final StreamRepository streams;
    private final ItemRepository items;

    public MomentumEngine(StreamRepository streams, ItemRepository items) {
        this.streams = streams;
        this.items = items;
    }

    public static Map<Long, Stream> byId(List<Stream> list) {
        return list.stream().collect(Collectors.toMap(s -> s.id, Function.identity()));
    }

    static StreamCategory effectiveCategory(Stream stream, Map<Long, Stream> byId) {
        if (stream.parentId != null && byId.containsKey(stream.parentId)) {
            return byId.get(stream.parentId).category;
        }
        return stream.category;
    }

    /** Weekday streams Mon–Fri; weekend streams Sat–Sun; everyday streams always. */
    static List<Stream> relevantToday(List<Stream> list, LocalDate day) {
        Map<Long, Stream> byId = byId(list);
        boolean weekend = day.getDayOfWeek() == DayOfWeek.SATURDAY || day.getDayOfWeek() == DayOfWeek.SUNDAY;
        return list.stream().filter(stream -> {
            StreamCategory category = effectiveCategory(stream, byId);
            if (category == StreamCategory.everyday || category == StreamCategory.custom) return true;
            return weekend ? category == StreamCategory.weekend : category == StreamCategory.weekday;
        }).toList();
    }

    /** Leaf streams, plus parents that hold queued items of their own (e.g. Learn, which also contains Lab). */
    private List<Stream> focusable(List<Stream> candidates, List<Stream> all) {
        Set<Long> parents = all.stream().map(s -> s.parentId).filter(id -> id != null).collect(Collectors.toSet());
        return candidates.stream()
                .filter(s -> !parents.contains(s.id) || items.existsByStreamIdAndStatusIn(s.id, ItemQueue.QUEUED))
                .toList();
    }

    /** Stream name and its parent's name (or null). */
    public static String[] displayName(Stream stream, Map<Long, Stream> byId) {
        if (stream.parentId != null && byId.containsKey(stream.parentId)) {
            return new String[]{stream.name, byId.get(stream.parentId).name};
        }
        return new String[]{stream.name, null};
    }

    /** "Parent · Child", or just the name. */
    public static String label(Stream stream, Map<Long, Stream> byId) {
        String[] names = displayName(stream, byId);
        return names[1] != null ? names[1] + " · " + names[0] : names[0];
    }

    static MomentumState scoreToState(double score) {
        if (score >= 80) return MomentumState.thriving;
        if (score >= 60) return MomentumState.healthy;
        if (score >= 40) return MomentumState.slowing;
        if (score >= 20) return MomentumState.neglected;
        return MomentumState.critical;
    }

    static double round1(double value) {
        return Math.round(value * 10.0) / 10.0;
    }

    /** Score from recent activity, open items and completions. */
    double computeScore(Stream stream) {
        double base = 50.0;
        if (stream.lastActivityDate != null) {
            long daysSince = ChronoUnit.DAYS.between(stream.lastActivityDate, LocalDate.now());
            double decay = Math.max(0, 100 - daysSince * 4);
            base = decay * 0.6 + base * 0.4;
        }
        long open = items.countByStreamIdAndStatusIn(stream.id, Set.of(ItemStatus.active, ItemStatus.next));
        long completed = items.countByStreamIdAndStatus(stream.id, ItemStatus.completed);
        double engagement = Math.min(20, open * 5 + completed * 2);
        double score = Math.min(100.0, Math.max(0.0, base * 0.7 + engagement + stream.priorityWeight * 3));
        return round1(score);
    }

    /** Recomputes every active stream; a parent averages its children (and its own items, if any). */
    @Transactional
    public void refreshAll() {
        List<Stream> active = streams.findByActiveTrue();
        Map<Long, List<Stream>> children = new HashMap<>();
        for (Stream s : active) {
            if (s.parentId != null) children.computeIfAbsent(s.parentId, k -> new ArrayList<>()).add(s);
        }
        for (Stream s : active) {
            if (s.parentId == null) updateNode(s, children);
        }
    }

    private void updateNode(Stream stream, Map<Long, List<Stream>> childrenByParent) {
        List<Stream> children = childrenByParent.getOrDefault(stream.id, List.of());
        if (children.isEmpty()) {
            stream.momentumScore = computeScore(stream);
            stream.momentumState = scoreToState(stream.momentumScore);
            return;
        }
        List<Double> scores = new ArrayList<>();
        for (Stream child : children) {
            updateNode(child, childrenByParent);
            scores.add(child.momentumScore);
        }
        // A parent can hold items of its own alongside sub-streams; count it like one more child.
        boolean ownItems = items.existsByStreamId(stream.id);
        if (ownItems) scores.add(computeScore(stream));
        stream.momentumScore = round1(scores.stream().mapToDouble(Double::doubleValue).sum() / scores.size());
        stream.momentumState = scoreToState(stream.momentumScore);
        List<LocalDate> dates = new ArrayList<>(children.stream().map(c -> c.lastActivityDate).filter(d -> d != null).toList());
        if (ownItems && stream.lastActivityDate != null) dates.add(stream.lastActivityDate);
        dates.stream().max(Comparator.naturalOrder()).ifPresent(d -> stream.lastActivityDate = d);
    }

    /** Top queued, not-snoozed item for the stream, in Items page order. */
    private Optional<Item> pickActionItem(Stream stream) {
        LocalDate today = LocalDate.now();
        return items.findByStreamIdAndStatusIn(stream.id, ItemQueue.QUEUED).stream()
                .filter(i -> i.snoozedUntil == null || !i.snoozedUntil.isAfter(today))
                .min(ItemQueue.ORDER);
    }

    private static int effortMinutes(Item item) {
        return switch (item.effortEstimate) {
            case tiny -> 15;
            case small -> 30;
            case medium -> 45;
            case large -> 90;
        };
    }

    /** Up to one queued item per stream, across today's focusable streams, weakest momentum first. */
    @Transactional
    public List<FocusRecommendation> dailyFocus(int maxItems) {
        List<Stream> active = streams.findByActiveTrue();
        refreshAll();
        Map<Long, Stream> byId = byId(active);
        List<Stream> sorted = focusable(relevantToday(active, LocalDate.now()), active).stream()
                .sorted(Comparator.comparingDouble((Stream s) -> s.momentumScore)
                        .thenComparing(s -> -s.priorityWeight))
                .toList();

        List<FocusRecommendation> result = new ArrayList<>();
        for (Stream stream : sorted) {
            if (result.size() >= maxItems) break;
            Optional<Item> found = pickActionItem(stream);
            if (found.isEmpty()) continue;
            Item item = found.get();
            boolean recovery = stream.momentumScore < 20;
            int minutes;
            if (recovery) {
                // The item's 10-minute first step is the low-pressure way in, so keep the plain title.
                minutes = item.effortEstimate == ItemEffort.tiny && item.estimatedDuration != null
                        ? item.estimatedDuration : 15;
            } else {
                minutes = item.estimatedDuration != null ? item.estimatedDuration : effortMinutes(item);
            }
            String[] names = displayName(stream, byId);
            result.add(new FocusRecommendation(stream.id, names[0], names[1], item.id, item.title, minutes,
                    stream.momentumScore, stream.momentumState.name(), recovery, item.firstStep, item.skipCount));
        }
        return result;
    }
}
