package com.cartati.issuer.card;

import com.cartati.issuer.security.CurrentUserId;
import jakarta.validation.Valid;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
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

    public PrepaidTopUpController(
            PrepaidTopUpService topUpService) {

        this.topUpService = topUpService;
    }

    @PostMapping("/{cardToken}/top-up")
    public ResponseEntity<PrepaidTopUpResponse> topUp(

            @PathVariable("cardToken") String cardToken,

            @CurrentUserId UUID ownerUserId,

            @Valid @RequestBody PrepaidTopUpRequest request) {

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