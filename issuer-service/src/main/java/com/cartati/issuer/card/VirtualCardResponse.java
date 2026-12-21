package com.cartati.issuer.card;

import java.time.Instant;

/**
 * CFL-53 : réponse de création d'une carte virtuelle. Le PAN et le CVV ne sont renvoyés qu'ici, une
 * seule fois (réponse {@code no-store}) ; {@link #toString()} ne les expose jamais dans les logs.
 */
public record VirtualCardResponse(
        String cardToken,
        String pan,
        String maskedPan,
        String cvv,
        int expiryMonth,
        int expiryYear,
        long maxAmountCents,
        String merchantId,
        Instant virtualExpiresAt,
        String accountNumber) {

    @Override
    public String toString() {
        return "VirtualCardResponse[cardToken=" + cardToken + ", maskedPan=" + maskedPan + "]";
    }
}
