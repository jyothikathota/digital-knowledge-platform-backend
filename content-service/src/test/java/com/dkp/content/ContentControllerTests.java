package com.dkp.content;

import com.dkp.content.dto.ContentRequest;
import com.dkp.content.security.AuthServiceTokenValidator;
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
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ContentControllerTests {

    private static final String JWT_SECRET = generateJwtSecret();
    private static final ObjectMapper JWT_OBJECT_MAPPER = new ObjectMapper();
    private static final AtomicReference<Integer> ACCESS_STATUS = new AtomicReference<>(200);
    private static final AtomicReference<String> ACCESS_BODY = new AtomicReference<>("{\"allowed\":false}");
    private static final AtomicReference<String> ACCESS_AUTHORIZATION = new AtomicReference<>();
    private static final AtomicInteger ACCESS_REQUEST_COUNT = new AtomicInteger();
    private static final AtomicReference<String> ACCESS_SERVICE_URL = new AtomicReference<>();
    private static HttpServer accessServer;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private AuthServiceTokenValidator authServiceTokenValidator;

    private final AtomicReference<String> lastIssuedToken = new AtomicReference<>();

    @DynamicPropertySource
    static void configureJwtSecret(DynamicPropertyRegistry registry) {
        startAccessStub();
        registry.add("jwt.secret", () -> JWT_SECRET);
        registry.add("access-service.url", ACCESS_SERVICE_URL::get);
    }

    @BeforeEach
    void resetAccessStub() {
        ACCESS_STATUS.set(200);
        ACCESS_BODY.set("{\"allowed\":false}");
        ACCESS_AUTHORIZATION.set(null);
        ACCESS_REQUEST_COUNT.set(0);
        lastIssuedToken.set(null);
        when(authServiceTokenValidator.isValid(anyString())).thenReturn(true);
    }

    @AfterAll
    static void stopAccessStub() {
        if (accessServer != null) {
            accessServer.stop(0);
        }
    }

    @Test
    void testContentCrudWorkflow() throws Exception {
        ContentRequest createRequest = new ContentRequest(
                "Java Programming",
                "Deepak",
                "BOOK",
                "PROGRAMMING",
                "Java programming learning resource",
                "https://example.com/java"
        );

        // 1. POST /api/content
        String responseContent = mockMvc.perform(post("/api/content")
                        .with(asRole("INSTRUCTOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").exists())
                .andExpect(jsonPath("$.title").value("Java Programming"))
                .andExpect(jsonPath("$.author").value("Deepak"))
                .andReturn().getResponse().getContentAsString();

        Long contentId = objectMapper.readTree(responseContent).get("id").asLong();

        // 2. GET /api/content
        mockMvc.perform(get("/api/content").with(asRole("INSTRUCTOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isArray())
                .andExpect(jsonPath("$[0].resourceUrl").doesNotExist());

        // 3. GET /api/content/{id}
        mockMvc.perform(get("/api/content/" + contentId).with(asRole("INSTRUCTOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Java Programming"));

        // 4. GET /api/content/search?keyword=java
        mockMvc.perform(get("/api/content/search?keyword=java").with(asRole("INSTRUCTOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].title").value("Java Programming"))
                .andExpect(jsonPath("$[0].resourceUrl").doesNotExist());

        // 5. PUT /api/content/{id}
        ContentRequest updateRequest = new ContentRequest(
                "Java Programming Masterclass",
                "Deepak",
                "BOOK",
                "PROGRAMMING",
                "Updated edition",
                "https://example.com/java-updated"
        );

        mockMvc.perform(put("/api/content/" + contentId)
                        .with(asRole("INSTRUCTOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(updateRequest)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Java Programming Masterclass"));

        // 6. DELETE /api/content/{id}
        mockMvc.perform(delete("/api/content/" + contentId).with(asRole("INSTRUCTOR")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.message").value("Content deleted successfully"));

        // 7. GET after delete should return 404
        mockMvc.perform(get("/api/content/" + contentId).with(asRole("INSTRUCTOR")))
                .andExpect(status().isNotFound());
    }

    @Test
    void testCreateContentValidationFailure() throws Exception {
        // Missing title and author
        ContentRequest invalidRequest = new ContentRequest(
                "",
                "",
                "BOOK",
                "PROGRAMMING",
                "Missing details",
                "https://example.com/fail"
        );

        mockMvc.perform(post("/api/content")
                        .with(asRole("INSTRUCTOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(invalidRequest)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void protectedContentEndpointsRejectRequestsWithoutAuthentication() throws Exception {
        ContentRequest request = sampleRequest("Protected resource");

        mockMvc.perform(get("/api/content"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));
        mockMvc.perform(get("/api/content/search?keyword=protected"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/content/1"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/content")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(put("/api/content/1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(delete("/api/content/1"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void studentCanReadCatalogButCannotManageContentEvenWithSpoofedRoleHeader() throws Exception {
        String response = mockMvc.perform(post("/api/content")
                        .with(asRole("INSTRUCTOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sampleRequest("Student read test"))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long contentId = objectMapper.readTree(response).get("id").asLong();
        RequestPostProcessor student = asRole("STUDENT");

        mockMvc.perform(get("/api/content").with(student))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/content/" + contentId).with(student))
                .andExpect(status().isOk());

        ContentRequest request = sampleRequest("Unauthorized student edit");
        mockMvc.perform(post("/api/content")
                        .with(student)
                        .header("X-User-Role", "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden())
                .andExpect(content().string(""))
                .andExpect(result -> assertFalse(result.getResponse().getContentAsString()
                        .contains("Unauthorized student edit")));
        mockMvc.perform(put("/api/content/" + contentId)
                        .with(student)
                        .header("X-User-Role", "ADMIN")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete("/api/content/" + contentId)
                        .with(student)
                        .header("X-User-Role", "ADMIN"))
                .andExpect(status().isForbidden());
    }

    @Test
    void administratorCanCreateUpdateAndDeleteContent() throws Exception {
        ContentRequest createRequest = sampleRequest("Admin created resource");
        String response = mockMvc.perform(post("/api/content")
                        .with(asRole("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(createRequest)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        long contentId = objectMapper.readTree(response).get("id").asLong();

        mockMvc.perform(put("/api/content/" + contentId)
                        .with(asRole("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sampleRequest("Admin updated resource"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.title").value("Admin updated resource"));

        mockMvc.perform(delete("/api/content/" + contentId).with(asRole("ADMIN")))
                .andExpect(status().isOk());
    }

    @Test
    void healthEndpointDoesNotFallThroughToContentIdRoute() throws Exception {
        mockMvc.perform(get("/api/content/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void detailOnlyIncludesUrlWhenAccessServiceExplicitlyAllows() throws Exception {
        long contentId = objectMapper.readTree(createContent("Permission-controlled resource"))
                .get("id").asLong();

        mockMvc.perform(get("/api/content/" + contentId).with(asRole("STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resourceUrl").doesNotExist());

        ACCESS_BODY.set("{\"allowed\":true}");
        mockMvc.perform(get("/api/content/" + contentId).with(asRole("STUDENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.resourceUrl").value("https://example.test/resource"));
        assertEquals("Bearer " + lastIssuedToken.get(), ACCESS_AUTHORIZATION.get());
    }

    @Test
    void accessDependencyFailuresFailClosed() throws Exception {
        long contentId = objectMapper.readTree(createContent("Dependency failure resource"))
                .get("id").asLong();

        for (int statusCode : new int[]{401, 403, 404, 500}) {
            ACCESS_STATUS.set(statusCode);
            mockMvc.perform(get("/api/content/" + contentId).with(asRole("STUDENT")))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.message").value("Access service is unavailable"));
        }

        ACCESS_STATUS.set(200);
        ACCESS_BODY.set("not-json");
        mockMvc.perform(get("/api/content/" + contentId).with(asRole("STUDENT")))
                .andExpect(status().isServiceUnavailable());

        ACCESS_BODY.set("{\"allowed\":true}");
        ACCESS_STATUS.set(-1);
        mockMvc.perform(get("/api/content/" + contentId).with(asRole("STUDENT")))
                .andExpect(status().isServiceUnavailable());

        ACCESS_STATUS.set(408);
        ACCESS_BODY.set("{\"allowed\":false}");
        mockMvc.perform(get("/api/content/" + contentId).with(asRole("STUDENT")))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    void missingContentReturnsNotFoundWithoutCallingAccessService() throws Exception {
        mockMvc.perform(get("/api/content/999999").with(asRole("STUDENT")))
                .andExpect(status().isNotFound());
        assertEquals(0, ACCESS_REQUEST_COUNT.get());
    }

    @Test
    void malformedAndExpiredTokensAreRejectedWithoutDetails() throws Exception {
        mockMvc.perform(get("/api/content")
                        .header("Authorization", "Bearer malformed"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));

        mockMvc.perform(get("/api/content")
                        .header("Authorization", "Bearer " + createToken("STUDENT", -60, JWT_SECRET)))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));
    }

    @Test
    void staleTokensAfterPasswordResetRoleChangeOrDeletionAreRejected() throws Exception {
        for (String email : new String[]{
                "password-reset@example.test",
                "role-changed@example.test",
                "deleted@example.test"
        }) {
            String token = createToken(email, "STUDENT", 300, JWT_SECRET, true);
            when(authServiceTokenValidator.isValid(token)).thenReturn(false);
            mockMvc.perform(get("/api/content")
                            .header("Authorization", "Bearer " + token))
                    .andExpect(status().isUnauthorized())
                    .andExpect(content().string(""));
        }
    }

    @Test
    void versionlessTokenIsRejected() throws Exception {
        String token = createToken("versionless@example.test", "STUDENT", 300, JWT_SECRET, false);
        when(authServiceTokenValidator.isValid(token)).thenReturn(false);

        mockMvc.perform(get("/api/content")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));
    }

    @Test
    void authServiceValidationFailureDeniesProtectedRequest() throws Exception {
        String token = createToken("unavailable-auth@example.test", "STUDENT", 300, JWT_SECRET, true);
        when(authServiceTokenValidator.isValid(token)).thenReturn(false);

        mockMvc.perform(get("/api/content")
                        .header("Authorization", "Bearer " + token))
                .andExpect(status().isUnauthorized())
                .andExpect(content().string(""));
    }

    private RequestPostProcessor asRole(String role) {
        String token = createToken(role);
        lastIssuedToken.set(token);
        return request -> {
            request.addHeader("Authorization", "Bearer " + token);
            return request;
        };
    }

    private String createContent(String title) throws Exception {
        return mockMvc.perform(post("/api/content")
                        .with(asRole("INSTRUCTOR"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(sampleRequest(title))))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
    }

    private static ContentRequest sampleRequest(String title) {
        return new ContentRequest(
                title,
                "Knowledge Commons",
                "BOOK",
                "PROGRAMMING",
                "Security test resource",
                "https://example.test/resource"
        );
    }

    private static String createToken(String role) {
        return createToken(role.toLowerCase() + "@example.test", role, 300, JWT_SECRET, true);
    }

    private static String createToken(String role, long expirationOffsetSeconds, String signingSecret) {
        return createToken(role.toLowerCase() + "@example.test", role,
                expirationOffsetSeconds, signingSecret, true);
    }

    private static String createToken(
            String subject,
            String role,
            long expirationOffsetSeconds,
            String signingSecret,
            boolean includeTokenVersion) {
        try {
            long now = Instant.now().getEpochSecond();
            String header = encodeJson(Map.of("alg", "HS512", "typ", "JWT"));
            Map<String, Object> claims = new HashMap<>();
            claims.put("sub", subject);
            claims.put("userId", 42);
            claims.put("name", "Security test");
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
                .encodeToString(JWT_OBJECT_MAPPER.writeValueAsBytes(value));
    }

    private static String generateJwtSecret() {
        byte[] secretBytes = new byte[64];
        new SecureRandom().nextBytes(secretBytes);
        return Base64.getEncoder().encodeToString(secretBytes);
    }

    private static void startAccessStub() {
        if (accessServer != null) {
            return;
        }
        try {
            accessServer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
            ACCESS_SERVICE_URL.set("http://localhost:" + accessServer.getAddress().getPort());
            accessServer.createContext("/api/access/permission-check/", exchange -> {
                ACCESS_REQUEST_COUNT.incrementAndGet();
                ACCESS_AUTHORIZATION.set(exchange.getRequestHeaders().getFirst("Authorization"));
                int statusCode = ACCESS_STATUS.get();
                if (statusCode == -1) {
                    exchange.close();
                    return;
                }
                if (statusCode == 408) {
                    try {
                        Thread.sleep(2500);
                    } catch (InterruptedException exception) {
                        Thread.currentThread().interrupt();
                    }
                    statusCode = 200;
                    ACCESS_BODY.set("{\"allowed\":false}");
                }
                byte[] body = ACCESS_BODY.get().getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(statusCode, body.length);
                exchange.getResponseBody().write(body);
                exchange.close();
            });
            accessServer.start();
        } catch (IOException exception) {
            throw new IllegalStateException("Could not start Access Service test stub", exception);
        }
    }
}
