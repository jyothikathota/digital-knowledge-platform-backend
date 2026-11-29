package com.dkp.auth;

import com.dkp.auth.entity.User;
import com.dkp.auth.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class AuthDataInitializerTests {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(InitializerTestConfiguration.class);

    @Test
    void demoAccountsAreCreatedInDevWhenCredentialsAreSupplied() {
        String adminPassword = UUID.randomUUID().toString();
        String instructorPassword = UUID.randomUUID().toString();
        String studentPassword = UUID.randomUUID().toString();

        contextRunner
                .withPropertyValues("spring.profiles.active=dev")
                .withPropertyValues(
                        "DEMO_ADMIN_EMAIL=admin-test@example.com",
                        "DEMO_ADMIN_PASSWORD=" + adminPassword,
                        "DEMO_INSTRUCTOR_EMAIL=instructor-test@example.com",
                        "DEMO_INSTRUCTOR_PASSWORD=" + instructorPassword,
                        "DEMO_STUDENT_EMAIL=student-test@example.com",
                        "DEMO_STUDENT_PASSWORD=" + studentPassword)
                .run(context -> {
                    AuthDataInitializer initializer = context.getBean(AuthDataInitializer.class);
                    UserRepository userRepository = context.getBean(UserRepository.class);
                    PasswordEncoder passwordEncoder = context.getBean(PasswordEncoder.class);
                    when(userRepository.existsByEmail(any())).thenReturn(false);
                    when(passwordEncoder.encode(any())).thenAnswer(invocation ->
                            "encoded-" + invocation.getArgument(0));

                    initializer.run();

                    verify(userRepository, times(3)).save(any(User.class));
                    verify(passwordEncoder).encode(adminPassword);
                    verify(passwordEncoder).encode(instructorPassword);
                    verify(passwordEncoder).encode(studentPassword);
                });
    }

    @Test
    void demoInitializerIsNotRegisteredInDefaultOrProductionProfiles() {
        contextRunner.run(context -> assertFalse(context.containsBean("authDataInitializer")));

        contextRunner
                .withPropertyValues("spring.profiles.active=prod")
                .run(context -> assertFalse(context.containsBean("authDataInitializer")));
    }

    @Test
    void missingCredentialsSkipDemoSeeding() {
        contextRunner
                .withPropertyValues("spring.profiles.active=dev")
                .run(context -> {
                    UserRepository userRepository = context.getBean(UserRepository.class);
                    context.getBean(AuthDataInitializer.class).run();
                    verifyNoInteractions(userRepository);
                });
    }

    @Test
    void testProfileIsExplicitlyAllowed() {
        assertArrayEquals(
                new String[]{"dev", "test"},
                AuthDataInitializer.class.getAnnotation(Profile.class).value());
    }

    @Configuration(proxyBeanMethods = false)
    @Import(AuthDataInitializer.class)
    static class InitializerTestConfiguration {

        @Bean
        UserRepository userRepository() {
            return mock(UserRepository.class);
        }

        @Bean
        PasswordEncoder passwordEncoder() {
            return mock(PasswordEncoder.class);
        }
    }
}
