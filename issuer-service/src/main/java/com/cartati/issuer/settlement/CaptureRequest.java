package com.cartati.issuer.settlement;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * CFL-50 : corps de {@code POST /api/v1/captures}. Montant en centimes entiers (≥ 1) ; la règle
 * « ≤ montant autorisé » est métier et renvoie {@code AMOUNT_EXCEEDED} (409), pas une erreur de
 * validation.
 */
public record CaptureRequest(
        @NotNull UUID transactionId,
        @NotNull @Min(1) Long amountCents) {
}
