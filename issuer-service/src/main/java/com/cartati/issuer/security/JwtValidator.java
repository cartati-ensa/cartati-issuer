package com.cartati.issuer.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Vérifie le JWT émis par le socle (user-service) : signature, expiration, claims obligatoires,
 * mot de passe provisoire déjà changé, puis le rôle attendu.
 */
@Component
public class JwtValidator {

    /** Rôles du personnel de la banque autorisés à gérer comptes et cartes. */
    private static final Set<String> STAFF_ROLES = Set.of("ADMIN", "AGENT");

    private final JwtProperties properties;

    public JwtValidator(JwtProperties properties) {
        this.properties = properties;
    }

    /** Porteur (rôle CLIENT) : consultation OTP, opposition de sa propre carte. */
    public UUID validateClient(String authorization) {
        return validate(authorization, Set.of("CLIENT"), "Operation reservee aux clients");
    }

    /** Personnel de la banque (ADMIN ou AGENT) : création de comptes et émission de cartes. */
    public UUID validateStaff(String authorization) {
        return validate(authorization, STAFF_ROLES, "Operation reservee au personnel de la banque");
    }

    /**
     * L'identifiant de l'appelant s'il fait partie du personnel, sinon vide. À compléter par
     * {@link #validateClient} : c'est lui qui refuse un jeton absent, invalide ou d'un autre rôle.
     */
    public Optional<UUID> staffId(String authorization) {
        try {
            return Optional.of(validateStaff(authorization));
        } catch (ResponseStatusException notStaff) {
            return Optional.empty();
        }
    }

    private UUID validate(String authorization, Set<String> allowedRoles, String forbiddenMessage) {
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

        Object role = claims.get("role");
        if (!(role instanceof String roleName) || !allowedRoles.contains(roleName)) {
            throw new ResponseStatusException(
                    HttpStatus.FORBIDDEN,
                    forbiddenMessage);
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
