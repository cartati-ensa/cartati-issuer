package com.cartati.issuer.authorization;

import java.time.Instant;
import java.util.UUID;

public record AuthorizationResponse(
        UUID transactionId,
        String status,
        String declineCode,
        String authorizationCode,
        boolean otpRequired,
        Instant otpExpiresAt,
        Long authorizedAmountCents,
        String maskedPan,
        String message,
        Instant respondedAt) {
}
