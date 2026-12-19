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

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/** A life area (e.g. Learn, Build). A stream may have one level of sub-streams; deleting it cascades in the DB. */
@Entity
@Table(name = "streams")
public class Stream {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    public Long id;

    public Long parentId;

    public String name;

    public String description;

    @Enumerated(EnumType.STRING)
    public StreamCategory category = StreamCategory.everyday;

    @Enumerated(EnumType.STRING)
    public StreamType type = StreamType.short_term;

    public double priorityWeight = 1.0;

    public boolean active = true;

    public double momentumScore = 50.0;

    @Enumerated(EnumType.STRING)
    public MomentumState momentumState = MomentumState.slowing;

    public LocalDate lastActivityDate;

    public OffsetDateTime createdAt;

    public OffsetDateTime updatedAt;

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
