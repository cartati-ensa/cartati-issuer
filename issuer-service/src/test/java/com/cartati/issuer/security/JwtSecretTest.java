package com.cartati.issuer.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.oauth2.jwt.JwtDecoder;

class JwtSecretTest {

    /** user-service signe en HS256, HS384 ou HS512 selon la longueur du secret : les trois doivent passer. */
    @ParameterizedTest
    @ValueSource(ints = {32, 47, 48, 63, 64, 100})
    void acceptsTokensSignedWithAnySecretLength(int length) {
        String secret = "k".repeat(length);
        String subject = UUID.randomUUID().toString();
        String token = Jwts.builder().subject(subject).claim("role", "CLIENT").claim("mustChangePassword", false)
                .expiration(Date.from(Instant.now().plusSeconds(300)))
                .signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8))).compact();

        assertEquals(subject, decoder(secret).decode(token).getSubject());
    }

    /** Pas une erreur de jeton : SecurityConfig répond 503. */
    @Test
    void withoutASecretAuthenticationIsUnavailable() {
        for (String secret : new String[]{null, "", "trop-court"}) {
            assertThrows(AuthenticationException.class, () -> decoder(secret).decode("a.b.c"));
        }
    }

    private static JwtDecoder decoder(String secret) {
        JwtProperties properties = new JwtProperties();
        properties.setSecret(secret);
        return new SecurityConfig().jwtDecoder(properties);
    }
}
