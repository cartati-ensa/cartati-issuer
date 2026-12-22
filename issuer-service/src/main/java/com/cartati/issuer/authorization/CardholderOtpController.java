package com.cartati.issuer.authorization;

import com.cartati.issuer.security.JwtValidator;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * CFL-48 : consultation de l'OTP par le porteur dans l'application porteur.
 *
 * <p>Protégé par JWT porteur ({@link JwtValidator}, rôle CLIENT) et par un contrôle de propriété
 * (le {@code userId} du jeton doit être le {@code ownerUserId} du compte de la carte). L'OTP n'est
 * renvoyé qu'ici (jamais dans une réponse d'autorisation/soumission vers A/B) et jamais journalisé.
 */
@RestController
@RequestMapping("/api/v1/cardholder/authorizations")
public class CardholderOtpController {

    private final AuthorizationService authorizationService;
    private final JwtValidator jwtValidator;

    public CardholderOtpController(AuthorizationService authorizationService, JwtValidator jwtValidator) {
        this.authorizationService = authorizationService;
        this.jwtValidator = jwtValidator;
    }

    /** Paiements en attente de confirmation du porteur, avec leur code (sans saisir de référence). */
    @GetMapping("/pending-otp")
    public ResponseEntity<java.util.List<CardholderPendingOtpResponse>> pendingOtps(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        UUID userId = jwtValidator.validateClient(authorization);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(authorizationService.pendingOtpsForOwner(userId));
    }

    @GetMapping("/{transactionId}/otp")
    public ResponseEntity<CardholderOtpResponse> getOtp(
            @PathVariable UUID transactionId,
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization) {
        UUID userId = jwtValidator.validateClient(authorization);
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(authorizationService.revealOtpForOwner(transactionId, userId));
    }
}
