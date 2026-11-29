package com.dkp.auth;

import com.dkp.auth.dto.DemoLoginRole;
import com.dkp.auth.entity.User;
import com.dkp.auth.repository.UserRepository;
import com.dkp.auth.service.AuthService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.demo-login.enabled=true",
        "DEMO_STUDENT_EMAIL=student@example.test",
        "DEMO_INSTRUCTOR_EMAIL=instructor@example.test",
        "DEMO_ADMIN_EMAIL=admin@example.test"
})
class DemoLoginEndpointTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private AuthService authService;

    @ParameterizedTest
    @EnumSource(DemoLoginRole.class)
    void returnsNormalSignedJwtForRequestedSeededRole(DemoLoginRole role) throws Exception {
        String email = configuredEmail(role);
        ensureAccount(email, role);

        String responseBody = mockMvc.perform(post("/api/auth/demo-login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("role", role.name()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.role").value(role.name()))
                .andExpect(jsonPath("$.password").doesNotExist())
                .andReturn()
                .getResponse()
                .getContentAsString();

        JsonNode response = objectMapper.readTree(responseBody);
        assertTrue(authService.validateToken(response.get("token").asText()));
    }

    private void ensureAccount(String email, DemoLoginRole role) {
        Optional<User> existing = userRepository.findByEmail(email);
        if (existing.isPresent()) {
            User account = existing.get();
            account.setRole(role.name());
            userRepository.save(account);
            return;
        }

        User account = new User();
        account.setName("Configured Demo User");
        account.setEmail(email);
        account.setPassword("");
        account.setRole(role.name());
        userRepository.save(account);
    }

    private String configuredEmail(DemoLoginRole role) {
        return role.name().toLowerCase(Locale.ROOT) + "@example.test";
    }
}
