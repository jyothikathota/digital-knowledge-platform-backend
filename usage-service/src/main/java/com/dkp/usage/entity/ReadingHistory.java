package com.dkp.usage.entity;

import jakarta.persistence.*;
import java.time.LocalDateTime;

@Entity
@Table(name = "reading_history")
public class ReadingHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "content_id", nullable = false)
    private Long contentId;

    @Column(name = "action", nullable = false, length = 50)
    private String action; // VIEWED, READ, ACCESSED, DOWNLOAD

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt;

    @Column(name = "last_accessed", nullable = false)
    private LocalDateTime lastAccessed;

    @Column(name = "duration", nullable = false)
    private Integer duration; // in minutes

    public ReadingHistory() {
    }

    public ReadingHistory(Long id, Long userId, Long contentId, String action, LocalDateTime startedAt, LocalDateTime lastAccessed, Integer duration) {
        this.id = id;
        this.userId = userId;
        this.contentId = contentId;
        this.action = action;
        this.startedAt = startedAt;
        this.lastAccessed = lastAccessed;
        this.duration = duration;
    }

    @PrePersist
    public void prePersist() {
        LocalDateTime now = LocalDateTime.now();
        if (this.startedAt == null) {
            this.startedAt = now;
        }
        if (this.lastAccessed == null) {
            this.lastAccessed = now;
        }
        if (this.action == null || this.action.isBlank()) {
            this.action = "VIEWED";
        }
        if (this.duration == null) {
            this.duration = 1;
        }
    }

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public Long getUserId() {
        return userId;
    }

    public void setUserId(Long userId) {
        this.userId = userId;
    }

    public Long getContentId() {
        return contentId;
    }

    public void setContentId(Long contentId) {
        this.contentId = contentId;
    }

    public String getAction() {
        return action;
    }

    public void setAction(String action) {
        this.action = action;
    }

    public LocalDateTime getStartedAt() {
        return startedAt;
    }

    public void setStartedAt(LocalDateTime startedAt) {
        this.startedAt = startedAt;
    }

    public LocalDateTime getLastAccessed() {
        return lastAccessed;
    }

    public void setLastAccessed(LocalDateTime lastAccessed) {
        this.lastAccessed = lastAccessed;
    }

    public Integer getDuration() {
        return duration;
    }

    public void setDuration(Integer duration) {
        this.duration = duration;
    }
}
