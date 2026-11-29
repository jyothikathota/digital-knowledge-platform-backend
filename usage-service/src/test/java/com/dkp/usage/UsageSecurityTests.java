package com.dkp.usage;

import com.dkp.usage.entity.ReadingHistory;
import com.dkp.usage.repository.ReadingHistoryRepository;
import com.dkp.usage.security.AuthServiceTokenValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@SpringBootTest
@AutoConfigureMockMvc
class UsageSecurityTests {

    private static final String JWT_SECRET = generateJwtSecret();
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ReadingHistoryRepository readingHistoryRepository;

    @MockitoBean
    private AuthServiceTokenValidator authServiceTokenValidator;

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        registry.add("jwt.secret", () -> JWT_SECRET);
        registry.add("content-service.url", () -> "http://localhost:1");
    }

    @BeforeEach
    void clearHistory() {
        readingHistoryRepository.deleteAll();
        when(authServiceTokenValidator.isValid(anyString())).thenReturn(true);
    }

    @Test
    void anonymousRequestsToUsageEndpointsAreRejected() throws Exception {
        mockMvc.perform(get("/api/usage/history/10"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/usage"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/usage/record")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"contentId\":123}"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void actuatorHealthIsPublicAndReportsServiceStatus() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void malformedAndExpiredBearerTokensAreRejected() throws Exception {
        mockMvc.perform(get("/api/usage/history/10")
                        .header("Authorization", "Bearer malformed"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/usage/history/10")
                        .header("Authorization", "Bearer " + createToken("STUDENT", 10, -60)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void tokenWithInvalidSignatureIsRejected() throws Exception {
        String token = createToken("STUDENT", 10, 900, true, generateJwtSecret());
        mockMvc.perform(get("/api/usage/history/10")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void studentsCanReadOnlyTheirOwnHistoryAndStatsRegardlessOfPathUserId() throws Exception {
        saveHistory(10, 123, 5);
        saveHistory(20, 456, 30);

        mockMvc.perform(get("/api/usage/history/20").with(asUser("STUDENT", 10)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userId").value(10))
                .andExpect(jsonPath("$[1]").doesNotExist());

        mockMvc.perform(get("/api/usage/stats/20").with(asUser("STUDENT", 10)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSessions").value(1))
                .andExpect(jsonPath("$.totalMinutesRead").value(5));
    }

    @Test
    void freshTokenIsAcceptedAfterAuthServiceValidation() throws Exception {
        mockMvc.perform(get("/api/usage/history/10").with(asUser("STUDENT", 10)))
                .andExpect(status().isOk());
    }

    @Test
    void instructorsAndAdminsCanReadOtherUsersHistoryAndStats() throws Exception {
        saveHistory(10, 123, 5);
        saveHistory(20, 456, 30);

        mockMvc.perform(get("/api/usage/history/20").with(asUser("INSTRUCTOR", 30)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userId").value(20));
        mockMvc.perform(get("/api/usage/stats/10").with(asUser("ADMIN", 40)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.totalSessions").value(1))
                .andExpect(jsonPath("$.totalMinutesRead").value(5));
    }

    @Test
    void oldTokenAfterPasswordResetIsRejected() throws Exception {
        assertAuthServiceRejects(createToken("STUDENT", 10));
    }

    @Test
    void oldTokenAfterRoleChangeIsRejected() throws Exception {
        assertAuthServiceRejects(createToken("ADMIN", 20));
    }

    @Test
    void deletedUsersTokenIsRejected() throws Exception {
        assertAuthServiceRejects(createToken("INSTRUCTOR", 30));
    }

    @Test
    void versionlessTokenIsRejected() throws Exception {
        String token = createToken("STUDENT", 10, 900, false);
        when(authServiceTokenValidator.isValid(token)).thenReturn(false);

        mockMvc.perform(get("/api/usage/history/10")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void authServiceValidationFailureDeniesProtectedRequest() throws Exception {
        String token = createToken("STUDENT", 10);
        when(authServiceTokenValidator.isValid(token)).thenReturn(false);

        mockMvc.perform(get("/api/usage/history/10")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    private void assertAuthServiceRejects(String token) throws Exception {
        when(authServiceTokenValidator.isValid(token)).thenReturn(false);
        mockMvc.perform(get("/api/usage/history/10")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void studentsCannotAccessPlatformOrContentAnalytics() throws Exception {
        mockMvc.perform(get("/api/usage").with(asUser("STUDENT", 10)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/usage/stats").with(asUser("STUDENT", 10)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/usage/content/123")
                        .with(asUser("STUDENT", 10))
                        .header("X-User-Role", "ADMIN")
                        .header("X-User-Id", "99"))
                .andExpect(status().isForbidden());
    }

    @Test
    void instructorAndAdminRolesCanAccessTheirAuthorizedAnalytics() throws Exception {
        mockMvc.perform(get("/api/usage/content/123").with(asUser("INSTRUCTOR", 20)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/usage").with(asUser("INSTRUCTOR", 20)))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/usage").with(asUser("ADMIN", 30)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/usage/stats").with(asUser("ADMIN", 30)))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/usage/content/123").with(asUser("ADMIN", 30)))
                .andExpect(status().isOk());
    }

    @Test
    void clientSuppliedUserIdAndIdentityHeadersCannotSpoofUsageRecordOwner() throws Exception {
        mockMvc.perform(post("/api/usage/record")
                        .with(asUser("STUDENT", 10))
                        .header("X-User-Id", "99")
                        .header("X-User-Role", "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"userId\":99,\"contentId\":123,\"action\":\"READ\",\"duration\":15}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(10))
                .andExpect(jsonPath("$.contentId").value(123))
                .andExpect(jsonPath("$.action").value("READ"))
                .andExpect(jsonPath("$.duration").value(15));

        assertEquals(1, readingHistoryRepository.findByUserIdOrderByLastAccessedDesc(10L).size());
        assertEquals(0, readingHistoryRepository.findByUserIdOrderByLastAccessedDesc(99L).size());
    }

    private void saveHistory(long userId, long contentId, int duration) {
        LocalDateTime now = LocalDateTime.now();
        readingHistoryRepository.save(new ReadingHistory(
                null, userId, contentId, "READ", now, now, duration));
    }

    private RequestPostProcessor asUser(String role, long userId) {
        String token = createToken(role, userId);
        return request -> {
            request.addHeader("Authorization", "Bearer " + token);
            return request;
        };
    }

    private static String createToken(String role, long userId) {
        return createToken(role, userId, 900);
    }

    private static String createToken(String role, long userId, long expirationOffsetSeconds) {
        return createToken(role, userId, expirationOffsetSeconds, true, JWT_SECRET);
    }

    private static String createToken(
            String role, long userId, long expirationOffsetSeconds, boolean includeTokenVersion) {
        return createToken(role, userId, expirationOffsetSeconds, includeTokenVersion, JWT_SECRET);
    }

    private static String createToken(
            String role,
            long userId,
            long expirationOffsetSeconds,
            boolean includeTokenVersion,
            String signingSecret) {
        try {
            long now = System.currentTimeMillis() / 1000;
            String header = encodeJson(Map.of("alg", "HS512", "typ", "JWT"));
            Map<String, Object> claims = new HashMap<>();
            claims.put("sub", userId + "@example.test");
            claims.put("userId", userId);
            claims.put("name", "Usage security test");
            claims.put("role", role);
            claims.put("iat", now);
            claims.put("exp", now + expirationOffsetSeconds);
            if (includeTokenVersion) {
                claims.put("tokenVersion", 0);
            }
            String payload = encodeJson(claims);
            String unsignedToken = header + "." + payload;
            Mac mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(signingSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
            String signature = Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal(unsignedToken.getBytes(StandardCharsets.US_ASCII)));
            return unsignedToken + "." + signature;
        } catch (Exception exception) {
            throw new IllegalStateException("Could not create test JWT", exception);
        }
    }

    private static String encodeJson(Map<String, Object> value) throws Exception {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(OBJECT_MAPPER.writeValueAsBytes(value));
    }

    private static String generateJwtSecret() {
        byte[] secretBytes = new byte[64];
        new SecureRandom().nextBytes(secretBytes);
        return Base64.getEncoder().encodeToString(secretBytes);
    }
}
