package com.dkp.access.controller;

import com.dkp.access.dto.AccessCheckResponse;
import com.dkp.access.dto.AccessRequest;
import com.dkp.access.dto.AccessResponse;
import com.dkp.access.dto.PermissionCheckResponse;
import com.dkp.access.service.AccessService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/access")
@Validated
public class AccessController {

    private final AccessService accessService;

    public AccessController(AccessService accessService) {
        this.accessService = accessService;
    }

    /**
     * Request access to a resource (status = PENDING).
     */
    @PostMapping("/request")
    public ResponseEntity<AccessResponse> requestAccess(
            @Valid @RequestBody AccessRequest request,
            Authentication authentication) {
        long userId = authenticatedUserId(authentication);
        requireOwnUser(request.getUserId(), userId);
        AccessResponse response = accessService.requestAccess(request, userId, tokenValue(authentication));
        return new ResponseEntity<>(response, HttpStatus.CREATED);
    }

    /**
     * Grant or update resource access permission directly.
     */
    @PostMapping("/grant")
    public ResponseEntity<AccessResponse> grantAccess(
            @Valid @RequestBody AccessRequest request,
            Authentication authentication) {
        requireAdminOrInstructor(authentication);
        authenticatedUserId(authentication);
        AccessResponse response = accessService.grantAccess(
                request,
                request.getUserId(),
                tokenValue(authentication)
        );
        return new ResponseEntity<>(response, HttpStatus.CREATED);
    }

    /**
     * Approve a pending access request (Admin/Instructor).
     */
    @PutMapping("/approve/{id}")
    public ResponseEntity<AccessResponse> approveAccess(@PathVariable("id") @Positive Long id) {
        AccessResponse response = accessService.approveAccess(id);
        return ResponseEntity.ok(response);
    }

    /**
     * Reject a pending access request (Admin/Instructor).
     */
    @PutMapping("/reject/{id}")
    public ResponseEntity<AccessResponse> rejectAccess(@PathVariable("id") @Positive Long id) {
        AccessResponse response = accessService.rejectAccess(id);
        return ResponseEntity.ok(response);
    }

    /**
     * Check whether a user can access a specific resource.
     */
    @GetMapping("/check/{userId}/{contentId}")
    public ResponseEntity<AccessCheckResponse> checkAccess(
            @PathVariable("userId") @Positive Long userId,
            @PathVariable("contentId") @Positive Long contentId,
            Authentication authentication) {
        long authenticatedUserId = authenticatedUserId(authentication);
        requireOwnUserOrAdmin(userId, authenticatedUserId, authentication);
        AccessCheckResponse response = accessService.checkAccess(userId, contentId, tokenValue(authentication));
        return ResponseEntity.ok(response);
    }

    @GetMapping("/permission-check/{contentId}")
    public ResponseEntity<PermissionCheckResponse> checkCurrentUserPermission(
            @PathVariable("contentId") @Positive Long contentId,
            Authentication authentication) {
        long userId = authenticatedUserId(authentication);
        return ResponseEntity.ok(new PermissionCheckResponse(
                accessService.hasActivePermission(userId, contentId)));
    }

    /**
     * Retrieve all access permissions granted to a specific user.
     */
    @GetMapping("/user/{userId}")
    public ResponseEntity<List<AccessResponse>> getUserPermissions(
            @PathVariable("userId") @Positive Long userId,
            Authentication authentication) {
        long authenticatedUserId = authenticatedUserId(authentication);
        requireOwnUserOrAdmin(userId, authenticatedUserId, authentication);
        return ResponseEntity.ok(accessService.getUserPermissions(userId));
    }

    /**
     * Retrieve all access permissions (admin inspection).
     */
    @GetMapping
    public ResponseEntity<List<AccessResponse>> getAllPermissions() {
        return ResponseEntity.ok(accessService.getAllPermissions());
    }

    /**
     * Revoke an access permission by ID.
     */
    @DeleteMapping("/{id}")
    public ResponseEntity<Map<String, Object>> revokeAccess(@PathVariable("id") @Positive Long id) {
        accessService.revokeAccess(id);
        return ResponseEntity.ok(Map.of(
                "message", "Access permission revoked successfully",
                "id", id
        ));
    }

    /**
     * Retrieve statistics for Admin Dashboard.
     */
    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> getAccessStats() {
        return ResponseEntity.ok(accessService.getAccessStats());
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

    private void requireOwnUser(Long requestedUserId, long authenticatedUserId) {
        if (requestedUserId == null || requestedUserId != authenticatedUserId) {
            throw new AccessDeniedException("Operation is restricted to the authenticated user");
        }
    }

    private void requireAdminOrInstructor(Authentication authentication) {
        if (authentication == null) {
            throw new AccessDeniedException("Authentication required");
        }
        boolean authorized = authentication.getAuthorities().stream()
                .map(authority -> authority.getAuthority())
                .anyMatch(authority -> "ROLE_INSTRUCTOR".equals(authority)
                        || "ROLE_ADMIN".equals(authority));
        if (!authorized) {
            throw new AccessDeniedException("Only instructors and admins may grant access");
        }
    }

    private void requireOwnUserOrAdmin(
            long requestedUserId,
            long authenticatedUserId,
            Authentication authentication) {
        boolean isAdmin = authentication.getAuthorities().stream()
                .anyMatch(authority -> "ROLE_ADMIN".equals(authority.getAuthority()));
        if (requestedUserId != authenticatedUserId && !isAdmin) {
            throw new AccessDeniedException("Operation is restricted to the authenticated user");
        }
    }

    private String tokenValue(Authentication authentication) {
        return ((JwtAuthenticationToken) authentication).getToken().getTokenValue();
    }
}
