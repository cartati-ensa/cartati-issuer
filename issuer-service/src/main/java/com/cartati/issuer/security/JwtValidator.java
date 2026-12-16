
package com.cartati.issuer.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

@Component
public class JwtValidator {

    private final JwtProperties properties;

    public JwtValidator(JwtProperties properties) {
        this.properties = properties;
    }

    public UUID validateClient(String authorization) {

        if (authorization == null
                || !authorization.startsWith("Bearer ")) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Token JWT absent");
        }

        String secret = properties.getSecret();

        if (secret == null || secret.length() < 32) {
            throw new ResponseStatusException(
                    HttpStatus.SERVICE_UNAVAILABLE,
                    "Authentification indisponible");
        }

        String token = authorization.substring(7);

        Claims claims;
        UUID userId;

        try {
            claims = Jwts.parser()
                    .verifyWith(Keys.hmacShaKeyFor(
                            secret.getBytes(StandardCharsets.UTF_8)))
                    .build()
                    .parseSignedClaims(token)
                    .getPayload();

            userId = UUID.fromString(claims.getSubject());

            if (claims.getExpiration() == null) {
                throw new IllegalArgumentException(
                        "Expiration manquante");
            }

            if (claims.get("mustChangePassword", Boolean.class) == null) {
                throw new IllegalArgumentException(
                        "Claim obligatoire manquant");
            }

        } catch (JwtException | IllegalArgumentException |
                 NullPointerException e) {

            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Token JWT invalide ou expire");
        }

        if (!"CLIENT".equals(claims.get("role"))) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Operation reservee aux clients");
        }

        if (!Boolean.FALSE.equals(
                claims.get("mustChangePassword"))) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    "Changement de mot de passe obligatoire");
        }

        return userId;
    }
}
