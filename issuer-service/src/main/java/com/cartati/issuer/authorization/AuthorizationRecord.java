package com.cartati.issuer.authorization;

import com.cartati.issuer.card.Card;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
        name = "authorization_records",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_authorization_transaction_id",
                columnNames = "transaction_id"))
public class AuthorizationRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(name = "request_fingerprint", length = 64, updatable = false)
    private String requestFingerprint;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AuthorizationOutcome outcome;

    @Column(name = "decline_code", length = 32)
    private String declineCode;

    @Column(name = "authorization_code", length = 6)
    private String authorizationCode;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "responded_at", nullable = false)
    private Instant respondedAt;

    @Column(name = "authorized_amount_cents")
    private Long authorizedAmountCents;

    @Column(name = "masked_pan", nullable = false, length = 32)
    private String maskedPan;

    @Column(length = 255)
    private String message;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "card_id")
    private Card card;

    protected AuthorizationRecord() {
    }

    public AuthorizationRecord(
            UUID transactionId,
            String requestFingerprint,
            BigDecimal amount,
            String currency,
            Instant requestedAt,
            Instant respondedAt,
            String maskedPan) {
        this.transactionId = transactionId;
        this.requestFingerprint = requestFingerprint;
        this.amount = amount;
        this.currency = currency;
        this.requestedAt = requestedAt;
        this.respondedAt = respondedAt;
        this.maskedPan = maskedPan;
        this.outcome = AuthorizationOutcome.PROCESSING;
    }

    public void completeApproval(String authorizationCode, Card card) {
        outcome = AuthorizationOutcome.AUTHORIZED;
        this.authorizationCode = authorizationCode;
        authorizedAmountCents = amount.movePointRight(2).longValueExact();
        this.card = card;
        maskedPan = card.getMaskedPan();
    }

    public void completeRefusal(String declineCode, String message, Card card) {
        outcome = AuthorizationOutcome.REFUSED;
        this.declineCode = declineCode;
        this.message = message;
        this.card = card;
        if (card != null) {
            maskedPan = card.getMaskedPan();
        }
    }

    public void setMaskedPan(String maskedPan) {
        this.maskedPan = maskedPan;
    }

    public AuthorizationResponse toResponse() {
        String status = switch (outcome) {
            case AUTHORIZED -> "AUTORISEE";
            case REFUSED -> "REFUSEE";
            case PROCESSING -> throw new IllegalStateException("Authorization result is not complete");
        };
        return new AuthorizationResponse(
                transactionId,
                status,
                declineCode,
                authorizationCode,
                false,
                null,
                authorizedAmountCents,
                maskedPan,
                message,
                respondedAt);
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public Long getId() {
        return id;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public AuthorizationOutcome getOutcome() {
        return outcome;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public Instant getRespondedAt() {
        return respondedAt;
    }

    public Card getCard() {
        return card;
    }
}
