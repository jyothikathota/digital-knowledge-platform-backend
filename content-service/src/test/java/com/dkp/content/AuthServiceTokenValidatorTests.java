package com.dkp.content;

import com.dkp.content.security.AuthServiceTokenValidator;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AuthServiceTokenValidatorTests {

    private final AtomicInteger status = new AtomicInteger(200);
    private final AtomicReference<String> body = new AtomicReference<>("{\"valid\":true}");
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicLong responseDelayMillis = new AtomicLong();
    private HttpServer server;

    @BeforeEach
    void startStub() throws IOException {
        server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/api/auth/validate", exchange -> {
            authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
            long delay = responseDelayMillis.get();
            if (delay > 0) {
                try {
                    Thread.sleep(delay);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }
            byte[] response = body.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            try {
                exchange.sendResponseHeaders(status.get(), response.length);
                exchange.getResponseBody().write(response);
            } catch (IOException ignored) {
                exchange.close();
            }
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopStub() {
        server.stop(0);
    }

    @Test
    void forwardsOriginalBearerTokenAndAcceptsExactValidResponse() {
        AuthServiceTokenValidator validator = createValidator(Duration.ofSeconds(1));

        assertTrue(validator.isValid("original.jwt.token"));
        assertEquals("Bearer original.jwt.token", authorization.get());
    }

    @Test
    void rejectsFalseMalformedUnexpectedAndErrorResponses() {
        AuthServiceTokenValidator validator = createValidator(Duration.ofSeconds(1));

        body.set("{\"valid\":false}");
        assertFalse(validator.isValid("token"));
        body.set("{\"valid\":\"true\"}");
        assertFalse(validator.isValid("token"));
        body.set("{\"valid\":true,\"extra\":1}");
        assertFalse(validator.isValid("token"));
        body.set("not-json");
        assertFalse(validator.isValid("token"));
        status.set(503);
        body.set("{\"valid\":true}");
        assertFalse(validator.isValid("token"));
    }

    @Test
    void rejectsWhenAuthServiceIsUnavailableOrTimesOut() {
        HttpServer unavailableServer;
        try {
            unavailableServer = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        } catch (IOException exception) {
            throw new IllegalStateException("Could not reserve Auth Service test port", exception);
        }
        int unavailablePort = unavailableServer.getAddress().getPort();
        unavailableServer.stop(0);
        AuthServiceTokenValidator unavailableValidator = new AuthServiceTokenValidator(
                RestClient.builder(),
                "http://localhost:" + unavailablePort,
                Duration.ofMillis(100));
        assertFalse(unavailableValidator.isValid("token"));

        responseDelayMillis.set(200);
        AuthServiceTokenValidator timeoutValidator = createValidator(Duration.ofMillis(20));
        assertFalse(timeoutValidator.isValid("token"));
    }

    private AuthServiceTokenValidator createValidator(Duration timeout) {
        return new AuthServiceTokenValidator(
                RestClient.builder(),
                "http://localhost:" + server.getAddress().getPort(),
                timeout);
    }
}
