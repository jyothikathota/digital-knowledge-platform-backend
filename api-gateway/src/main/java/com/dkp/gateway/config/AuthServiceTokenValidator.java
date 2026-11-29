package com.dkp.gateway.config;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import java.time.Duration;

public class AuthServiceTokenValidator {

    private static final Logger logger = LoggerFactory.getLogger(AuthServiceTokenValidator.class);

    private final WebClient webClient;
    private final Duration timeout;

    public AuthServiceTokenValidator(WebClient webClient, Duration timeout) {
        this.webClient = webClient;
        this.timeout = timeout;
    }

    public Mono<Boolean> validate(String token) {
        if (token == null || token.isBlank()) {
            return Mono.just(false);
        }

        return webClient.get()
                .uri("/api/auth/validate")
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .bodyToMono(JsonNode.class)
                .map(this::isValidResponse)
                .defaultIfEmpty(false)
                .timeout(timeout)
                .onErrorResume(error -> {
                    logger.warn("Auth Service JWT validation failed; denying request ({})",
                            error.getClass().getSimpleName());
                    return Mono.just(false);
                });
    }

    private boolean isValidResponse(JsonNode response) {
        return response != null
                && response.isObject()
                && response.size() == 1
                && response.has("valid")
                && response.get("valid").isBoolean()
                && response.get("valid").booleanValue();
    }
}
