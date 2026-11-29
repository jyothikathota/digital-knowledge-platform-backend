package com.dkp.usage.dto;

import jakarta.validation.constraints.NotNull;

public class UsageRecordRequest {

    private Long userId;

    @NotNull(message = "Content ID is required")
    private Long contentId;

    private String action = "VIEWED"; // VIEWED, READ, ACCESSED, DOWNLOAD

    private Integer duration = 1; // in minutes

    public UsageRecordRequest() {
    }

    public UsageRecordRequest(Long userId, Long contentId, String action, Integer duration) {
        this.userId = userId;
        this.contentId = contentId;
        this.action = action;
        this.duration = duration;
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

    public Integer getDuration() {
        return duration;
    }

    public void setDuration(Integer duration) {
        this.duration = duration;
    }
}
