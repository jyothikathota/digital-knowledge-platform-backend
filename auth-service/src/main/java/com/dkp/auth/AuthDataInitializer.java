package com.dkp.auth;

import com.dkp.auth.entity.User;
import com.dkp.auth.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.CommandLineRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

@Component
@Profile({"dev", "test"})
public class AuthDataInitializer implements CommandLineRunner {

    private static final Logger log = LoggerFactory.getLogger(AuthDataInitializer.class);

    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final String adminEmail;
    private final String adminPassword;
    private final String instructorEmail;
    private final String instructorPassword;
    private final String studentEmail;
    private final String studentPassword;

    public AuthDataInitializer(
            UserRepository userRepository,
            PasswordEncoder passwordEncoder,
            @Value("${DEMO_ADMIN_EMAIL:}") String adminEmail,
            @Value("${DEMO_ADMIN_PASSWORD:}") String adminPassword,
            @Value("${DEMO_INSTRUCTOR_EMAIL:}") String instructorEmail,
            @Value("${DEMO_INSTRUCTOR_PASSWORD:}") String instructorPassword,
            @Value("${DEMO_STUDENT_EMAIL:}") String studentEmail,
            @Value("${DEMO_STUDENT_PASSWORD:}") String studentPassword) {
        this.userRepository = userRepository;
        this.passwordEncoder = passwordEncoder;
        this.adminEmail = adminEmail;
        this.adminPassword = adminPassword;
        this.instructorEmail = instructorEmail;
        this.instructorPassword = instructorPassword;
        this.studentEmail = studentEmail;
        this.studentPassword = studentPassword;
    }

    @Override
    public void run(String... args) {
        if (hasMissingCredentials()) {
            log.info("Demo account initialization skipped because required demo credentials are not configured.");
            return;
        }

        createAccount(adminEmail, adminPassword, "System Admin", "ADMIN");
        createAccount(instructorEmail, instructorPassword, "Dr. Elena Vance", "INSTRUCTOR");
        createAccount(studentEmail, studentPassword, "Alice Student", "STUDENT");
    }

    private boolean hasMissingCredentials() {
        return isBlank(adminEmail) || isBlank(adminPassword)
                || isBlank(instructorEmail) || isBlank(instructorPassword)
                || isBlank(studentEmail) || isBlank(studentPassword);
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private void createAccount(String email, String password, String name, String role) {
        String normalizedEmail = email.trim().toLowerCase();
        if (userRepository.existsByEmail(normalizedEmail)) {
            return;
        }

        User user = new User();
        user.setName(name);
        user.setEmail(normalizedEmail);
        user.setPassword(passwordEncoder.encode(password));
        user.setRole(role);
        userRepository.save(user);
    }
}
