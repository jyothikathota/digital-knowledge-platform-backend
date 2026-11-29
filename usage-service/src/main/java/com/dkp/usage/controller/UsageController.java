package com.dkp.usage.controller;

import com.dkp.usage.dto.UsageHistoryResponse;
import com.dkp.usage.dto.UsageRecordRequest;
import com.dkp.usage.dto.UsageStatsResponse;
import com.dkp.usage.service.UsageService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/usage")
public class UsageController {

    private final UsageService usageService;

    public UsageController(UsageService usageService) {
        this.usageService = usageService;
    }

    /**
     * Record a user reading, viewing, or resource accessing event.
     */
    @PostMapping("/record")
    public ResponseEntity<UsageHistoryResponse> recordUsage(
            @Valid @RequestBody UsageRecordRequest request,
            Authentication authentication) {
        UsageHistoryResponse response = usageService.recordUsage(request, authenticatedUserId(authentication));
        return new ResponseEntity<>(response, HttpStatus.CREATED);
    }

    /**
     * Retrieve reading & access history for a specific user.
     */
    @GetMapping("/history/{userId}")
    public ResponseEntity<List<UsageHistoryResponse>> getUserHistory(
            @PathVariable("userId") Long requestedUserId,
            Authentication authentication) {
        return ResponseEntity.ok(usageService.getUserHistory(
                authorizedUserId(requestedUserId, authentication)));
    }

    /**
     * Retrieve learning engagement stats for a user (for dashboard).
     */
    @GetMapping("/stats/{userId}")
    public ResponseEntity<UsageStatsResponse> getUserStats(
            @PathVariable("userId") Long requestedUserId,
            Authentication authentication) {
        return ResponseEntity.ok(usageService.getUserStats(
                authorizedUserId(requestedUserId, authentication)));
    }

    /**
     * Retrieve all reading telemetry across all users (admin inspection).
     */
    @GetMapping
    public ResponseEntity<List<UsageHistoryResponse>> getAllHistory() {
        return ResponseEntity.ok(usageService.getAllHistory());
    }

    /**
     * Retrieve reading telemetry for a specific resource (instructor analytics).
     */
    @GetMapping("/content/{contentId}")
    public ResponseEntity<List<UsageHistoryResponse>> getContentHistory(@PathVariable("contentId") Long contentId) {
        return ResponseEntity.ok(usageService.getContentHistory(contentId));
    }

    /**
     * Retrieve platform-wide telemetry stats for Admin Dashboard.
     */
    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getPlatformStats() {
        return ResponseEntity.ok(usageService.getPlatformStats());
    }

    private long authenticatedUserId(Authentication authentication) {
        if (!(authentication instanceof JwtAuthenticationToken jwtAuthentication)) {
            throw new AccessDeniedException("Authenticated identity is unavailable");
        }
        Object userIdClaim = jwtAuthentication.getToken().getClaims().get("userId");
        if (!(userIdClaim instanceof Number userId) || userId.longValue() <= 0) {
            throw new AccessDeniedException("Authenticated identity is invalid");
        }
        return userId.longValue();
    }

    private long authorizedUserId(Long requestedUserId, Authentication authentication) {
        long authenticatedUserId = authenticatedUserId(authentication);
        if (requestedUserId == authenticatedUserId
                || authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_INSTRUCTOR".equals(authority.getAuthority())
                        || "ROLE_ADMIN".equals(authority.getAuthority()))) {
            return requestedUserId;
        }
        return authenticatedUserId;
    }
}
