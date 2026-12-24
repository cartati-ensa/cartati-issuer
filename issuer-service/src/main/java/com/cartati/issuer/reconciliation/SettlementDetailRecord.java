package com.cartati.issuer.reconciliation;

import java.time.Instant;
import java.util.UUID;

public record SettlementDetailRecord(
        int lineNumber,
        String movementType,
        UUID transactionId,
        UUID refundId,
        String authorizationCode,
        String bin,
        String maskedPan,
        String merchantId,
        String terminalId,
        long amount,
        String currency,
        String transactionStatus,
        Instant authorizedAt,
        Instant movementAt) {
}
