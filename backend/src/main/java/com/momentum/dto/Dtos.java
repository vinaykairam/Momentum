package com.momentum.dto;

import com.momentum.model.Item;
import com.momentum.model.ItemEffort;
import com.momentum.model.ItemImportance;
import com.momentum.model.ItemStatus;
import com.momentum.model.ItemType;
import com.momentum.model.MomentumState;
import com.momentum.model.Stream;
import com.momentum.model.StreamCategory;
import com.momentum.model.StreamType;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/** JSON response shapes. Field names become snake_case (see application.properties). */
public final class Dtos {

    private Dtos() {
    }

    public record StreamResponse(
            Long id,
            String name,
            String description,
            StreamCategory category,
            StreamType type,
            double priorityWeight,
            boolean active,
            Long parentId,
            double momentumScore,
            MomentumState momentumState,
            LocalDate lastActivityDate,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt) {

        public static StreamResponse of(Stream s) {
            return new StreamResponse(s.id, s.name, s.description, s.category, s.type, s.priorityWeight, s.active,
                    s.parentId, s.momentumScore, s.momentumState, s.lastActivityDate, s.createdAt, s.updatedAt);
        }
    }

    public record ItemResponse(
            Long id,
            Long streamId,
            String title,
            String description,
            String notes,
            String url,
            ItemType itemType,
            ItemStatus status,
            ItemImportance importance,
            ItemEffort effortEstimate,
            Integer estimatedDuration,
            int queuePosition,
            OffsetDateTime createdAt,
            OffsetDateTime updatedAt,
            OffsetDateTime lastAccessed,
            String firstStep,
            int skipCount,
            LocalDate snoozedUntil,
            List<Map<String, Object>> workoutPlan,
            List<Map<String, Object>> workoutLog) {

        public static ItemResponse of(Item i) {
            return new ItemResponse(i.id, i.streamId, i.title, i.description, i.notes, i.url, i.itemType, i.status,
                    i.importance, i.effortEstimate, i.estimatedDuration, i.queuePosition, i.createdAt, i.updatedAt,
                    i.lastAccessed, i.firstStep, i.skipCount, i.snoozedUntil, i.workoutPlan, i.workoutLog);
        }
    }

    public record FocusRecommendation(
            long streamId,
            String streamName,
            String parentStreamName,
            Long itemId,
            String action,
            Integer estimatedMinutes,
            double momentumScore,
            String momentumState,
            boolean recoveryMode,
            String firstStep,
            int skipCount) {
    }

    public record DailyFocusResponse(List<FocusRecommendation> recommendations, String generatedAt) {
    }

    public record DashboardResponse(List<FocusRecommendation> todaysFocus) {
    }

    public record CaptureResponse(long itemId, String title, String itemType, long streamId, String streamName) {
    }

    public record Flashcard(long itemId, String subject, int number, String topic, String idea, String completedAt) {
    }

    public record LessonRef(long id, String title) {
    }

    public record LabNeighbors(LessonRef previous, LessonRef next) {
    }

    public record StreamSuggestionOption(long streamId, String streamName, double confidence, String reason) {
    }

    public record StreamSuggestionResponse(
            String status,
            StreamSuggestionOption recommended,
            List<StreamSuggestionOption> options,
            String reasoning) {

        public static StreamSuggestionResponse unavailable(String reasoning) {
            return new StreamSuggestionResponse("unavailable", null, List.of(), reasoning);
        }
    }
}
