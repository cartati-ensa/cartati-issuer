package com.cartati.issuer.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.authorization.AuthorityAuthorizationManager;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationManagers;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.HandlerExceptionResolver;

/**
 * CFL-76 : Spring Security vérifie le jeton du socle et le rôle, avant le contrôleur.
 *
 * <ul>
 *   <li>espace porteur : CLIENT ;</li>
 *   <li>agence et réconciliation : ADMIN ou AGENT ;</li>
 *   <li>opposition : le client pour sa carte, ou le personnel ;</li>
 *   <li>routes du switch : aucun jeton, comme avant. Elles restent internes, la Gateway ne les expose pas.</li>
 * </ul>
 * Jeton absent ou invalide : 401. Mauvais rôle ou mot de passe provisoire : 403.
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    private static final String CARDHOLDER = "/api/v1/cardholder/**";
    private static final String BLOCK_CARD = "/api/issuer/cards/*/block";

    /** Routes avec un utilisateur connecté. */
    @Bean
    @Order(1)
    SecurityFilterChain userRoutes(
            HttpSecurity http,
            JwtDecoder jwtDecoder,
            @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors) throws Exception {
        AuthenticationEntryPoint unauthorized = (request, response, failure) -> {
            if (failure instanceof SecretMissingException) {
                reject(errors, request, response, HttpStatus.SERVICE_UNAVAILABLE, "Authentification indisponible");
            } else {
                // Spring Security signale ainsi une requête sans jeton
                boolean missing = failure instanceof InsufficientAuthenticationException;
                reject(errors, request, response, HttpStatus.UNAUTHORIZED,
                        missing ? "Token JWT absent" : "Token JWT invalide ou expire");
            }
        };
        AccessDeniedHandler forbidden = (request, response, denied) ->
                reject(errors, request, response, HttpStatus.FORBIDDEN, reason(request));

        return stateless(http)
                .securityMatcher(CARDHOLDER, "/api/issuer/**", "/api/v1/reconciliation/**")
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers(CARDHOLDER).access(only("CLIENT"))
                        .requestMatchers(BLOCK_CARD).access(only("CLIENT", "ADMIN", "AGENT"))
                        .anyRequest().access(only("ADMIN", "AGENT")))
                .oauth2ResourceServer(server -> server
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden)
                        .jwt(jwt -> jwt
                                .decoder(jwtDecoder)
                                .jwtAuthenticationConverter(SecurityConfig::user)))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden))
                .build();
    }

    /** Routes sans utilisateur. Une nouvelle route oubliée ici est refusée, au lieu d'être ouverte à tous. */
    @Bean
    @Order(2)
    SecurityFilterChain internalRoutes(HttpSecurity http) throws Exception {
        return stateless(http)
                .authorizeHttpRequests(routes -> routes
                        .requestMatchers(
                                "/api/v1/authorizations/**", "/api/v1/captures/**",
                                "/api/v1/reversals/**", "/api/v1/refunds/**").permitAll()
                        .requestMatchers("/actuator/**", "/error").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/v3/api-docs.yaml", "/swagger-ui/**", "/swagger-ui.html")
                        .permitAll()
                        .anyRequest().denyAll())
                .build();
    }

    /**
     * Même secret et même algorithme que user-service : JJWT y choisit HS256, HS384 ou HS512 selon la longueur
     * du secret. Sans secret, le service démarre et les paiements passent ; seules les routes avec jeton répondent 503.
     */
    @Bean
    JwtDecoder jwtDecoder(JwtProperties properties) {
        byte[] secret = properties.getSecret() == null
                ? new byte[0] : properties.getSecret().getBytes(StandardCharsets.UTF_8);
        if (secret.length < 32) {
            return token -> {
                throw new SecretMissingException();
            };
        }
        MacAlgorithm algorithm = secret.length >= 64 ? MacAlgorithm.HS512
                : secret.length >= 48 ? MacAlgorithm.HS384 : MacAlgorithm.HS256;
        SecretKey key = new SecretKeySpec(secret, algorithm.getName().replace("HS", "HmacSHA"));
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(algorithm).build();
        // Par défaut, Spring accepte un jeton 60 s après son expiration
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                new JwtTimestampValidator(Duration.ZERO), SecurityConfig::requiredClaims));
        return decoder;
    }

    /** Ni session ni cookie : le jeton est envoyé à chaque requête, une attaque CSRF n'a rien à exploiter. */
    private static HttpSecurity stateless(HttpSecurity http) throws Exception {
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
    }

    private static OAuth2TokenValidatorResult requiredClaims(Jwt jwt) {
        if (jwt.getExpiresAt() != null
                && jwt.getClaims().get("mustChangePassword") instanceof Boolean
                && isUuid(jwt.getSubject())) {
            return OAuth2TokenValidatorResult.success();
        }
        return OAuth2TokenValidatorResult.failure(
                new OAuth2Error(OAuth2ErrorCodes.INVALID_TOKEN, "Claim obligatoire manquant", null));
    }

    private static boolean isUuid(String value) {
        try {
            return value != null && UUID.fromString(value) != null;
        } catch (IllegalArgumentException notUuid) {
            return false;
        }
    }

    private static JwtAuthenticationToken user(Jwt jwt) {
        return new JwtAuthenticationToken(jwt, jwt.getClaims().get("role") instanceof String role
                ? List.of(new SimpleGrantedAuthority("ROLE_" + role)) : List.of());
    }

    private static AuthorizationManager<RequestAuthorizationContext> only(String... roles) {
        return AuthorizationManagers.allOf(
                AuthorityAuthorizationManager.hasAnyRole(roles),
                (user, context) -> new AuthorizationDecision(hasOwnPassword(user.get())));
    }

    private static boolean hasOwnPassword(Authentication user) {
        return user instanceof JwtAuthenticationToken token
                && Boolean.FALSE.equals(token.getToken().getClaims().get("mustChangePassword"));
    }

    private static String reason(HttpServletRequest request) {
        if (request.getUserPrincipal() instanceof Authentication user && !hasOwnPassword(user)) {
            return "Changement de mot de passe obligatoire";
        }
        return request.getRequestURI().startsWith("/api/v1/cardholder/") || request.getRequestURI().endsWith("/block")
                ? "Operation reservee aux clients" : "Operation reservee au personnel de la banque";
    }

    /** Même format d'erreur que le reste de l'API (GlobalExceptionHandler). */
    private static void reject(
            HandlerExceptionResolver errors,
            HttpServletRequest request,
            HttpServletResponse response,
            HttpStatus status,
            String detail) throws IOException {
        if (errors.resolveException(request, response, null, new ResponseStatusException(status, detail)) == null) {
            response.sendError(status.value());
        }
    }

    private static final class SecretMissingException extends AuthenticationException {
        private SecretMissingException() {
            super("JWT_SECRET absent ou trop court");
        }
    }
}
