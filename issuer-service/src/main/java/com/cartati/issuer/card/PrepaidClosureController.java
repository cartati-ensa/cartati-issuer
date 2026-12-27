package com.cartati.issuer.card;

import com.cartati.issuer.security.JwtValidator;

import java.util.Map;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * CFL-52 : clôture d'une carte prépayée par son propriétaire.
 */
@RestController
@RequestMapping("/api/v1/cardholder/cards")
public class PrepaidClosureController {

    private final PrepaidClosureService closureService;
    private final JwtValidator jwtValidator;

    public PrepaidClosureController(
            PrepaidClosureService closureService,
            JwtValidator jwtValidator) {

        this.closureService = closureService;
        this.jwtValidator = jwtValidator;
    }

    @PostMapping("/{cardToken}/close")
    public ResponseEntity<Map<String, String>> closeCard(
            @PathVariable("cardToken") String cardToken,
            @RequestHeader(
                    value = HttpHeaders.AUTHORIZATION,
                    required = false)
            String authorization) {

        // Validation du JWT et du rôle CLIENT
        UUID userId = jwtValidator.validateClient(authorization);

        // Clôture et restitution du solde
        CardStatus status = closureService.close(
                cardToken,
                userId
        );

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(Map.of(
                        "cardToken", cardToken,
                        "status", status.name(),
                        "message", "Carte prépayée clôturée"
                ));
    }
}