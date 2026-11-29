package com.dkp.access.dto;

import java.time.LocalDateTime;

public class AccessResponse {

    private Long id;
    private Long userId;
    private Long contentId;
    private String accessType;
    private LocalDateTime startDate;
    private LocalDateTime endDate;
    private String status;

    public AccessResponse() {
    }

    public AccessResponse(Long id, Long userId, Long contentId, String accessType, LocalDateTime startDate, LocalDateTime endDate, String status) {
        this.id = id;
        this.userId = userId;
        this.contentId = contentId;
        this.accessType = accessType;
        this.startDate = startDate;
        this.endDate = endDate;
        this.status = status;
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

    public String getAccessType() {
        return accessType;
    }

    public void setAccessType(String accessType) {
        this.accessType = accessType;
    }

    public LocalDateTime getStartDate() {
        return startDate;
    }

    public void setStartDate(LocalDateTime startDate) {
        this.startDate = startDate;
    }

    public LocalDateTime getEndDate() {
        return endDate;
    }

    public void setEndDate(LocalDateTime endDate) {
        this.endDate = endDate;
    }

    public String getStatus() {
        return status;
    }

    public void setStatus(String status) {
        this.status = status;
    }
}
