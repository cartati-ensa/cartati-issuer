package com.cartati.issuer.notification;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/** CFL-30 : une nouvelle à montrer au porteur, sur un de ses paiements. */
@Entity
@Table(name = "cardholder_notifications")
public class CardholderNotification {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, unique = true, updatable = false, length = 80)
    private String eventId;

    @Column(name = "owner_user_id", nullable = false, updatable = false)
    private UUID ownerUserId;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(name = "type", nullable = false, updatable = false, length = 20)
    private String type;

    @Column(name = "decline_code", updatable = false, length = 40)
    private String declineCode;

    @Column(name = "amount", nullable = false, updatable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(name = "currency", nullable = false, updatable = false, length = 3)
    private String currency;

    @Column(name = "masked_pan", updatable = false, length = 19)
    private String maskedPan;

    @Column(name = "occurred_at", nullable = false, updatable = false)
    private Instant occurredAt;

    protected CardholderNotification() {
    }

    CardholderNotification(PaymentEvent event, UUID ownerUserId, String maskedPan) {
        this.eventId = event.eventId();
        this.ownerUserId = ownerUserId;
        this.transactionId = event.transactionId();
        this.type = event.type();
        this.declineCode = event.declineCode();
        this.amount = BigDecimal.valueOf(event.amount(), 2);
        this.currency = event.currency();
        this.maskedPan = maskedPan;
        this.occurredAt = event.occurredAt();
    }

    public String getEventId() {
        return eventId;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public String getType() {
        return type;
    }

    public String getDeclineCode() {
        return declineCode;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getMaskedPan() {
        return maskedPan;
    }

    public Instant getOccurredAt() {
        return occurredAt;
    }
}
