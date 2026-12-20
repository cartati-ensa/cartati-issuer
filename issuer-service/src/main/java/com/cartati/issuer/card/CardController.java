package com.cartati.issuer.card;

import com.cartati.issuer.security.JwtValidator;
import jakarta.validation.Valid;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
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
    private final JwtValidator jwtValidator;

    public CardController(CardIssuanceService cardIssuanceService, JwtValidator jwtValidator) {
        this.cardIssuanceService = cardIssuanceService;
        this.jwtValidator = jwtValidator;
    }

    @PostMapping
    public ResponseEntity<IssuedCardResponse> issueCard(
            @RequestHeader(value = HttpHeaders.AUTHORIZATION, required = false) String authorization,
            @Valid @RequestBody IssueCardRequest request) {
        jwtValidator.validateStaff(authorization);
        IssuedCardResponse response = cardIssuanceService.issueCard(request);
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(response);
    }
}
