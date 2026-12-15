package com.cartati.issuer.authorization;

import java.util.UUID;

public class IdempotencyConflictException extends RuntimeException {

    private final UUID transactionId;

    public IdempotencyConflictException(UUID transactionId) {
        super("The transactionId was already used with a different authorization request");
        this.transactionId = transactionId;
    }

    public UUID getTransactionId() {
        return transactionId;
    }
}
