package com.cartati.issuer.cardholder;

import java.time.Instant;
import java.util.UUID;

public record CardholderOperationResponse(
        UUID transactionId,
        String status,
        String declineCode,
        String authorizationCode,
        long amountCents,
        String currency,
        String maskedPan,
        Instant requestedAt,
        Instant respondedAt,
        Long capturedAmountCents,
        Long refundedAmountCents) {
}
