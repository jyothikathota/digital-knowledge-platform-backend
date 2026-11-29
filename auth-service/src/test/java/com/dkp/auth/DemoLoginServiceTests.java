package com.dkp.auth;

import com.dkp.auth.dto.AuthResponse;
import com.dkp.auth.dto.DemoLoginRole;
import com.dkp.auth.entity.User;
import com.dkp.auth.exception.InvalidCredentialsException;
import com.dkp.auth.repository.UserRepository;
import com.dkp.auth.security.JwtUtils;
import com.dkp.auth.service.DemoLoginService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.env.Environment;

import java.util.Locale;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class DemoLoginServiceTests {

    @Mock
    private UserRepository userRepository;

    @Mock
    private JwtUtils jwtUtils;

    @Mock
    private Environment environment;

    private DemoLoginService demoLoginService;

    @BeforeEach
    void setUp() {
        demoLoginService = new DemoLoginService(userRepository, jwtUtils, environment);
    }

    @ParameterizedTest
    @EnumSource(DemoLoginRole.class)
    void issuesNormalJwtForConfiguredSeededRole(DemoLoginRole role) {
        String propertyName = "DEMO_" + role.name() + "_EMAIL";
        String email = role.name().toLowerCase(Locale.ROOT) + "@example.test";
        User account = new User(42L, "Configured Demo User", email, null, role.name());
        account.setTokenVersion(3L);

        when(environment.getProperty(propertyName)).thenReturn("  " + email.toUpperCase(Locale.ROOT) + "  ");
        when(userRepository.findByEmail(email)).thenReturn(Optional.of(account));
        when(jwtUtils.generateToken(42L, email, account.getName(), role.name(), 3L))
                .thenReturn("signed-test-token");

        AuthResponse response = demoLoginService.login(role);

        assertEquals(42L, response.getUserId());
        assertEquals(email, response.getEmail());
        assertEquals(role.name(), response.getRole());
        assertEquals("signed-test-token", response.getToken());
        assertEquals("Demo login successful", response.getMessage());
        verify(jwtUtils).generateToken(42L, email, account.getName(), role.name(), 3L);
        verify(userRepository).findByEmail(email);
    }

    @Test
    void rejectsWhenRoleEmailIsNotConfigured() {
        when(environment.getProperty("DEMO_ADMIN_EMAIL")).thenReturn(" ");

        assertThrows(InvalidCredentialsException.class,
                () -> demoLoginService.login(DemoLoginRole.ADMIN));

        verifyNoInteractions(userRepository, jwtUtils);
    }

    @Test
    void rejectsConfiguredEmailWhoseAccountHasDifferentRole() {
        String email = "configured-admin@example.test";
        User account = new User(42L, "Configured Demo User", email, null, "STUDENT");
        when(environment.getProperty("DEMO_ADMIN_EMAIL")).thenReturn(email);
        when(userRepository.findByEmail(email)).thenReturn(Optional.of(account));

        assertThrows(InvalidCredentialsException.class,
                () -> demoLoginService.login(DemoLoginRole.ADMIN));

        verifyNoInteractions(jwtUtils);
    }
}
