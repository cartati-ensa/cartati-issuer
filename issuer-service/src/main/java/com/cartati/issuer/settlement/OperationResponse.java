package com.cartati.issuer.settlement;

import com.fasterxml.jackson.annotation.JsonInclude;
import java.time.Instant;
import java.util.UUID;

/**
 * CFL-49/50 : réponse commune reversal/capture/remboursement du contrat B→C ({@code OperationResponse}).
 *
 * <p>{@code operationId} n'est présent que pour les remboursements ; {@code refundedAmountCents}
 * représente le <b>cumul remboursé au moment de l'opération</b>. Les champs nuls sont omis de la
 * sérialisation (champs optionnels du contrat), en particulier {@code declineCode} sur un succès.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record OperationResponse(
        UUID transactionId,
        UUID operationId,
        String result,
        String declineCode,
        String transactionStatus,
        Long capturedAmountCents,
        Long refundedAmountCents,
        String message,
        Instant respondedAt) {
}
