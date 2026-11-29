package com.dkp.access.service;

import com.dkp.access.dto.AccessCheckResponse;
import com.dkp.access.dto.AccessRequest;
import com.dkp.access.dto.AccessResponse;
import com.dkp.access.dto.ContentDto;
import com.dkp.access.entity.AccessPermission;
import com.dkp.access.exception.InvalidPermissionStateException;
import com.dkp.access.exception.ContentServiceUnavailableException;
import com.dkp.access.exception.ResourceNotFoundException;
import com.dkp.access.repository.AccessPermissionRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClient;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class AccessService {

    private final AccessPermissionRepository accessRepository;
    private final RestClient restClient;

    @Value("${content-service.url:http://localhost:8082}")
    private String contentServiceUrl;

    public AccessService(AccessPermissionRepository accessRepository, RestClient restClient) {
        this.accessRepository = accessRepository;
        this.restClient = restClient;
    }

    /**
     * Verify whether a user currently has active access to a specific resource.
     */
    public AccessCheckResponse checkAccess(Long userId, Long contentId, String jwt) {
        Optional<AccessPermission> opt = accessRepository.findByUserIdAndContentId(userId, contentId);

        if (opt.isPresent()) {
            AccessPermission permission = opt.get();
            if ("ACTIVE".equalsIgnoreCase(permission.getStatus())) {
                if (permission.getEndDate() != null && permission.getEndDate().isBefore(LocalDateTime.now())) {
                    AccessResponse expiredPermission = mapToResponse(permission);
                    expiredPermission.setStatus("EXPIRED");
                    return new AccessCheckResponse(
                            false, "EXPIRED", expiredPermission, "Access permission has expired");
                }
                return new AccessCheckResponse(true, "ACTIVE", mapToResponse(permission), "Access granted");
            } else if ("PENDING".equalsIgnoreCase(permission.getStatus())) {
                return new AccessCheckResponse(false, "PENDING", mapToResponse(permission), "Access request is pending approval");
            } else if ("REJECTED".equalsIgnoreCase(permission.getStatus())) {
                return new AccessCheckResponse(false, "REJECTED", mapToResponse(permission), "Access request was rejected");
            } else if ("REVOKED".equalsIgnoreCase(permission.getStatus())) {
                return new AccessCheckResponse(false, "REVOKED", mapToResponse(permission), "Access permission has been revoked");
            }
        }

        verifyContentExists(contentId, jwt);
        return new AccessCheckResponse(false, "DENIED", null, "Resource not accessible");
    }

    public boolean hasActivePermission(Long userId, Long contentId) {
        return accessRepository.findByUserIdAndContentId(userId, contentId)
                .filter(permission -> "ACTIVE".equalsIgnoreCase(permission.getStatus()))
                .filter(permission -> permission.getEndDate() == null
                        || !permission.getEndDate().isBefore(LocalDateTime.now()))
                .isPresent();
    }

    /**
     * Request access permission (status = PENDING).
     */
    public AccessResponse requestAccess(AccessRequest request, Long authenticatedUserId, String jwt) {
        requireContentExists(request.getContentId(), jwt);

        Optional<AccessPermission> existing = accessRepository.findByUserIdAndContentId(
                authenticatedUserId, request.getContentId()
        );

        AccessPermission permission;
        if (existing.isPresent()) {
            permission = existing.get();
            permission.setStatus("PENDING");
            permission.setAccessType(request.getAccessType() != null ? request.getAccessType() : "READ");
            permission.setStartDate(LocalDateTime.now());
        } else {
            permission = new AccessPermission();
            permission.setUserId(authenticatedUserId);
            permission.setContentId(request.getContentId());
            permission.setAccessType(request.getAccessType() != null ? request.getAccessType() : "READ");
            permission.setStartDate(LocalDateTime.now());
            permission.setStatus("PENDING");
        }

        AccessPermission saved = accessRepository.save(permission);
        return mapToResponse(saved);
    }

    /**
     * Grant or renew access permission for a user on a given resource.
     */
    public AccessResponse grantAccess(AccessRequest request, Long targetUserId, String jwt) {
        requireContentExists(request.getContentId(), jwt);

        Optional<AccessPermission> existing = accessRepository.findByUserIdAndContentId(
                targetUserId, request.getContentId()
        );

        AccessPermission permission;
        if (existing.isPresent()) {
            permission = existing.get();
            permission.setStatus("ACTIVE");
            permission.setAccessType(request.getAccessType() != null ? request.getAccessType() : "READ");
            permission.setStartDate(LocalDateTime.now());
            permission.setEndDate(null);
        } else {
            permission = new AccessPermission();
            permission.setUserId(targetUserId);
            permission.setContentId(request.getContentId());
            permission.setAccessType(request.getAccessType() != null ? request.getAccessType() : "READ");
            permission.setStartDate(LocalDateTime.now());
            permission.setStatus("ACTIVE");
        }

        AccessPermission saved = accessRepository.save(permission);
        return mapToResponse(saved);
    }

    /**
     * Approve a pending access permission.
     */
    public AccessResponse approveAccess(Long id) {
        AccessPermission permission = accessRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Access permission not found with id: " + id));
        requirePending(permission);
        permission.setStatus("ACTIVE");
        permission.setStartDate(LocalDateTime.now());
        permission.setEndDate(null);
        AccessPermission saved = accessRepository.save(permission);
        return mapToResponse(saved);
    }

    /**
     * Reject a pending access permission.
     */
    public AccessResponse rejectAccess(Long id) {
        AccessPermission permission = accessRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Access permission not found with id: " + id));
        requirePending(permission);
        permission.setStatus("REJECTED");
        AccessPermission saved = accessRepository.save(permission);
        return mapToResponse(saved);
    }

    /**
     * Get all access permissions for a specific user.
     */
    public List<AccessResponse> getUserPermissions(Long userId) {
        return accessRepository.findByUserId(userId).stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    /**
     * Get all permissions across the platform (for admin inspection).
     */
    public List<AccessResponse> getAllPermissions() {
        return accessRepository.findAll().stream()
                .map(this::mapToResponse)
                .collect(Collectors.toList());
    }

    /**
     * Revoke access permission by ID.
     */
    public void revokeAccess(Long id) {
        AccessPermission permission = accessRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Access permission not found with id: " + id));
        permission.setStatus("REVOKED");
        accessRepository.save(permission);
    }

    /**
     * Get statistics for Admin Dashboard.
     */
    public Map<String, Object> getAccessStats() {
        long totalPermissions = accessRepository.count();
        long activePermissions = accessRepository.countByStatus("ACTIVE");
        long pendingRequests = accessRepository.countByStatus("PENDING");

        Map<String, Object> stats = new HashMap<>();
        stats.put("totalPermissions", totalPermissions);
        stats.put("activePermissions", activePermissions);
        stats.put("pendingRequests", pendingRequests);
        return stats;
    }

    /**
     * Verify content existence via synchronous REST call to Content Service.
     */
    private boolean verifyContentExists(Long contentId, String jwt) {
        try {
            ContentDto content = restClient.get()
                    .uri(contentServiceUrl + "/api/content/{id}", contentId)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + jwt)
                    .retrieve()
                    .body(ContentDto.class);
            return content != null;
        } catch (HttpClientErrorException.NotFound exception) {
            return false;
        } catch (RestClientException exception) {
            throw new ContentServiceUnavailableException();
        }
    }

    private void requireContentExists(Long contentId, String jwt) {
        if (!verifyContentExists(contentId, jwt)) {
            throw new ResourceNotFoundException("Content not found");
        }
    }

    private void requirePending(AccessPermission permission) {
        if (!"PENDING".equalsIgnoreCase(permission.getStatus())) {
            throw new InvalidPermissionStateException();
        }
    }

    private AccessResponse mapToResponse(AccessPermission entity) {
        return new AccessResponse(
                entity.getId(),
                entity.getUserId(),
                entity.getContentId(),
                entity.getAccessType(),
                entity.getStartDate(),
                entity.getEndDate(),
                entity.getStatus()
        );
    }
}
