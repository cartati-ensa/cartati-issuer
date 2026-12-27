package com.cartati.issuer.card;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import java.util.UUID;

/**
 * CFL-52 : demande de recharge d'une carte prépayée.
 */
public record PrepaidTopUpRequest(

        @NotNull
        UUID transactionId,

        @NotNull
        @Positive
        Long amountCents

) {
}