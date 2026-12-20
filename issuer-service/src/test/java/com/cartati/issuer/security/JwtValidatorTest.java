package com.cartati.issuer.security;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class JwtValidatorTest {

    private JwtProperties properties;
    private JwtValidator validator;
    private UUID userId;

    // Clés fictives réservées aux tests
    private static final String SECRET =
            "01234567890123456789012345678901";

    private static final String OTHER_SECRET =
            "abcdefghijklmnopqrstuvwxyz123456";

    @BeforeEach
    void setUp() {
        properties = new JwtProperties();
        properties.setSecret(SECRET);

        validator = new JwtValidator(properties);
        userId = UUID.randomUUID();
    }

    private String generateToken(
            String role,
            boolean mustChangePassword,
            Instant expiration,
            String secret) {

        var builder = Jwts.builder()
                .subject(userId.toString())
                .claim("role", role)
                .claim("mustChangePassword", mustChangePassword)
                .issuedAt(Date.from(Instant.now()));

        if (expiration != null) {
            builder.expiration(Date.from(expiration));
        }

        return builder.signWith(
                        Keys.hmacShaKeyFor(
                                secret.getBytes(StandardCharsets.UTF_8)))
                .compact();
    }

    @Test
    void shouldAcceptValidClientToken() {
        String token = generateToken(
                "CLIENT", false,
                Instant.now().plusSeconds(300), SECRET);

        assertEquals(userId,
                validator.validateClient("Bearer " + token));
    }

    @Test
    void shouldRejectMissingToken() {
        assertRejected(401, null);
    }

    @Test
    void shouldRejectExpiredToken() {
        String token = generateToken(
                "CLIENT", false,
                Instant.now().minusSeconds(60), SECRET);

        assertRejected(401, "Bearer " + token);
    }

    @Test
    void shouldRejectInvalidSignature() {
        String token = generateToken(
                "CLIENT", false,
                Instant.now().plusSeconds(300), OTHER_SECRET);

        assertRejected(401, "Bearer " + token);
    }

    @Test
    void shouldRejectAdminRole() {
        String token = generateToken(
                "ADMIN", false,
                Instant.now().plusSeconds(300), SECRET);

        assertRejected(403, "Bearer " + token);
    }

    @Test
    void shouldRejectTemporaryPassword() {
        String token = generateToken(
                "CLIENT", true,
                Instant.now().plusSeconds(300), SECRET);

        assertRejected(403, "Bearer " + token);
    }

    @Test
    void shouldRejectMissingExpiration() {
        String token = generateToken(
                "CLIENT", false, null, SECRET);

        assertRejected(401, "Bearer " + token);
    }

    @Test
    void shouldRejectMissingSecret() {
        String token = generateToken(
                "CLIENT", false,
                Instant.now().plusSeconds(300), SECRET);

        properties.setSecret("");

        assertRejected(503, "Bearer " + token);
    }

    private void assertRejected(int status, String authorization) {

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> validator.validateClient(authorization));

        assertEquals(status, exception.getStatusCode().value());
    }

    @Test
    void validateStaff_accepteAdminEtAgent_refusePorteur() {
        String admin = generateToken("ADMIN", false, Instant.now().plusSeconds(300), SECRET);
        String agent = generateToken("AGENT", false, Instant.now().plusSeconds(300), SECRET);
        String client = generateToken("CLIENT", false, Instant.now().plusSeconds(300), SECRET);
        assertEquals(userId, validator.validateStaff("Bearer " + admin));
        assertEquals(userId, validator.validateStaff("Bearer " + agent));
        org.springframework.web.server.ResponseStatusException ex = org.junit.jupiter.api.Assertions.assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> validator.validateStaff("Bearer " + client));
        assertEquals(org.springframework.http.HttpStatus.FORBIDDEN, ex.getStatusCode());
    }

    @Test
    void validateClient_refuseLePersonnel() {
        String admin = generateToken("ADMIN", false, Instant.now().plusSeconds(300), SECRET);
        org.springframework.web.server.ResponseStatusException ex = org.junit.jupiter.api.Assertions.assertThrows(
                org.springframework.web.server.ResponseStatusException.class,
                () -> validator.validateClient("Bearer " + admin));
        assertEquals(org.springframework.http.HttpStatus.FORBIDDEN, ex.getStatusCode());
    }
}
