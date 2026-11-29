package com.dkp.auth.service;

import com.dkp.auth.dto.*;
import com.dkp.auth.entity.PasswordResetToken;
import com.dkp.auth.entity.User;
import com.dkp.auth.exception.InvalidCredentialsException;
import com.dkp.auth.exception.UserAlreadyExistsException;
import com.dkp.auth.repository.PasswordResetTokenRepository;
import com.dkp.auth.repository.UserRepository;
import com.dkp.auth.security.JwtUtils;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final PasswordResetTokenRepository resetTokenRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtUtils jwtUtils;
    private final JwtTokenValidationService jwtTokenValidationService;

    public AuthService(UserRepository userRepository,
                       PasswordResetTokenRepository resetTokenRepository,
                       PasswordEncoder passwordEncoder,
                       JwtUtils jwtUtils,
                       JwtTokenValidationService jwtTokenValidationService) {
        this.userRepository = userRepository;
        this.resetTokenRepository = resetTokenRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtUtils = jwtUtils;
        this.jwtTokenValidationService = jwtTokenValidationService;
    }

    /**
     * Registers a new user. Public self-registration always defaults to STUDENT role.
     */
    public AuthResponse register(RegisterRequest request) {
        if (userRepository.existsByEmail(request.getEmail())) {
            throw new UserAlreadyExistsException("User with email '" + request.getEmail() + "' already exists");
        }

        // Section 7 Requirement: Public registration must create a STUDENT account by default.
        String role = "STUDENT";

        User user = new User();
        user.setName(request.getName().trim());
        user.setEmail(request.getEmail().trim().toLowerCase());
        user.setPassword(passwordEncoder.encode(request.getPassword()));
        user.setRole(role);

        User savedUser = userRepository.save(user);

        String token = jwtUtils.generateToken(
                savedUser.getId(),
                savedUser.getEmail(),
                savedUser.getName(),
                savedUser.getRole(),
                savedUser.getTokenVersion()
        );

        return new AuthResponse(
                token,
                savedUser.getId(),
                savedUser.getName(),
                savedUser.getEmail(),
                savedUser.getRole(),
                "User registered successfully"
        );
    }

    /**
     * Authenticates a user and returns a signed JWT on success.
     */
    public AuthResponse login(LoginRequest request) {
        String email = request.getEmail().trim().toLowerCase();

        User user = userRepository.findByEmail(email)
                .orElseThrow(() -> new InvalidCredentialsException("Invalid email or password"));

        if (!passwordEncoder.matches(request.getPassword(), user.getPassword())) {
            throw new InvalidCredentialsException("Invalid email or password");
        }

        String token = jwtUtils.generateToken(
                user.getId(),
                user.getEmail(),
                user.getName(),
                user.getRole(),
                user.getTokenVersion()
        );

        return new AuthResponse(
                token,
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole(),
                "Login successful"
        );
    }

    /**
     * Checks if a JWT token is valid.
     */
    public boolean validateToken(String token) {
        return jwtTokenValidationService.findUserForValidToken(token).isPresent();
    }

    public Optional<User> findUserForValidToken(String token) {
        return jwtTokenValidationService.findUserForValidToken(token);
    }

    /**
     * Initiate password reset with secure expiration token.
     * Avoids revealing whether email exists to external observers.
     */
    public Map<String, String> forgotPassword(ForgotPasswordRequest request) {
        String email = request.getEmail().trim().toLowerCase();
        userRepository.findByEmail(email).ifPresent(user -> {
            String token = UUID.randomUUID().toString();
            PasswordResetToken resetToken = new PasswordResetToken();
            resetToken.setToken(token);
            resetToken.setEmail(email);
            resetToken.setExpiryDate(LocalDateTime.now().plusHours(1));
            resetToken.setUsed(false);
            resetTokenRepository.save(resetToken);
        });

        // Always return clean message
        return Map.of("message", "If the email is registered, password reset instructions have been dispatched.");
    }

    /**
     * Resets password using single-use non-expired token.
     */
    public Map<String, String> resetPassword(ResetPasswordRequest request) {
        PasswordResetToken resetToken = resetTokenRepository.findByToken(request.getToken())
                .orElseThrow(() -> new IllegalArgumentException("Invalid or expired reset token"));

        if (resetToken.isUsed() || resetToken.getExpiryDate().isBefore(LocalDateTime.now())) {
            throw new IllegalArgumentException("Reset token has expired or already been used");
        }

        User user = userRepository.findByEmail(resetToken.getEmail())
                .orElseThrow(() -> new IllegalArgumentException("User associated with token not found"));

        user.setPassword(passwordEncoder.encode(request.getNewPassword()));
        user.setTokenVersion(Math.incrementExact(user.getTokenVersion()));
        userRepository.save(user);

        resetToken.setUsed(true);
        resetTokenRepository.save(resetToken);

        return Map.of("message", "Password has been successfully updated. Please log in with your new password.");
    }

    /**
     * Get user profile by ID.
     */
    public UserDto getProfile(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found with id: " + userId));
        return new UserDto(user.getId(), user.getName(), user.getEmail(), user.getRole());
    }

    public UserDto getProfile(Long userId, Authentication authentication) {
        verifyProfileAccess(userId, authentication);
        return getProfile(userId);
    }

    /**
     * Update user profile (name only - role changes must go through admin).
     */
    public UserDto updateProfile(Long userId, UserProfileUpdateRequest request) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found with id: " + userId));

        user.setName(request.getName().trim());
        User updated = userRepository.save(user);
        return new UserDto(updated.getId(), updated.getName(), updated.getEmail(), updated.getRole());
    }

    public UserDto updateProfile(Long userId, UserProfileUpdateRequest request, Authentication authentication) {
        verifyProfileAccess(userId, authentication);
        return updateProfile(userId, request);
    }

    private void verifyProfileAccess(Long userId, Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new AccessDeniedException("Authentication required");
        }

        String authenticatedEmail = authentication.getName();
        User authenticatedUser = userRepository.findByEmail(authenticatedEmail)
                .orElseThrow(() -> new AccessDeniedException("Authenticated user not found"));

        boolean isAdmin = "ADMIN".equals(authenticatedUser.getRole());

        if (!isAdmin && !authenticatedUser.getId().equals(userId)) {
            throw new AccessDeniedException("Users can access only their own profile");
        }
    }

    private void verifyAdmin(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            throw new AccessDeniedException("Authentication required");
        }

        User authenticatedUser = userRepository.findByEmail(authentication.getName())
                .orElseThrow(() -> new AccessDeniedException("Authenticated user not found"));

        if (!"ADMIN".equals(authenticatedUser.getRole())) {
            throw new AccessDeniedException("Administrator privileges required");
        }
    }

    /**
     * List all users for administrator.
     */
    public List<UserDto> getAllUsers() {
        return userRepository.findAll().stream()
                .map(u -> new UserDto(u.getId(), u.getName(), u.getEmail(), u.getRole()))
                .collect(Collectors.toList());
    }

    public List<UserDto> getAllUsers(Authentication authentication) {
        verifyAdmin(authentication);
        return getAllUsers();
    }

    /**
     * Update user role (protect last active administrator from demotion).
     */
    public UserDto updateUserRole(Long userId, String newRole) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found with id: " + userId));

        String normalizedRole = newRole.trim().toUpperCase();

        if (user.getRole().equals("ADMIN") && !normalizedRole.equals("ADMIN")) {
            long adminCount = userRepository.countByRole("ADMIN");
            if (adminCount <= 1) {
                throw new IllegalStateException("Cannot demote the last active Administrator on the platform");
            }
        }

        if (!user.getRole().equals(normalizedRole)) {
            user.setRole(normalizedRole);
            user.setTokenVersion(Math.incrementExact(user.getTokenVersion()));
        }
        User updated = userRepository.save(user);
        return new UserDto(updated.getId(), updated.getName(), updated.getEmail(), updated.getRole());
    }

    public UserDto updateUserRole(Long userId, String newRole, Authentication authentication) {
        verifyAdmin(authentication);
        return updateUserRole(userId, newRole);
    }

    /**
     * Delete user (protect last active administrator from deletion).
     */
    public void deleteUser(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found with id: " + userId));

        if (user.getRole().equals("ADMIN")) {
            long adminCount = userRepository.countByRole("ADMIN");
            if (adminCount <= 1) {
                throw new IllegalStateException("Cannot delete the last active Administrator on the platform");
            }
        }

        userRepository.delete(user);
    }

    public void deleteUser(Long userId, Authentication authentication) {
        verifyAdmin(authentication);
        deleteUser(userId);
    }

    /**
     * Get platform user statistics for Admin Dashboard.
     */
    public Map<String, Object> getUserStats() {
        long totalUsers = userRepository.count();
        long studentCount = userRepository.countByRole("STUDENT");
        long instructorCount = userRepository.countByRole("INSTRUCTOR");
        long adminCount = userRepository.countByRole("ADMIN");

        Map<String, Object> stats = new HashMap<>();
        stats.put("totalUsers", totalUsers);
        stats.put("students", studentCount);
        stats.put("instructors", instructorCount);
        stats.put("administrators", adminCount);
        return stats;
    }

    public Map<String, Object> getUserStats(Authentication authentication) {
        verifyAdmin(authentication);
        return getUserStats();
    }
}
