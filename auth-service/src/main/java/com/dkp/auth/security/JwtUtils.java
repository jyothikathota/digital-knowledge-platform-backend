package com.dkp.auth.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.Date;

@Component
public class JwtUtils {

    private final SecretKey key;
    private final long expirationMs;

    public JwtUtils(@Value("${jwt.secret}") String secret,
                    @Value("${jwt.expiration-ms:86400000}") long expirationMs) {
        // Create HMAC SHA key from secret bytes
        this.key = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
        this.expirationMs = expirationMs;
    }

    /**
     * Generate JWT token containing email as subject, and role, userId, name, and token version as claims.
     */
    public String generateToken(Long userId, String email, String name, String role, long tokenVersion) {
        Date now = new Date();
        Date expiryDate = new Date(now.getTime() + expirationMs);

        return Jwts.builder()
                .subject(email)
                .claim("userId", userId)
                .claim("name", name)
                .claim("role", role)
                .claim("tokenVersion", tokenVersion)
                .issuedAt(now)
                .expiration(expiryDate)
                .signWith(key)
                .compact();
    }

    /**
     * Extract email (subject) from JWT.
     */
    public String getEmailFromToken(String token) {
        return getClaims(token).getSubject();
    }

    /**
     * Extract role from JWT.
     */
    public String getRoleFromToken(String token) {
        return getClaims(token).get("role", String.class);
    }

    /**
     * Extract userId from JWT.
     */
    public Long getUserIdFromToken(String token) {
        return getLongClaim(getClaims(token), "userId");
    }

    /**
     * Extract token version from JWT.
     */
    public Long getTokenVersionFromToken(String token) {
        return getLongClaim(getClaims(token), "tokenVersion");
    }

    /** Validate the signature, expiry, and required authentication claims. */
    public boolean validateToken(String token) {
        try {
            Claims claims = Jwts.parser()
                    .verifyWith(key)
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();
            Long userId = getLongClaim(claims, "userId");
            Long tokenVersion = getLongClaim(claims, "tokenVersion");
            Object role = claims.get("role");
            return claims.getSubject() != null
                    && !claims.getSubject().isBlank()
                    && userId != null
                    && userId > 0
                    && tokenVersion != null
                    && tokenVersion >= 0
                    && role instanceof String roleValue
                    && !roleValue.isBlank()
                    && claims.getIssuedAt() != null
                    && claims.getExpiration() != null;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    private Claims getClaims(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    private Long getLongClaim(Claims claims, String claimName) {
        Object value = claims.get(claimName);
        if (value instanceof Byte || value instanceof Short
                || value instanceof Integer || value instanceof Long) {
            return ((Number) value).longValue();
        }
        try {
            if (value instanceof BigInteger bigInteger) {
                return bigInteger.longValueExact();
            }
            if (value instanceof BigDecimal bigDecimal) {
                return bigDecimal.longValueExact();
            }
        } catch (ArithmeticException ignored) {
            return null;
        }
        return null;
    }
}
