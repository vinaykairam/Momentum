package com.momentum.model;

import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

/** Something queued in a stream: a task, link, Lab lesson, workout... */
@Entity
@Table(name = "items")
public class Item {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long streamId;

    public String title;

    public String description;

    public String notes;

    public String url;

    @Enumerated(EnumType.STRING)
    public ItemType itemType = ItemType.task;

    @Enumerated(EnumType.STRING)
    public ItemStatus status = ItemStatus.backlog;

    @Enumerated(EnumType.STRING)
    public ItemImportance importance = ItemImportance.medium;

    @Enumerated(EnumType.STRING)
    public ItemEffort effortEstimate = ItemEffort.medium;

    public Integer estimatedDuration;

    public int queuePosition = 0;

    public OffsetDateTime createdAt;

    public OffsetDateTime updatedAt;

    public OffsetDateTime lastAccessed;

    /** Smallest concrete action to get started (written by Gemini). */
    public String firstStep;

    /** Times this item was put off ("not today"); reset when you make progress. */
    public int skipCount = 0;

    /** Hidden from Today until this date. */
    public LocalDate snoozedUntil;

    /** Workouts only: [{name, sets, reps, weight_lb}] written by Gemini. */
    @JdbcTypeCode(SqlTypes.JSON)
    public List<Map<String, Object>> workoutPlan;

    /** Workouts only: [{exercise, sets: [{reps, weight}]}] entered after the workout (weight in lb). */
    @JdbcTypeCode(SqlTypes.JSON)
    public List<Map<String, Object>> workoutLog;

    @PrePersist
    void onCreate() {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (createdAt == null) createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = OffsetDateTime.now(ZoneOffset.UTC);
    }
}
