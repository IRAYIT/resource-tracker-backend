package com.ikonicit.resource.tracker.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

@Service
public class JwtService {

    public static final String SCOPE_FULL = "FULL";
    public static final String SCOPE_PASSWORD = "PASSWORD";
    public static final String SCOPE_VERIFY_EMAIL = "VERIFY_EMAIL";

    private static final String ISSUER = "candidate-tracker";
    private static final Duration LIMITED_TTL = Duration.ofMinutes(15);

    private final SecretKey key;
    private final Duration ttl;

    public JwtService(@Value("${app.security.jwt-secret}") String secret,
                      @Value("${app.security.jwt-expiry-minutes:480}") long expiryMinutes) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            throw new IllegalStateException("JWT_SECRET must be at least 32 characters long");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
        this.ttl = Duration.ofMinutes(expiryMinutes);
    }

    /**
     * @param scope FULL for a normal login. PASSWORD (logged in with the default password) and
     *              VERIFY_EMAIL (email not verified yet) give a short-lived token that only works
     *              for the one step it is meant for.
     */
    public String issue(Integer resourceId, String scope) {
        Instant now = Instant.now();
        Duration life = SCOPE_FULL.equals(scope) ? ttl : LIMITED_TTL;
        return Jwts.builder()
                .issuer(ISSUER)
                .subject(String.valueOf(resourceId))
                .id(UUID.randomUUID().toString())
                .claim("scope", scope)
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plus(life)))
                .signWith(key)
                .compact();
    }

    /** Throws JwtException if the token is invalid, tampered with or expired. */
    public Claims parse(String token) {
        return Jwts.parser()
                .verifyWith(key)
                .requireIssuer(ISSUER)
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }
}