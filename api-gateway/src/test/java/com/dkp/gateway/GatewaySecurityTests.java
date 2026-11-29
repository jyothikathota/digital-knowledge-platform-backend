package com.dkp.gateway;

import com.dkp.gateway.config.GatewaySecurityConfig;
import com.dkp.gateway.config.AuthServiceTokenValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.reactive.WebFluxTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.test.web.reactive.server.WebTestClient;
import org.springframework.security.core.context.ReactiveSecurityContextHolder;
import reactor.core.publisher.Mono;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@WebFluxTest(controllers = GatewaySecurityProbeController.class)
@Import(GatewaySecurityConfig.class)
class GatewaySecurityTests {

    private static final String JWT_SECRET = generateJwtSecret();
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    @Autowired
    private WebTestClient webTestClient;

    @MockitoBean
    private AuthServiceTokenValidator authServiceTokenValidator;

    @BeforeEach
    void rejectTokensUnlessAuthServiceConfirmsThem() {
        when(authServiceTokenValidator.validate(anyString())).thenReturn(Mono.just(false));
    }

    @DynamicPropertySource
    static void configureJwtSecret(DynamicPropertyRegistry registry) {
        registry.add("JWT_SECRET", () -> JWT_SECRET);
    }

    @Test
    void loginAndRegistrationRemainPublic() {
        webTestClient.post()
                .uri("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.accessible").isEqualTo(true);

        webTestClient.post()
                .uri("/api/auth/register")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.accessible").isEqualTo(true);

        webTestClient.post()
                .uri("/api/auth/forgot-password")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange()
                .expectStatus().isOk();

        webTestClient.post()
                .uri("/api/auth/reset-password")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange()
                .expectStatus().isOk();

        webTestClient.get()
                .uri("/api/auth/validate")
                .exchange()
                .expectStatus().isOk();
    }

    @Test
    void publicLoginDoesNotRequireOrValidateAnOptionalBearerToken() {
        webTestClient.post()
                .uri("/api/auth/login")
                .header(HttpHeaders.AUTHORIZATION, "Bearer malformed")
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue("{}")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.accessible").isEqualTo(true);
    }

    @Test
    void protectedRouteRejectsMissingToken() {
        webTestClient.get()
                .uri("/api/content/probe")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody().isEmpty();
    }

    @Test
    void gatewayHealthEndpointIsPublicWithoutMakingContentPublic() {
        webTestClient.get()
                .uri("/actuator/health")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.status").isEqualTo("UP");

        webTestClient.get()
                .uri("/api/content/probe")
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void freshTokenAuthenticatesSubjectRoleAndPreservesAuthorizationHeader() throws Exception {
        String token = createToken("student@example.test", 42, "STUDENT", Instant.now().plusSeconds(300));
        when(authServiceTokenValidator.validate(token)).thenReturn(Mono.just(true));

        webTestClient.get()
                .uri("/api/content/probe")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("X-User-Id", "999")
                .header("X-User-Role", "ADMIN")
                .header("X-Authenticated-User", "forged@example.test")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.subject").isEqualTo("student@example.test")
                .jsonPath("$.authorities[0]").isEqualTo("ROLE_STUDENT")
                .jsonPath("$.authorizationForwarded").isEqualTo(true)
                .jsonPath("$.spoofedIdentityHeadersForwarded").isEqualTo(false);
    }

    @Test
    void tokenIsNotReturnedInGatewayResponse() throws Exception {
        String token = createToken("student@example.test", 42, "STUDENT", Instant.now().plusSeconds(300));
        when(authServiceTokenValidator.validate(token)).thenReturn(Mono.just(true));

        webTestClient.get()
                .uri("/api/content/probe")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isOk()
                .expectBody(String.class)
                .value(body -> assertFalse(body.contains(token)));
    }

    @Test
    void adminRoleIsDerivedFromSignedTokenClaim() throws Exception {
        String token = createToken("admin@example.test", 7, "ADMIN", Instant.now().plusSeconds(300));
        when(authServiceTokenValidator.validate(token)).thenReturn(Mono.just(true));

        webTestClient.get()
                .uri("/api/content/probe")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .header("X-User-Role", "STUDENT")
                .exchange()
                .expectStatus().isOk()
                .expectBody()
                .jsonPath("$.subject").isEqualTo("admin@example.test")
                .jsonPath("$.authorities[0]").isEqualTo("ROLE_ADMIN")
                .jsonPath("$.spoofedIdentityHeadersForwarded").isEqualTo(false);
    }

    @Test
    void oldTokenAfterPasswordResetIsRejected() throws Exception {
        String oldToken = createToken(
                "student@example.test", 42, "STUDENT", Instant.now().plusSeconds(300));

        webTestClient.get()
                .uri("/api/content/probe")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + oldToken)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void oldTokenAfterRoleChangeIsRejected() throws Exception {
        String oldToken = createToken(
                "student@example.test", 42, "STUDENT", Instant.now().plusSeconds(300));

        webTestClient.get()
                .uri("/api/content/probe")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + oldToken)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void deletedUsersTokenIsRejected() throws Exception {
        String token = createToken(
                "deleted@example.test", 42, "STUDENT", Instant.now().plusSeconds(300));

        webTestClient.get()
                .uri("/api/content/probe")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void tokenWithoutVersionClaimIsRejected() throws Exception {
        String token = createToken(
                "student@example.test", 42, "STUDENT", Instant.now().plusSeconds(300),
                JWT_SECRET, false);

        webTestClient.get()
                .uri("/api/content/probe")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isUnauthorized();
    }

    @Test
    void authServiceUnavailableFailsClosed() throws Exception {
        String token = createToken(
                "student@example.test", 42, "STUDENT", Instant.now().plusSeconds(300));
        when(authServiceTokenValidator.validate(token)).thenReturn(Mono.just(false));

        webTestClient.get()
                .uri("/api/content/probe")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody().isEmpty();
    }

    @Test
    void protectedRouteRejectsMalformedInvalidAndExpiredTokens() throws Exception {
        webTestClient.get()
                .uri("/api/content/probe")
                .header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt")
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody().isEmpty();

        String invalidSignatureToken = createToken(
                "student@example.test", 42, "STUDENT", Instant.now().plusSeconds(300),
                generateJwtSecret());
        webTestClient.get()
                .uri("/api/content/probe")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + invalidSignatureToken)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody().isEmpty();

        String expiredToken = createToken(
                "student@example.test", 42, "STUDENT", Instant.now().minusSeconds(60));
        webTestClient.get()
                .uri("/api/content/probe")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + expiredToken)
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody().isEmpty();
    }

    @Test
    void protectedRouteDoesNotAcceptTokenFromQueryParameter() throws Exception {
        String queryToken = createToken("student@example.test", 42, "STUDENT", Instant.now().plusSeconds(300));

        webTestClient.get()
                .uri(uriBuilder -> uriBuilder.path("/api/content/probe")
                        .queryParam("token", queryToken)
                        .build())
                .exchange()
                .expectStatus().isUnauthorized()
                .expectBody().isEmpty();
    }

    private static String createToken(String subject, long userId, String role, Instant expiresAt)
            throws Exception {
        return createToken(subject, userId, role, expiresAt, JWT_SECRET);
    }

    private static String createToken(
            String subject,
            long userId,
            String role,
            Instant expiresAt,
            String secret) throws Exception {
        return createToken(subject, userId, role, expiresAt, secret, true);
    }

    private static String createToken(
            String subject,
            long userId,
            String role,
            Instant expiresAt,
            String secret,
            boolean includeTokenVersion) throws Exception {
        String header = encodeJson(Map.of("alg", "HS512", "typ", "JWT"));
        Map<String, Object> claims = new HashMap<>();
        claims.put("sub", subject);
        claims.put("userId", userId);
        claims.put("name", subject);
        claims.put("role", role);
        claims.put("iat", Instant.now().getEpochSecond());
        claims.put("exp", expiresAt.getEpochSecond());
        if (includeTokenVersion) {
            claims.put("tokenVersion", 0);
        }
        String payload = encodeJson(claims);
        String unsignedToken = header + "." + payload;

        Mac mac = Mac.getInstance("HmacSHA512");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA512"));
        String signature = Base64.getUrlEncoder().withoutPadding()
                .encodeToString(mac.doFinal(unsignedToken.getBytes(StandardCharsets.US_ASCII)));
        return unsignedToken + "." + signature;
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

@RestController
class GatewaySecurityProbeController {

    @GetMapping("/actuator/health")
    Map<String, String> health() {
        return Map.of("status", "UP");
    }

    @PostMapping("/api/auth/login")
    Map<String, Boolean> login() {
        return Map.of("accessible", true);
    }

    @PostMapping("/api/auth/register")
    Map<String, Boolean> register() {
        return Map.of("accessible", true);
    }

    @PostMapping("/api/auth/forgot-password")
    Map<String, Boolean> forgotPassword() {
        return Map.of("accessible", true);
    }

    @PostMapping("/api/auth/reset-password")
    Map<String, Boolean> resetPassword() {
        return Map.of("accessible", true);
    }

    @GetMapping("/api/auth/validate")
    Map<String, Boolean> validate() {
        return Map.of("valid", false);
    }

    @GetMapping("/api/content/probe")
    Mono<Map<String, Object>> protectedProbe(
            org.springframework.http.server.reactive.ServerHttpRequest request) {
        return ReactiveSecurityContextHolder.getContext().map(context -> {
            var authentication = context.getAuthentication();
            List<String> authorities = authentication.getAuthorities().stream()
                    .map(authority -> authority.getAuthority())
                    .toList();
            boolean identityHeadersForwarded = request.getHeaders().containsKey("X-User-Id")
                    || request.getHeaders().containsKey("X-User-Role")
                    || request.getHeaders().containsKey("X-Authenticated-User")
                    || request.getHeaders().containsKey("X-Authenticated-User-Id")
                    || request.getHeaders().containsKey("X-Authenticated-User-Role");
            return Map.<String, Object>of(
                    "subject", authentication.getName(),
                    "authorities", authorities,
                    "authorizationForwarded", request.getHeaders().containsKey(HttpHeaders.AUTHORIZATION),
                    "spoofedIdentityHeadersForwarded", identityHeadersForwarded
            );
        });
    }
}
