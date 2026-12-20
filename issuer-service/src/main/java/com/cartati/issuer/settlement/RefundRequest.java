package com.cartati.issuer.settlement;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * CFL-50 : corps de {@code POST /api/v1/refunds}. {@code operationId} est la clé d'idempotence du
 * remboursement ; {@code reason} est facultatif. Le cumul « ≤ montant capturé » est métier
 * ({@code AMOUNT_EXCEEDED}, 409).
 */
public record RefundRequest(
        @NotNull UUID operationId,
        @NotNull UUID transactionId,
        @NotNull @Min(1) Long amountCents,
        String reason) {
}
