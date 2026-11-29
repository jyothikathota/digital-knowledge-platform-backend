package com.dkp.auth.service;

import com.dkp.auth.entity.User;
import com.dkp.auth.repository.UserRepository;
import com.dkp.auth.security.JwtUtils;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class JwtTokenValidationService {

    private final UserRepository userRepository;
    private final JwtUtils jwtUtils;

    public JwtTokenValidationService(UserRepository userRepository, JwtUtils jwtUtils) {
        this.userRepository = userRepository;
        this.jwtUtils = jwtUtils;
    }

    public Optional<User> findUserForValidToken(String token) {
        if (!jwtUtils.validateToken(token)) {
            return Optional.empty();
        }

        Long userId = jwtUtils.getUserIdFromToken(token);
        Long tokenVersion = jwtUtils.getTokenVersionFromToken(token);
        String email = jwtUtils.getEmailFromToken(token);
        String role = jwtUtils.getRoleFromToken(token);
        if (userId == null || tokenVersion == null || email == null || role == null) {
            return Optional.empty();
        }

        return userRepository.findById(userId)
                .filter(user -> user.getEmail().equals(email)
                        && user.getRole().equals(role)
                        && user.getTokenVersion() == tokenVersion);
    }
}
