package com.dkp.gateway.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.client.loadbalancer.LoadBalanced;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.ReactiveAuthenticationManager;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.ReactiveJwtAuthenticationConverterAdapter;
import org.springframework.security.oauth2.server.resource.authentication.JwtReactiveAuthenticationManager;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.security.oauth2.server.resource.web.server.authentication.ServerBearerTokenAuthenticationConverter;
import org.springframework.security.web.server.authentication.ServerAuthenticationConverter;
import org.springframework.security.web.server.ServerAuthenticationEntryPoint;
import org.springframework.security.web.server.authorization.ServerAccessDeniedHandler;
import org.springframework.util.StringUtils;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.reactive.function.client.WebClient;
import reactor.core.publisher.Mono;

import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Configuration
@EnableWebFluxSecurity
public class GatewaySecurityConfig {

    private static final String AUTH_SERVICE_PREFIX = "/auth-service";
    private static final Set<String> SPOOFABLE_IDENTITY_HEADERS = Set.of(
            "X-User-Id",
            "X-User-Role",
            "X-Authenticated-User",
            "X-Authenticated-User-Id",
            "X-Authenticated-User-Role"
    );

    @Bean
    public ReactiveJwtDecoder jwtDecoder(@Value("${jwt.secret}") String secret) {
        byte[] keyBytes = secret.getBytes(StandardCharsets.UTF_8);
        MacAlgorithm algorithm;
        if (keyBytes.length >= 64) {
            algorithm = MacAlgorithm.HS512;
        } else if (keyBytes.length >= 48) {
            algorithm = MacAlgorithm.HS384;
        } else if (keyBytes.length >= 32) {
            algorithm = MacAlgorithm.HS256;
        } else {
            throw new IllegalArgumentException("JWT_SECRET must be at least 32 bytes");
        }

        SecretKeySpec key = new SecretKeySpec(keyBytes, algorithm.getName());
        return NimbusReactiveJwtDecoder.withSecretKey(key)
                .macAlgorithm(algorithm)
                .build();
    }

    @Bean
    public Converter<Jwt, Mono<AbstractAuthenticationToken>> jwtAuthenticationConverter() {
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(jwt -> {
            String role = jwt.getClaimAsString("role");
            if (!StringUtils.hasText(role)) {
                return List.of();
            }
            return List.of(new SimpleGrantedAuthority("ROLE_" + role.toUpperCase(Locale.ROOT)));
        });
        return new ReactiveJwtAuthenticationConverterAdapter(converter);
    }

    @Bean
    @LoadBalanced
    public WebClient.Builder authServiceWebClientBuilder() {
        return WebClient.builder();
    }

    @Bean
    public AuthServiceTokenValidator authServiceTokenValidator(
            WebClient.Builder authServiceWebClientBuilder,
            @Value("${auth.validation.timeout:2s}") Duration validationTimeout) {
        WebClient webClient = authServiceWebClientBuilder.clone()
                .baseUrl("http://auth-service")
                .build();
        return new AuthServiceTokenValidator(webClient, validationTimeout);
    }

    @Bean
    public ReactiveAuthenticationManager jwtAuthenticationManager(
            ReactiveJwtDecoder jwtDecoder,
            Converter<Jwt, Mono<AbstractAuthenticationToken>> jwtAuthenticationConverter,
            AuthServiceTokenValidator authServiceTokenValidator) {
        JwtReactiveAuthenticationManager localJwtAuthenticationManager =
                new JwtReactiveAuthenticationManager(jwtDecoder);
        localJwtAuthenticationManager.setJwtAuthenticationConverter(jwtAuthenticationConverter);

        return authentication -> {
            if (!(authentication instanceof BearerTokenAuthenticationToken bearerToken)) {
                return Mono.error(new BadCredentialsException("Invalid bearer token"));
            }

            return localJwtAuthenticationManager.authenticate(authentication)
                    .flatMap(authenticated -> authServiceTokenValidator.validate(bearerToken.getToken())
                            .filter(Boolean.TRUE::equals)
                            .switchIfEmpty(Mono.error(new BadCredentialsException("Invalid bearer token")))
                            .thenReturn(authenticated));
        };
    }

    @Bean
    public ServerAuthenticationConverter bearerTokenConverter() {
        ServerBearerTokenAuthenticationConverter bearerConverter =
                new ServerBearerTokenAuthenticationConverter();
        return exchange -> isPublicAuthenticationEndpoint(exchange)
                ? Mono.empty()
                : bearerConverter.convert(exchange);
    }

    private WebFilter removeUntrustedIdentityHeaders() {
        return (exchange, chain) -> {
            var request = exchange.getRequest().mutate()
                    .headers(headers -> SPOOFABLE_IDENTITY_HEADERS.forEach(headers::remove))
                    .build();
            return chain.filter(exchange.mutate().request(request).build());
        };
    }

    @Bean
    public SecurityWebFilterChain securityWebFilterChain(
            ServerHttpSecurity http,
            ServerAuthenticationConverter bearerTokenConverter,
            ReactiveAuthenticationManager jwtAuthenticationManager) {
        WebFilter removeUntrustedIdentityHeaders = removeUntrustedIdentityHeaders();
        ServerAuthenticationEntryPoint authenticationEntryPoint = (exchange, exception) -> {
            exchange.getResponse().setStatusCode(HttpStatus.UNAUTHORIZED);
            return exchange.getResponse().setComplete();
        };
        ServerAccessDeniedHandler accessDeniedHandler = (exchange, exception) -> {
            exchange.getResponse().setStatusCode(HttpStatus.FORBIDDEN);
            return exchange.getResponse().setComplete();
        };

        return http
                .csrf(ServerHttpSecurity.CsrfSpec::disable)
                .addFilterAfter(removeUntrustedIdentityHeaders, SecurityWebFiltersOrder.AUTHENTICATION)
                .authorizeExchange(exchanges -> exchanges
                        .pathMatchers(HttpMethod.OPTIONS, "/**").permitAll()
                        .pathMatchers(HttpMethod.POST,
                                "/api/auth/register",
                                "/api/auth/login",
                                "/api/auth/forgot-password",
                                "/api/auth/reset-password",
                                AUTH_SERVICE_PREFIX + "/api/auth/register",
                                AUTH_SERVICE_PREFIX + "/api/auth/login",
                                AUTH_SERVICE_PREFIX + "/api/auth/forgot-password",
                                AUTH_SERVICE_PREFIX + "/api/auth/reset-password"
                        ).permitAll()
                        .pathMatchers(HttpMethod.GET,
                                "/api/auth/validate",
                                AUTH_SERVICE_PREFIX + "/api/auth/validate",
                                "/actuator/health"
                        ).permitAll()
                        .anyExchange().authenticated()
                )
                .oauth2ResourceServer(oauth2 -> oauth2
                        .bearerTokenConverter(bearerTokenConverter)
                        .jwt(jwt -> jwt.authenticationManager(jwtAuthenticationManager))
                        .authenticationEntryPoint(authenticationEntryPoint)
                )
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint(authenticationEntryPoint)
                        .accessDeniedHandler(accessDeniedHandler)
                )
                .build();
    }

    private boolean isPublicAuthenticationEndpoint(ServerWebExchange exchange) {
        String path = exchange.getRequest().getPath().pathWithinApplication().value();
        if (path.startsWith(AUTH_SERVICE_PREFIX + "/")) {
            path = path.substring(AUTH_SERVICE_PREFIX.length());
        }

        HttpMethod method = exchange.getRequest().getMethod();
        if (HttpMethod.POST.equals(method)) {
            return Set.of(
                    "/api/auth/register",
                    "/api/auth/login",
                    "/api/auth/forgot-password",
                    "/api/auth/reset-password"
            ).contains(path);
        }
        return HttpMethod.GET.equals(method)
                && Set.of("/api/auth/validate", "/actuator/health").contains(path);
    }
}
