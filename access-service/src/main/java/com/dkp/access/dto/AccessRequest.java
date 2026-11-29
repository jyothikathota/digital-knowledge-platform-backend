package com.dkp.access.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

public class AccessRequest {

    @NotNull(message = "User ID is required")
    @Positive(message = "User ID must be positive")
    private Long userId;

    @NotNull(message = "Content ID is required")
    @Positive(message = "Content ID must be positive")
    private Long contentId;

    private String accessType = "READ"; // READ or DOWNLOAD

    public AccessRequest() {
    }

    public AccessRequest(Long userId, Long contentId, String accessType) {
        this.userId = userId;
        this.contentId = contentId;
        this.accessType = accessType;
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

    public String getAccessType() {
        return accessType;
    }

    public void setAccessType(String accessType) {
        this.accessType = accessType;
    }
}
