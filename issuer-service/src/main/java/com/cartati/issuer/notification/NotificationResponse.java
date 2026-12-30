package com.cartati.issuer.notification;

import java.time.Instant;
import java.util.UUID;

/** CFL-30 : nouvelle affichée dans l'application du porteur. Montant en centimes, carte masquée. */
public record NotificationResponse(
        String id,
        String type,
        UUID transactionId,
        String declineCode,
        long amountCents,
        String currency,
        String maskedPan,
        Instant occurredAt) {

    static NotificationResponse from(CardholderNotification notification) {
        return new NotificationResponse(
                notification.getEventId(),
                notification.getType(),
                notification.getTransactionId(),
                notification.getDeclineCode(),
                notification.getAmount().movePointRight(2).longValueExact(),
                notification.getCurrency(),
                notification.getMaskedPan(),
                notification.getOccurredAt());
    }
}
