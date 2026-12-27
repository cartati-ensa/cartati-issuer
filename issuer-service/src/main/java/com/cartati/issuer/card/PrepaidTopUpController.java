package com.cartati.issuer.card;

import com.cartati.issuer.security.JwtValidator;
import jakarta.validation.Valid;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * CFL-52 : recharge d'une carte prépayée
 * par son propriétaire authentifié.
 */
@RestController
@RequestMapping("/api/v1/cardholder/cards")
public class PrepaidTopUpController {

    private final PrepaidTopUpService topUpService;
    private final JwtValidator jwtValidator;

    public PrepaidTopUpController(
            PrepaidTopUpService topUpService,
            JwtValidator jwtValidator) {

        this.topUpService = topUpService;
        this.jwtValidator = jwtValidator;
    }

    @PostMapping("/{cardToken}/top-up")
    public ResponseEntity<PrepaidTopUpResponse> topUp(

            @PathVariable("cardToken") String cardToken,

            @RequestHeader(
                    value = HttpHeaders.AUTHORIZATION,
                    required = false)
            String authorization,

            @Valid @RequestBody PrepaidTopUpRequest request) {

        UUID ownerUserId =
                jwtValidator.validateClient(authorization);

        PrepaidTopUpResponse response =
                topUpService.topUp(
                        cardToken,
                        ownerUserId,
                        request);

        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(response);
    }
}