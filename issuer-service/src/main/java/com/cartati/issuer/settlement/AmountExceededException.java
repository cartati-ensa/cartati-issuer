package com.cartati.issuer.settlement;

import java.util.UUID;

/**
 * CFL-50 : montant d'une opération incompatible avec le montant disponible (capture &gt; autorisé,
 * ou cumul des remboursements &gt; capturé). Traduit en 409 {@code AMOUNT_EXCEEDED} par le
 * gestionnaire global, conformément au contrat B→C.
 */
public class AmountExceededException extends RuntimeException {

    private final UUID transactionId;

    public AmountExceededException(UUID transactionId) {
        super("Operation amount exceeds the available amount for this transaction");
        this.transactionId = transactionId;
    }

    public UUID getTransactionId() {
        return transactionId;
    }
}
