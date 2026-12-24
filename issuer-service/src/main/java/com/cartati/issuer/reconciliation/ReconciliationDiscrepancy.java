package com.cartati.issuer.reconciliation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.util.UUID;

@Entity
@Table(name = "reconciliation_discrepancies")
public class ReconciliationDiscrepancy {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "reconciliation_file_id", nullable = false)
    private ReconciliationFile file;

    @Column(name = "line_number")
    private Integer lineNumber;

    @Column(name = "transaction_id")
    private UUID transactionId;

    @Column(name = "refund_id")
    private UUID refundId;

    @Column(name = "movement_type", length = 10)
    private String movementType;

    @Column(name = "discrepancy_type", nullable = false, length = 32)
    private String discrepancyType;

    @Column(name = "expected_amount")
    private Long expectedAmount;

    @Column(name = "received_amount")
    private Long receivedAmount;

    @Column(name = "expected_status", length = 20)
    private String expectedStatus;

    @Column(name = "received_status", length = 20)
    private String receivedStatus;

    @Column(nullable = false, length = 500)
    private String explanation;

    protected ReconciliationDiscrepancy() {
    }

    public ReconciliationDiscrepancy(
            ReconciliationFile file,
            Integer lineNumber,
            UUID transactionId,
            UUID refundId,
            String movementType,
            String discrepancyType,
            Long expectedAmount,
            Long receivedAmount,
            String expectedStatus,
            String receivedStatus,
            String explanation) {
        this.file = file;
        this.lineNumber = lineNumber;
        this.transactionId = transactionId;
        this.refundId = refundId;
        this.movementType = movementType;
        this.discrepancyType = discrepancyType;
        this.expectedAmount = expectedAmount;
        this.receivedAmount = receivedAmount;
        this.expectedStatus = expectedStatus;
        this.receivedStatus = receivedStatus;
        this.explanation = explanation;
    }

    public Long getId() { return id; }
    public ReconciliationFile getFile() { return file; }
    public Integer getLineNumber() { return lineNumber; }
    public UUID getTransactionId() { return transactionId; }
    public UUID getRefundId() { return refundId; }
    public String getMovementType() { return movementType; }
    public String getDiscrepancyType() { return discrepancyType; }
    public Long getExpectedAmount() { return expectedAmount; }
    public Long getReceivedAmount() { return receivedAmount; }
    public String getExpectedStatus() { return expectedStatus; }
    public String getReceivedStatus() { return receivedStatus; }
    public String getExplanation() { return explanation; }
}
