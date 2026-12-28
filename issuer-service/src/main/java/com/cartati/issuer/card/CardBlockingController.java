
package com.cartati.issuer.card;

import com.cartati.issuer.security.CurrentUserId;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.web.bind.annotation.*;

import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/issuer/cards")
public class CardBlockingController {

    private final CardBlockingService cardBlockingService;

    public CardBlockingController(
            CardBlockingService cardBlockingService) {

        this.cardBlockingService = cardBlockingService;
    }

    @PostMapping("/{cardToken}/block")
    public ResponseEntity<Map<String, String>> blockCard(
            @PathVariable("cardToken") String cardToken,
            @CurrentUserId UUID userId,
            Authentication user) {

        // CFL-72 : au guichet, le personnel bloque la carte de n'importe quel client.
        // Un client ne bloque que la sienne.
        boolean client = AuthorityUtils.authorityListToSet(user.getAuthorities()).contains("ROLE_CLIENT");
        CardStatus status = client
                ? cardBlockingService.blockForLoss(cardToken, userId)
                : cardBlockingService.blockAtAgency(cardToken, userId);

        return ResponseEntity.ok(Map.of(
                "cardToken", cardToken,
                "status", status.name(),
                "message", "Carte bloquee avec succes"
        ));
    }
}
