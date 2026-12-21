package com.cartati.issuer.settlement;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * CFL-49/50 : trace figée d'une opération de cycle de vie (reversal/capture/remboursement). La réponse renvoyée à
 * B est reconstruite <b>à l'identique</b> depuis cette ligne lors d'un rejeu : un remboursement
 * ultérieur ne modifie jamais rétroactivement la réponse d'une opération antérieure (les montants
 * et le statut sont des instantanés).
 *
 * <p>Clé d'idempotence : {@code transactionId} pour une capture, {@code operationId} pour un
 * remboursement. La contrainte d'unicité {@code (operation_type, idempotency_key)} garantit « une
 * seule capture » et « un seul effet par operationId », y compris si le même operationId est
 * présenté pour deux transactions différentes.
 */
@Entity
@Table(
        name = "payment_operations",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_payment_operation_key",
                columnNames = {"operation_type", "idempotency_key"}),
        indexes = @Index(name = "ix_payment_operations_transaction_id", columnList = "transaction_id"))
public class PaymentOperation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Enumerated(EnumType.STRING)
    @Column(name = "operation_type", nullable = false, length = 16, updatable = false)
    private OperationType operationType;

    @Column(name = "idempotency_key", nullable = false, updatable = false)
    private UUID idempotencyKey;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(name = "request_fingerprint", length = 64, updatable = false)
    private String requestFingerprint;

    @Column(nullable = false, precision = 19, scale = 2, updatable = false)
    private BigDecimal amount;

    @Column(name = "transaction_status", nullable = false, length = 16, updatable = false)
    private String transactionStatus;

    @Column(nullable = false, length = 32, updatable = false)
    private String result;

    @Column(name = "decline_code", length = 32, updatable = false)
    private String declineCode;

    @Column(name = "captured_amount_cents", updatable = false)
    private Long capturedAmountCents;

    @Column(name = "refunded_amount_cents", updatable = false)
    private Long refundedAmountCents;

    @Column(length = 255, updatable = false)
    private String message;

    @Column(name = "responded_at", nullable = false, updatable = false)
    private Instant respondedAt;

    protected PaymentOperation() {
    }

    private PaymentOperation(
            OperationType operationType,
            UUID idempotencyKey,
            UUID transactionId,
            String requestFingerprint,
            BigDecimal amount,
            String transactionStatus,
            Long capturedAmountCents,
            Long refundedAmountCents,
            Instant respondedAt) {
        this.operationType = operationType;
        this.idempotencyKey = idempotencyKey;
        this.transactionId = transactionId;
        this.requestFingerprint = requestFingerprint;
        this.amount = amount;
        this.transactionStatus = transactionStatus;
        this.result = "SUCCESS";
        this.capturedAmountCents = capturedAmountCents;
        this.refundedAmountCents = refundedAmountCents;
        this.respondedAt = respondedAt;
    }

    /** Capture : clé = transactionId, {@code refundedAmountCents} nul (aucun remboursement à ce stade). */
    public static PaymentOperation capture(
            UUID transactionId,
            String requestFingerprint,
            BigDecimal amount,
            String transactionStatus,
            Long capturedAmountCents,
            Instant respondedAt) {
        return new PaymentOperation(
                OperationType.CAPTURE,
                transactionId,
                transactionId,
                requestFingerprint,
                amount,
                transactionStatus,
                capturedAmountCents,
                null,
                respondedAt);
    }

    /** Remboursement : clé = operationId ; {@code refundedAmountCents} = cumul figé à cette opération. */
    public static PaymentOperation refund(
            UUID operationId,
            UUID transactionId,
            String requestFingerprint,
            BigDecimal amount,
            String transactionStatus,
            Long capturedAmountCents,
            Long refundedAmountCents,
            Instant respondedAt) {
        return new PaymentOperation(
                OperationType.REFUND,
                operationId,
                transactionId,
                requestFingerprint,
                amount,
                transactionStatus,
                capturedAmountCents,
                refundedAmountCents,
                respondedAt);
    }

    /** Reversal: key = transactionId; the stored response makes retries exact and side-effect free. */
    public static PaymentOperation reversal(
            UUID transactionId,
            String requestFingerprint,
            BigDecimal amount,
            String transactionStatus,
            String result,
            Instant respondedAt) {
        PaymentOperation operation = new PaymentOperation(
                OperationType.REVERSAL,
                transactionId,
                transactionId,
                requestFingerprint,
                amount,
                transactionStatus,
                null,
                null,
                respondedAt);
        operation.result = result;
        return operation;
    }

    public OperationResponse toResponse() {
        UUID operationId = operationType == OperationType.REFUND ? idempotencyKey : null;
        return new OperationResponse(
                transactionId,
                operationId,
                result,
                declineCode,
                transactionStatus,
                capturedAmountCents,
                refundedAmountCents,
                message,
                respondedAt);
    }

    public Long getId() {
        return id;
    }

    public OperationType getOperationType() {
        return operationType;
    }

    public UUID getIdempotencyKey() {
        return idempotencyKey;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getTransactionStatus() {
        return transactionStatus;
    }

    public Instant getRespondedAt() {
        return respondedAt;
    }
}
