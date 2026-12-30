package com.cartati.issuer.notification;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import java.time.Instant;
import java.util.UUID;

/** CFL-30 : message du topic cartati.notifications (cartati-switch/contracts/kafka-topics.md). Montant en centimes. */
@JsonIgnoreProperties(ignoreUnknown = true)
public record PaymentEvent(
        String eventId,
        String type,
        UUID transactionId,
        String declineCode,
        Long amount,
        String currency,
        Instant occurredAt) {

    boolean isComplete() {
        return eventId != null && type != null && transactionId != null && amount != null
                && currency != null && occurredAt != null;
    }
}
