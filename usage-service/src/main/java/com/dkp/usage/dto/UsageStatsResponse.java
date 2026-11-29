package com.dkp.usage.dto;

import java.util.List;

public class UsageStatsResponse {

    private long totalSessions;
    private long totalUniqueResources;
    private long totalMinutesRead;
    private List<UsageHistoryResponse> recentActivity;

    public UsageStatsResponse() {
    }

    public UsageStatsResponse(long totalSessions, long totalUniqueResources, long totalMinutesRead, List<UsageHistoryResponse> recentActivity) {
        this.totalSessions = totalSessions;
        this.totalUniqueResources = totalUniqueResources;
        this.totalMinutesRead = totalMinutesRead;
        this.recentActivity = recentActivity;
    }

    public long getTotalSessions() {
        return totalSessions;
    }

    public void setTotalSessions(long totalSessions) {
        this.totalSessions = totalSessions;
    }

    public long getTotalUniqueResources() {
        return totalUniqueResources;
    }

    public void setTotalUniqueResources(long totalUniqueResources) {
        this.totalUniqueResources = totalUniqueResources;
    }

    public long getTotalMinutesRead() {
        return totalMinutesRead;
    }

    public void setTotalMinutesRead(long totalMinutesRead) {
        this.totalMinutesRead = totalMinutesRead;
    }

    public List<UsageHistoryResponse> getRecentActivity() {
        return recentActivity;
    }

    public void setRecentActivity(List<UsageHistoryResponse> recentActivity) {
        this.recentActivity = recentActivity;
    }
}
