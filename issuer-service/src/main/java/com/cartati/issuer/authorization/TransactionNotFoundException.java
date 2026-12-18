package com.cartati.issuer.authorization;

import java.util.UUID;

/** CFL-48 : aucune transaction pour ce transactionId (→ 404 TRANSACTION_NOT_FOUND). */
public class TransactionNotFoundException extends RuntimeException {

    private final UUID transactionId;

    public TransactionNotFoundException(UUID transactionId) {
        super("Unknown transaction");
        this.transactionId = transactionId;
    }

    public UUID getTransactionId() {
        return transactionId;
    }
}
