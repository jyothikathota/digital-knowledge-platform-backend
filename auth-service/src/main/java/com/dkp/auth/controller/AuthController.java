package com.dkp.auth.controller;

import com.dkp.auth.dto.*;
import com.dkp.auth.service.AuthService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@RestController
@CrossOrigin(origins = {
        "http://localhost:5173",
        "http://localhost:5174",
        "https://digital-knowledge-platform-is9l.onrender.com"
})
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    /**
     * Endpoint to register a new user (public registration always creates a STUDENT).
     */
    @PostMapping("/register")
    public ResponseEntity<AuthResponse> register(
            @Valid @RequestBody RegisterRequest request) {
        AuthResponse response = authService.register(request);
        return new ResponseEntity<>(response, HttpStatus.CREATED);
    }

    /**
     * Endpoint to authenticate an existing user.
     */
    @PostMapping("/login")
    public ResponseEntity<AuthResponse> login(
            @Valid @RequestBody LoginRequest request) {
        AuthResponse response = authService.login(request);
        return ResponseEntity.ok(response);
    }

    /**
     * Helper endpoint to validate a JWT token.
     */
    @GetMapping("/validate")
    public ResponseEntity<Map<String, Object>> validateToken(
            @RequestHeader(value = "Authorization", required = false) String authorization) {
        boolean valid = false;
        if (StringUtils.hasText(authorization) && authorization.startsWith("Bearer ")) {
            String token = authorization.substring(7);
            valid = StringUtils.hasText(token) && authService.validateToken(token);
        }
        return ResponseEntity.ok(Map.of("valid", valid));
    }

    /**
     * Forgot password request endpoint.
     */
    @PostMapping("/forgot-password")
    public ResponseEntity<Map<String, String>> forgotPassword(
            @Valid @RequestBody ForgotPasswordRequest request) {
        Map<String, String> response = authService.forgotPassword(request);
        return ResponseEntity.ok(response);
    }

    /**
     * Reset password confirmation endpoint.
     */
    @PostMapping("/reset-password")
    public ResponseEntity<Map<String, String>> resetPassword(
            @Valid @RequestBody ResetPasswordRequest request) {
        Map<String, String> response = authService.resetPassword(request);
        return ResponseEntity.ok(response);
    }

    /**
     * Retrieve user profile.
     */
    @GetMapping("/profile/{userId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<UserDto> getProfile(
            @PathVariable("userId") Long userId,
            Authentication authentication) {
        return ResponseEntity.ok(authService.getProfile(userId, authentication));
    }

    /**
     * Update user profile (name only).
     */
    @PutMapping("/profile/{userId}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<UserDto> updateProfile(
            @PathVariable("userId") Long userId,
            @Valid @RequestBody UserProfileUpdateRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(authService.updateProfile(userId, request, authentication));
    }

    /**
     * List all users (Admin view).
     */
    @GetMapping("/users")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<List<UserDto>> getAllUsers(Authentication authentication) {
        return ResponseEntity.ok(authService.getAllUsers(authentication));
    }

    /**
     * Update user role (Admin operation).
     */
    @PutMapping("/users/{userId}/role")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<UserDto> updateUserRole(
            @PathVariable("userId") Long userId,
            @Valid @RequestBody UserRoleUpdateRequest request,
            Authentication authentication) {
        return ResponseEntity.ok(authService.updateUserRole(userId, request.getRole(), authentication));
    }

    /**
     * Delete user (Admin operation).
     */
    @DeleteMapping("/users/{userId}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> deleteUser(
            @PathVariable("userId") Long userId,
            Authentication authentication) {
        authService.deleteUser(userId, authentication);
        return ResponseEntity.ok(Map.of(
                "message", "User deleted successfully",
                "id", userId
        ));
    }

    /**
     * Retrieve auth/user statistics for Admin Dashboard.
     */
    @GetMapping("/stats")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<Map<String, Object>> getUserStats(Authentication authentication) {
        return ResponseEntity.ok(authService.getUserStats(authentication));
    }
}