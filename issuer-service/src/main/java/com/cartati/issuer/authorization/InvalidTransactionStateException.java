package com.cartati.issuer.authorization;

import java.util.UUID;

/**
 * CFL-48 : opération OTP sur une transaction qui n'est pas (ou plus) en attente d'OTP et qui n'a
 * jamais requis d'OTP (→ 409 INVALID_STATE).
 */
public class InvalidTransactionStateException extends RuntimeException {

    private final UUID transactionId;

    public InvalidTransactionStateException(UUID transactionId) {
        super("Transaction is not awaiting an OTP");
        this.transactionId = transactionId;
    }
    public InvalidTransactionStateException(
            UUID transactionId,
            String message) {

        super(message);
        this.transactionId = transactionId;
    }
    public UUID getTransactionId() {
        return transactionId;
    }
}
