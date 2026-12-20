package com.cartati.issuer.security;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/** Jetons de test signés avec un secret fictif (réservé aux tests). */
public final class TestJwt {

    public static final String SECRET = "01234567890123456789012345678901";

    private TestJwt() {
    }

    public static String bearer(String role) {
        return bearer(role, UUID.randomUUID());
    }

    public static String bearer(String role, UUID userId) {
        String token = Jwts.builder()
                .subject(userId.toString())
                .claim("role", role)
                .claim("mustChangePassword", false)
                .issuedAt(Date.from(Instant.now()))
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();
        return "Bearer " + token;
    }
}
