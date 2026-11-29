package com.dkp.gateway;

import com.dkp.gateway.config.AuthServiceTokenValidator;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthServiceTokenValidatorTests {

    @Test
    void forwardsBearerTokenAndAcceptsOnlyValidAuthResponse() {
        AtomicReference<org.springframework.web.reactive.function.client.ClientRequest> capturedRequest =
                new AtomicReference<>();
        WebClient webClient = createWebClient(request -> {
            capturedRequest.set(request);
            return Mono.just(jsonResponse(HttpStatus.OK, "{\"valid\":true}"));
        });
        AuthServiceTokenValidator validator = new AuthServiceTokenValidator(webClient, Duration.ofSeconds(1));

        assertTrue(validator.validate("original.jwt.value").block());
        assertEquals("GET", capturedRequest.get().method().name());
        assertEquals("http://auth-service/api/auth/validate", capturedRequest.get().url().toString());
        assertEquals("Bearer original.jwt.value",
                capturedRequest.get().headers().getFirst(HttpHeaders.AUTHORIZATION));
    }

    @Test
    void rejectsFalseMalformedAndUnexpectedAuthResponses() {
        assertFalse(validateResponse(HttpStatus.OK, "{\"valid\":false}"));
        assertFalse(validateResponse(HttpStatus.OK, "{\"valid\":\"true\"}"));
        assertFalse(validateResponse(HttpStatus.OK, "{\"valid\":true,\"extra\":1}"));
        assertFalse(validateResponse(HttpStatus.SERVICE_UNAVAILABLE, "{\"valid\":true}"));
    }

    @Test
    void rejectsWhenAuthServiceIsUnavailableOrTimesOut() {
        WebClient unavailableWebClient = createWebClient(request ->
                Mono.error(new IllegalStateException("service unavailable")));
        AuthServiceTokenValidator unavailableValidator =
                new AuthServiceTokenValidator(unavailableWebClient, Duration.ofSeconds(1));
        assertFalse(unavailableValidator.validate("token").block());

        WebClient slowWebClient = createWebClient(request -> Mono.never());
        AuthServiceTokenValidator timeoutValidator =
                new AuthServiceTokenValidator(slowWebClient, Duration.ofMillis(20));
        assertFalse(timeoutValidator.validate("token").block(Duration.ofSeconds(1)));
    }

    private boolean validateResponse(HttpStatus status, String body) {
        WebClient webClient = createWebClient(request -> Mono.just(jsonResponse(status, body)));
        AuthServiceTokenValidator validator = new AuthServiceTokenValidator(webClient, Duration.ofSeconds(1));
        return validator.validate("token").block();
    }

    private WebClient createWebClient(ExchangeFunction exchangeFunction) {
        return WebClient.builder()
                .baseUrl("http://auth-service")
                .exchangeFunction(exchangeFunction)
                .build();
    }

    private org.springframework.web.reactive.function.client.ClientResponse jsonResponse(
            HttpStatus status, String body) {
        return org.springframework.web.reactive.function.client.ClientResponse.create(status)
                .header(HttpHeaders.CONTENT_TYPE, MediaType.APPLICATION_JSON_VALUE)
                .body(body)
                .build();
    }
}
