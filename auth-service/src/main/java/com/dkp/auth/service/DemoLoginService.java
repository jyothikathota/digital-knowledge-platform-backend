package com.dkp.auth.service;

import com.dkp.auth.dto.AuthResponse;
import com.dkp.auth.dto.DemoLoginRole;
import com.dkp.auth.entity.User;
import com.dkp.auth.exception.InvalidCredentialsException;
import com.dkp.auth.repository.UserRepository;
import com.dkp.auth.security.JwtUtils;
import org.springframework.core.env.Environment;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Locale;

@Service
@Profile({"dev", "test"})
public class DemoLoginService {

    private final UserRepository userRepository;
    private final JwtUtils jwtUtils;
    private final Environment environment;

    public DemoLoginService(
            UserRepository userRepository,
            JwtUtils jwtUtils,
            Environment environment) {
        this.userRepository = userRepository;
        this.jwtUtils = jwtUtils;
        this.environment = environment;
    }

    public AuthResponse login(DemoLoginRole role) {
        if (role == null) {
            throw new InvalidCredentialsException("Demo login is unavailable");
        }

        String configuredEmail = environment.getProperty("DEMO_" + role.name() + "_EMAIL");
        if (!StringUtils.hasText(configuredEmail)) {
            throw new InvalidCredentialsException("Demo login is unavailable");
        }

        String email = configuredEmail.trim().toLowerCase(Locale.ROOT);
        User user = userRepository.findByEmail(email)
                .filter(account -> role.name().equalsIgnoreCase(account.getRole()))
                .orElseThrow(() -> new InvalidCredentialsException("Demo login is unavailable"));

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
                "Demo login successful"
        );
    }
}
