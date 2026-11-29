package com.dkp.usage.service;

import com.dkp.usage.dto.ContentDto;
import com.dkp.usage.dto.UsageHistoryResponse;
import com.dkp.usage.dto.UsageRecordRequest;
import com.dkp.usage.dto.UsageStatsResponse;
import com.dkp.usage.entity.ReadingHistory;
import com.dkp.usage.repository.ReadingHistoryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;

@Service
public class UsageService {

    private static final Logger log = LoggerFactory.getLogger(UsageService.class);

    private final ReadingHistoryRepository readingHistoryRepository;
    private final RestClient restClient;

    @Value("${content-service.url:http://localhost:8082}")
    private String contentServiceUrl;

    // In-memory cache of content metadata to minimize redundant HTTP roundtrips
    private final Map<Long, ContentDto> contentCache = new ConcurrentHashMap<>();

    public UsageService(ReadingHistoryRepository readingHistoryRepository, RestClient restClient) {
        this.readingHistoryRepository = readingHistoryRepository;
        this.restClient = restClient;
    }

    /**
     * Record user reading, viewing, or resource accessing activity.
     */
    public UsageHistoryResponse recordUsage(UsageRecordRequest request, Long authenticatedUserId) {
        String action = (request.getAction() != null && !request.getAction().isBlank())
                ? request.getAction().trim().toUpperCase()
                : "VIEWED";

        int duration = (request.getDuration() != null && request.getDuration() > 0)
                ? request.getDuration()
                : 1;

        ReadingHistory history = new ReadingHistory();
        history.setUserId(authenticatedUserId);
        history.setContentId(request.getContentId());
        history.setAction(action);
        history.setStartedAt(LocalDateTime.now());
        history.setLastAccessed(LocalDateTime.now());
        history.setDuration(duration);

        ReadingHistory saved = readingHistoryRepository.save(history);
        ContentDto content = fetchContentDetails(saved.getContentId());

        return mapToResponse(saved, content);
    }

    /**
     * Retrieve complete activity & reading history for a user.
     */
    public List<UsageHistoryResponse> getUserHistory(Long userId) {
        List<ReadingHistory> records = readingHistoryRepository.findByUserIdOrderByLastAccessedDesc(userId);
        return records.stream()
                .map(r -> mapToResponse(r, fetchContentDetails(r.getContentId())))
                .collect(Collectors.toList());
    }

    /**
     * Retrieve aggregated learning telemetry & stats for user dashboard.
     */
    public UsageStatsResponse getUserStats(Long userId) {
        List<UsageHistoryResponse> history = getUserHistory(userId);
        long totalSessions = history.size();
        long uniqueResources = readingHistoryRepository.countDistinctContentByUserId(userId);
        long totalMinutes = readingHistoryRepository.sumDurationByUserId(userId);

        List<UsageHistoryResponse> recent = history.stream().limit(5).collect(Collectors.toList());

        return new UsageStatsResponse(totalSessions, uniqueResources, totalMinutes, recent);
    }

    /**
     * Retrieve all usage records across the platform (for admin inspection).
     */
    public List<UsageHistoryResponse> getAllHistory() {
        return readingHistoryRepository.findAll().stream()
                .map(r -> mapToResponse(r, fetchContentDetails(r.getContentId())))
                .collect(Collectors.toList());
    }

    /**
     * Retrieve usage history for a specific content item (for instructor analytics).
     */
    public List<UsageHistoryResponse> getContentHistory(Long contentId) {
        List<ReadingHistory> records = readingHistoryRepository.findByContentIdOrderByLastAccessedDesc(contentId);
        ContentDto content = fetchContentDetails(contentId);
        return records.stream()
                .map(r -> mapToResponse(r, content))
                .collect(Collectors.toList());
    }

    /**
     * Retrieve platform-wide telemetry stats for Admin Dashboard.
     */
    public Map<String, Object> getPlatformStats() {
        List<ReadingHistory> all = readingHistoryRepository.findAll();
        long totalSessions = all.size();
        long totalMinutes = all.stream().mapToLong(ReadingHistory::getDuration).sum();
        long uniqueUsers = all.stream().map(ReadingHistory::getUserId).distinct().count();
        long uniqueResources = all.stream().map(ReadingHistory::getContentId).distinct().count();

        Map<String, Object> stats = new HashMap<>();
        stats.put("totalSessions", totalSessions);
        stats.put("totalMinutesRead", totalMinutes);
        stats.put("uniqueUsersActive", uniqueUsers);
        stats.put("uniqueResourcesRead", uniqueResources);
        return stats;
    }

    private ContentDto fetchContentDetails(Long contentId) {
        if (contentId == null) return null;
        if (contentCache.containsKey(contentId)) {
            return contentCache.get(contentId);
        }

        try {
            ContentDto content = restClient.get()
                    .uri(contentServiceUrl + "/api/content/{id}", contentId)
                    .retrieve()
                    .body(ContentDto.class);
            if (content != null) {
                contentCache.put(contentId, content);
            }
            return content;
        } catch (Exception e) {
            log.warn("Could not fetch metadata for content {}: {}", contentId, e.getMessage());
            return null;
        }
    }

    private UsageHistoryResponse mapToResponse(ReadingHistory record, ContentDto content) {
        String title = content != null ? content.getTitle() : "Resource #" + record.getContentId();
        String category = content != null ? content.getCategory() : "GENERAL";
        String contentType = content != null ? content.getContentType() : "ARTICLE";

        return new UsageHistoryResponse(
                record.getId(),
                record.getUserId(),
                record.getContentId(),
                title,
                category,
                contentType,
                record.getAction(),
                record.getStartedAt(),
                record.getLastAccessed(),
                record.getDuration()
        );
    }
}
