
package com.cartati.issuer.card;

import com.cartati.issuer.security.JwtValidator;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

@RestController
@RequestMapping("/api/issuer/cards")
public class CardBlockingController {

    private final CardBlockingService cardBlockingService;
    private final JwtValidator jwtValidator;

    public CardBlockingController(
            CardBlockingService cardBlockingService,
            JwtValidator jwtValidator) {

        this.cardBlockingService = cardBlockingService;
        this.jwtValidator = jwtValidator;
    }

    @PostMapping("/{cardToken}/block")
    public ResponseEntity<Map<String, String>> blockCard(
            @PathVariable("cardToken") String cardToken,
            @RequestHeader(value = "Authorization", required = false)
            String authorization) {

        // CFL-72 : au guichet, le personnel bloque la carte de n'importe quel client.
        // Un client ne bloque que la sienne.
        CardStatus status = jwtValidator.staffId(authorization)
                .map(staffId -> cardBlockingService.blockAtAgency(cardToken, staffId))
                .orElseGet(() -> cardBlockingService.blockForLoss(
                        cardToken, jwtValidator.validateClient(authorization)));

        return ResponseEntity.ok(Map.of(
                "cardToken", cardToken,
                "status", status.name(),
                "message", "Carte bloquee avec succes"
        ));
    }
}
