package com.dkp.usage.dto;

import java.time.LocalDateTime;

public class UsageHistoryResponse {

    private Long id;
    private Long userId;
    private Long contentId;
    private String contentTitle;
    private String contentCategory;
    private String contentType;
    private String action;
    private LocalDateTime startedAt;
    private LocalDateTime lastAccessed;
    private Integer duration;

    public UsageHistoryResponse() {
    }

    public UsageHistoryResponse(Long id, Long userId, Long contentId, String contentTitle, String contentCategory, String contentType, String action, LocalDateTime startedAt, LocalDateTime lastAccessed, Integer duration) {
        this.id = id;
        this.userId = userId;
        this.contentId = contentId;
        this.contentTitle = contentTitle;
        this.contentCategory = contentCategory;
        this.contentType = contentType;
        this.action = action;
        this.startedAt = startedAt;
        this.lastAccessed = lastAccessed;
        this.duration = duration;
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

    public String getContentTitle() {
        return contentTitle;
    }

    public void setContentTitle(String contentTitle) {
        this.contentTitle = contentTitle;
    }

    public String getContentCategory() {
        return contentCategory;
    }

    public void setContentCategory(String contentCategory) {
        this.contentCategory = contentCategory;
    }

    public String getContentType() {
        return contentType;
    }

    public void setContentType(String contentType) {
        this.contentType = contentType;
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
