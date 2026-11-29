package com.dkp.content.security;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.Duration;

@Component
public class AuthServiceTokenValidator {

    private static final Logger logger = LoggerFactory.getLogger(AuthServiceTokenValidator.class);

    private final RestClient restClient;

    public AuthServiceTokenValidator(
            @LoadBalanced RestClient.Builder restClientBuilder,
            @Value("${auth-service.url:http://auth-service}") String authServiceUrl,
            @Value("${auth-service.validation-timeout:2s}") Duration validationTimeout) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(validationTimeout);
        requestFactory.setReadTimeout(validationTimeout);
        this.restClient = restClientBuilder.clone()
                .baseUrl(authServiceUrl)
                .requestFactory(requestFactory)
                .build();
    }

    public boolean isValid(String token) {
        if (token == null || token.isBlank()) {
            return false;
        }

        try {
            JsonNode response = restClient.get()
                    .uri("/api/auth/validate")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + token)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(JsonNode.class);
            return response != null
                    && response.isObject()
                    && response.size() == 1
                    && response.has("valid")
                    && response.get("valid").isBoolean()
                    && response.get("valid").booleanValue();
        } catch (RestClientException exception) {
            logger.warn("Auth Service JWT validation failed; denying request ({})",
                    exception.getClass().getSimpleName());
            return false;
        }
    }
}
