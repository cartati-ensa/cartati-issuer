package com.cartati.issuer.card;

import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * CFL-46 : émission d'une carte liée à un compte. Réservé au personnel de la banque (ADMIN ou AGENT) :
 * la réponse contient le PAN et le CVV, renvoyés une seule fois.
 */
@RestController
@RequestMapping("/api/issuer/cards")
public class CardController {

    private final CardIssuanceService cardIssuanceService;

    public CardController(CardIssuanceService cardIssuanceService) {
        this.cardIssuanceService = cardIssuanceService;
    }

    @PostMapping
    public ResponseEntity<IssuedCardResponse> issueCard(
            @Valid @RequestBody IssueCardRequest request) {
        IssuedCardResponse response = cardIssuanceService.issueCard(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(response);
    }
}
