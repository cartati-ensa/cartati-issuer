package com.cartati.issuer.card;

import com.cartati.issuer.security.CurrentUserId;
import jakarta.validation.Valid;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * CFL-53 : création d'une carte virtuelle temporaire par le porteur (rôle CLIENT). Endpoint distinct
 * de l'émission ordinaire (réservée au personnel). La réponse contient PAN et CVV, renvoyés une seule
 * fois ({@code no-store}). Ce préfixe {@code /api/v1/cardholder} est déjà routé vers l'émetteur dans
 * la Gateway : aucune modification A/B.
 */
@RestController
@RequestMapping("/api/v1/cardholder/virtual-cards")
public class VirtualCardController {

    private final VirtualCardService virtualCardService;

    public VirtualCardController(VirtualCardService virtualCardService) {
        this.virtualCardService = virtualCardService;
    }

    @PostMapping
    public ResponseEntity<VirtualCardResponse> createVirtualCard(
            @CurrentUserId UUID ownerUserId,
            @Valid @RequestBody CreateVirtualCardRequest request) {
        VirtualCardResponse response = virtualCardService.create(request, ownerUserId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(response);
    }
}
