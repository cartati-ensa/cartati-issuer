package com.cartati.issuer.card;

import java.time.Instant;
import java.util.UUID;

/**
 * CFL-52 : résultat d'une recharge réussie.
 */
public record PrepaidTopUpResponse(

        UUID transactionId,

        String cardToken,

        long amountCents,

        long balanceCents,

        long availableBalanceCents,

        Instant processedAt

) {
}