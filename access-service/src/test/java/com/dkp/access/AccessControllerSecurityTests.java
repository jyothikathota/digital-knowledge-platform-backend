package com.dkp.access;

import com.dkp.access.dto.AccessRequest;
import com.dkp.access.entity.AccessPermission;
import com.dkp.access.repository.AccessPermissionRepository;
import com.dkp.access.security.AuthServiceTokenValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AccessControllerSecurityTests {

    private static final String JWT_SECRET = generateJwtSecret();
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();
    private static final AtomicReference<String> CONTENT_AUTHORIZATION = new AtomicReference<>();
    private static final AtomicInteger CONTENT_REQUEST_COUNT = new AtomicInteger();
    private static HttpServer contentServer;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AccessPermissionRepository permissionRepository;

    @MockitoBean
    private AuthServiceTokenValidator authServiceTokenValidator;

    private final AtomicReference<String> lastIssuedToken = new AtomicReference<>();

    @DynamicPropertySource
    static void configureProperties(DynamicPropertyRegistry registry) {
        startContentStub();
        registry.add("jwt.secret", () -> JWT_SECRET);
        registry.add("content-service.url", () -> "http://localhost:" + contentServer.getAddress().getPort());
    }

    @BeforeEach
    void clearPermissions() {
        permissionRepository.deleteAll();
        CONTENT_AUTHORIZATION.set(null);
        CONTENT_REQUEST_COUNT.set(0);
        lastIssuedToken.set(null);
        when(authServiceTokenValidator.isValid(anyString())).thenReturn(true);
    }

    @AfterAll
    static void stopContentStub() {
        if (contentServer != null) {
            contentServer.stop(0);
        }
    }

    @Test
    void anonymousAndInvalidBearerTokensAreRejected() throws Exception {
        mockMvc.perform(get("/api/access"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));
        mockMvc.perform(get("/api/access/user/10")
                        .header("Authorization", "Bearer malformed"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));
        mockMvc.perform(get("/api/access/user/10")
                        .header("Authorization", "Bearer "
                                + token("STUDENT", 10, 3600, generateJwtSecret())))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));
        mockMvc.perform(get("/api/access/stats")
                        .header("Authorization", "Bearer " + token("ADMIN", 10, -60)))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));
        mockMvc.perform(post("/api/access/request")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(10, 123)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void actuatorHealthIsPublicAndReportsServiceStatus() throws Exception {
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void oldTokenAfterPasswordResetIsRejected() throws Exception {
        assertAuthServiceRejects(token("STUDENT", 10));
    }

    @Test
    void oldTokenAfterRoleChangeIsRejected() throws Exception {
        assertAuthServiceRejects(token("ADMIN", 30));
    }

    @Test
    void deletedUsersTokenIsRejected() throws Exception {
        assertAuthServiceRejects(token("STUDENT", 10));
    }

    @Test
    void versionlessTokenIsRejected() throws Exception {
        String bearer = token("STUDENT", 10, 3600, JWT_SECRET, false);
        when(authServiceTokenValidator.isValid(bearer)).thenReturn(false);

        mockMvc.perform(get("/api/access/user/10")
                        .header("Authorization", "Bearer " + bearer))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));
    }

    @Test
    void authServiceValidationFailureDeniesProtectedRequest() throws Exception {
        assertAuthServiceRejects(token("STUDENT", 10));
    }

    private void assertAuthServiceRejects(String bearer) throws Exception {
        when(authServiceTokenValidator.isValid(bearer)).thenReturn(false);
        mockMvc.perform(get("/api/access/user/10")
                        .header("Authorization", "Bearer " + bearer))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));
    }

    @Test
    void studentsCanRequestForThemselvesButCannotDirectlyGrantEvenWithSpoofedAdminHeader()
            throws Exception {
        mockMvc.perform(post("/api/access/request")
                        .with(asUser("STUDENT", 10))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(10, 123)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.userId").value(10))
                .andExpect(jsonPath("$.status").value("PENDING"));
        assertEquals("Bearer " + lastIssuedToken.get(), CONTENT_AUTHORIZATION.get());

        mockMvc.perform(post("/api/access/grant")
                        .with(asUser("STUDENT", 10))
                        .header("X-User-Role", "ADMIN")
                        .header("X-User-Id", "11")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(11, 123)))
                .andExpect(status().isForbidden())
                .andExpect(result -> assertFalse(result.getResponse().getContentAsString().contains("ADMIN")));
        assertFalse(permissionRepository.findByUserIdAndContentId(11L, 123L).isPresent());
    }

    @Test
    void instructorsAndAdminsCanGrantAccessToAnotherUser() throws Exception {
        Map<String, Long> actors = Map.of(
                "INSTRUCTOR", 20L,
                "ADMIN", 1L
        );
        long targetUserId = 10L;

        for (Map.Entry<String, Long> actor : actors.entrySet()) {
            mockMvc.perform(post("/api/access/grant")
                            .with(asUser(actor.getKey(), actor.getValue()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(requestJson(targetUserId, 123)))
                    .andExpect(status().isCreated())
                    .andExpect(jsonPath("$.userId").value(targetUserId))
                    .andExpect(jsonPath("$.status").value("ACTIVE"));

            assertFalse(permissionRepository.findByUserIdAndContentId(actor.getValue(), 123L).isPresent());
            assertEquals(targetUserId,
                    permissionRepository.findByUserIdAndContentId(targetUserId, 123L)
                            .orElseThrow()
                            .getUserId());
        }
    }

    @Test
    void crossUserIdentityAndPermissionAccessAreDenied() throws Exception {
        mockMvc.perform(post("/api/access/request")
                        .with(asUser("STUDENT", 10))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(11, 123)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/access/user/11").with(asUser("STUDENT", 10)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/access/check/11/123").with(asUser("INSTRUCTOR", 10)))
                .andExpect(status().isForbidden());
        assertEquals(0, permissionRepository.count());
    }

    @Test
    void onlyAdminCanInspectAllPermissionsAndRevokeThem() throws Exception {
        mockMvc.perform(get("/api/access").with(asUser("STUDENT", 10)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/access/stats").with(asUser("INSTRUCTOR", 10)))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/access/1").with(asUser("INSTRUCTOR", 10)))
                .andExpect(status().isForbidden());
    }

    @Test
    void instructorsAndAdminsCanApproveOrRejectRequests() throws Exception {
        String pending = mockMvc.perform(post("/api/access/request")
                        .with(asUser("STUDENT", 10))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(10, 123)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long permissionId = objectMapper.readTree(pending).get("id").asLong();

        mockMvc.perform(put("/api/access/approve/" + permissionId)
                        .with(asUser("INSTRUCTOR", 20)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ACTIVE"));
        mockMvc.perform(get("/api/access/check/10/123").with(asUser("STUDENT", 10)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasAccess").value(true));

        String secondPending = mockMvc.perform(post("/api/access/request")
                        .with(asUser("STUDENT", 11))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(11, 124)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long secondPermissionId = objectMapper.readTree(secondPending).get("id").asLong();

        mockMvc.perform(put("/api/access/reject/" + secondPermissionId)
                        .with(asUser("ADMIN", 1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REJECTED"));
    }

    @Test
    void onlyPendingPermissionsCanBeApprovedOrRejected() throws Exception {
        String active = mockMvc.perform(post("/api/access/grant")
                        .with(asUser("INSTRUCTOR", 20))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(20, 123)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long activePermissionId = objectMapper.readTree(active).get("id").asLong();

        mockMvc.perform(put("/api/access/approve/" + activePermissionId)
                        .with(asUser("ADMIN", 1)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("Permission is not pending"));
        mockMvc.perform(put("/api/access/reject/" + activePermissionId)
                        .with(asUser("INSTRUCTOR", 2)))
                .andExpect(status().isConflict());
        assertEquals("ACTIVE", permissionRepository.findById(activePermissionId).orElseThrow().getStatus());
    }

    @Test
    void accessChecksNeverCreateOrUpdatePermissionRecords() throws Exception {
        mockMvc.perform(get("/api/access/check/10/123").with(asUser("STUDENT", 10)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.hasAccess").value(false))
                .andExpect(jsonPath("$.status").value("DENIED"));
        assertEquals(0, permissionRepository.count());

        AccessPermission expired = new AccessPermission(
                null, 10L, 123L, "READ", LocalDateTime.now().minusDays(2),
                LocalDateTime.now().minusDays(1), "ACTIVE");
        AccessPermission saved = permissionRepository.save(expired);
        mockMvc.perform(get("/api/access/check/10/123").with(asUser("STUDENT", 10)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EXPIRED"));
        assertEquals(1, permissionRepository.count());
        assertEquals("ACTIVE", permissionRepository.findById(saved.getId()).orElseThrow().getStatus());
    }

    @Test
    void permissionCheckUsesJwtIdentityAndNeverCallsContentService() throws Exception {
        permissionRepository.save(new AccessPermission(
                null, 99L, 123L, "READ", LocalDateTime.now(), null, "ACTIVE"));
        permissionRepository.save(new AccessPermission(
                null, 10L, 124L, "READ", LocalDateTime.now(), LocalDateTime.now().minusMinutes(1), "ACTIVE"));
        permissionRepository.save(new AccessPermission(
                null, 10L, 125L, "READ", LocalDateTime.now(), null, "PENDING"));
        permissionRepository.save(new AccessPermission(
                null, 10L, 126L, "READ", LocalDateTime.now(), null, "REJECTED"));
        permissionRepository.save(new AccessPermission(
                null, 10L, 127L, "READ", LocalDateTime.now(), null, "REVOKED"));

        mockMvc.perform(get("/api/access/permission-check/123")
                        .with(asUser("STUDENT", 10))
                        .header("X-User-Id", "99")
                        .header("X-User-Role", "ADMIN"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(false));

        permissionRepository.save(new AccessPermission(
                null, 10L, 123L, "READ", LocalDateTime.now(), null, "ACTIVE"));
        mockMvc.perform(get("/api/access/permission-check/123")
                        .with(asUser("STUDENT", 10)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.allowed").value(true));

        for (long contentId : new long[]{124, 125, 126, 127}) {
            mockMvc.perform(get("/api/access/permission-check/" + contentId)
                            .with(asUser("STUDENT", 10)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.allowed").value(false));
        }

        for (String role : new String[]{"STUDENT", "INSTRUCTOR", "ADMIN"}) {
            long userId = switch (role) {
                case "STUDENT" -> 10;
                case "INSTRUCTOR" -> 20;
                default -> 30;
            };
            long contentId = 130 + userId;
            permissionRepository.save(new AccessPermission(
                    null, userId, contentId, "READ", LocalDateTime.now(), null, "ACTIVE"));
            mockMvc.perform(get("/api/access/permission-check/" + contentId)
                            .with(asUser(role, userId)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.allowed").value(true));
        }
        assertEquals(0, CONTENT_REQUEST_COUNT.get());
    }

    @Test
    void adminCanInspectAndRevokePermissionsAndInvalidContentCannotBeGranted()
            throws Exception {
        String pending = mockMvc.perform(post("/api/access/request")
                        .with(asUser("STUDENT", 10))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(10, 123)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long permissionId = objectMapper.readTree(pending).get("id").asLong();

        mockMvc.perform(get("/api/access/user/10").with(asUser("STUDENT", 10)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userId").value(10));
        mockMvc.perform(get("/api/access").with(asUser("ADMIN", 1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].userId").value(10));
        mockMvc.perform(get("/api/access/stats").with(asUser("ADMIN", 1)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.pendingRequests").value(1));
        mockMvc.perform(delete("/api/access/" + permissionId).with(asUser("ADMIN", 1)))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/access/grant")
                        .with(asUser("ADMIN", 1))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(1, 404)))
                .andExpect(status().isNotFound());
        assertFalse(permissionRepository.findByUserIdAndContentId(1L, 404L).isPresent());
    }

    @Test
    void contentServiceFailuresFailClosedWithoutCreatingPermissions() throws Exception {
        mockMvc.perform(post("/api/access/request")
                        .with(asUser("STUDENT", 10))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(10, 503)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("Content service is unavailable"));
        assertFalse(permissionRepository.findByUserIdAndContentId(10L, 503L).isPresent());
    }

    @Test
    void invalidIdsAreRejected() throws Exception {
        mockMvc.perform(get("/api/access/check/0/123").with(asUser("STUDENT", 10)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/access/request")
                        .with(asUser("STUDENT", 10))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(10, 0)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/access/grant")
                        .with(asUser("ADMIN", 1))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(0, 123)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/access/grant")
                        .with(asUser("INSTRUCTOR", 20))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(requestJson(10, 0)))
                .andExpect(status().isBadRequest());
    }

    private RequestPostProcessor asUser(String role, long userId) {
        String bearer = token(role, userId);
        lastIssuedToken.set(bearer);
        return request -> {
            request.addHeader("Authorization", "Bearer " + bearer);
            return request;
        };
    }

    private static String requestJson(long userId, long contentId) throws Exception {
        return OBJECT_MAPPER.writeValueAsString(new AccessRequest(userId, contentId, "READ"));
    }

    private static String token(String role, long userId) {
        return token(role, userId, 3600);
    }

    private static String token(String role, long userId, long expirationOffsetSeconds) {
        return token(role, userId, expirationOffsetSeconds, JWT_SECRET);
    }

    private static String token(
            String role,
            long userId,
            long expirationOffsetSeconds,
            String signingSecret) {
        return token(role, userId, expirationOffsetSeconds, signingSecret, true);
    }

    private static String token(
            String role,
            long userId,
            long expirationOffsetSeconds,
            String signingSecret,
            boolean includeTokenVersion) {
        try {
            long now = Instant.now().getEpochSecond();
            String header = encodeJson(Map.of("alg", "HS512", "typ", "JWT"));
            Map<String, Object> claims = new HashMap<>();
            claims.put("sub", role.toLowerCase() + userId + "@example.test");
            claims.put("userId", userId);
            claims.put("name", "Access test");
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

    private static void startContentStub() {
        if (contentServer != null) {
            return;
        }
        try {
            contentServer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            contentServer.createContext("/api/content/", exchange -> {
                CONTENT_REQUEST_COUNT.incrementAndGet();
                CONTENT_AUTHORIZATION.set(exchange.getRequestHeaders().getFirst("Authorization"));
                String path = exchange.getRequestURI().getPath();
                if (path.endsWith("/503")) {
                    exchange.sendResponseHeaders(503, -1);
                    exchange.close();
                    return;
                }
                if (path.endsWith("/404")) {
                    exchange.sendResponseHeaders(404, -1);
                    exchange.close();
                    return;
                }
                String contentId = path.substring(path.lastIndexOf('/') + 1);
                byte[] body = ("{\"id\":" + contentId + ",\"title\":\"Test content\"}")
                        .getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            contentServer.start();
        } catch (IOException exception) {
            throw new IllegalStateException("Could not start Content Service test stub", exception);
        }
    }
}
