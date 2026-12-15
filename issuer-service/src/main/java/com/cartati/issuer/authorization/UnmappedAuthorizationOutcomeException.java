package com.cartati.issuer.authorization;

import java.util.UUID;

public class UnmappedAuthorizationOutcomeException extends RuntimeException {

    private final UUID transactionId;
    private final AuthorizationRefusalReason reason;

    public UnmappedAuthorizationOutcomeException(UUID transactionId, AuthorizationRefusalReason reason) {
        super("No contract-approved decline code is configured for this authorization outcome");
        this.transactionId = transactionId;
        this.reason = reason;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public AuthorizationRefusalReason getReason() {
        return reason;
    }
}
