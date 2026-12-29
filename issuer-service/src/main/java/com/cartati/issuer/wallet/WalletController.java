package com.cartati.issuer.wallet;

import com.cartati.issuer.security.CurrentUserId;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** CFL-55 : ajouter sa carte au téléphone, puis payer avec un QR code. Rôle CLIENT, vérifié par Spring Security. */
@RestController
@RequestMapping("/api/v1/cardholder/cards/{cardToken}/wallet")
public class WalletController {

    private final WalletService walletService;

    public WalletController(WalletService walletService) {
        this.walletService = walletService;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void add(
            @CurrentUserId UUID ownerUserId,
            @PathVariable String cardToken,
            @Valid @RequestBody AddCardRequest request) {
        walletService.add(cardToken, ownerUserId, request.pan(), request.cvv());
    }

    /** Un nouveau code à chaque affichage : il ne sert qu'une fois. */
    @PostMapping("/codes")
    public ResponseEntity<TokenClient.WalletCode> newCode(
            @CurrentUserId UUID ownerUserId,
            @PathVariable String cardToken) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(walletService.newCode(cardToken, ownerUserId));
    }

    public record AddCardRequest(
            @NotNull @Pattern(regexp = "[0-9]{16}") String pan,
            @NotNull @Pattern(regexp = "[0-9]{3}") String cvv) {

        /** Règle commune n° 8 : jamais de numéro ni de CVV dans un log. */
        @Override
        public String toString() {
            return "AddCardRequest[redacted]";
        }
    }
}
