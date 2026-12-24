package com.cartati.issuer.reconciliation;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "reconciliation_files")
public class ReconciliationFile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "file_id")
    private UUID fileId;

    @Column(length = 255)
    private String filename;

    @Column(name = "issuer_id", nullable = false, length = 100)
    private String issuerId;

    @Column(name = "settlement_date", nullable = false)
    private LocalDate settlementDate;

    @Column(name = "sequence_number", nullable = false)
    private int sequenceNumber;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "previous_file_id")
    private ReconciliationFile previousFile;

    @Column(name = "generated_at")
    private Instant generatedAt;

    @Column(name = "processing_started_at", nullable = false)
    private Instant processingStartedAt;

    @Column(name = "processing_completed_at")
    private Instant processingCompletedAt;

    @Column(name = "ingestion_source", nullable = false, length = 16)
    private String ingestionSource;

    @Column(name = "validation_status", nullable = false, length = 32)
    private String validationStatus;

    @Column(name = "processing_status", nullable = false, length = 32)
    private String processingStatus;

    @Column(name = "validation_error", columnDefinition = "text")
    private String validationError;

    @Column(name = "raw_content", columnDefinition = "text")
    private String rawContent;

    @Column(name = "record_count")
    private Integer recordCount;

    @Column(name = "capture_count")
    private Integer captureCount;

    @Column(name = "capture_total")
    private Long captureTotal;

    @Column(name = "refund_count")
    private Integer refundCount;

    @Column(name = "refund_total")
    private Long refundTotal;

    @Column(name = "net_total")
    private Long netTotal;

    @Column(name = "matching_count")
    private Integer matchingCount;

    @Column(name = "discrepancy_count")
    private Integer discrepancyCount;

    @Column(name = "latest_valid", nullable = false)
    private boolean latestValid;

    @OneToMany(mappedBy = "file")
    private List<ReconciliationDiscrepancy> discrepancies = new ArrayList<>();

    protected ReconciliationFile() {
    }

    public ReconciliationFile(
            UUID fileId,
            String filename,
            String issuerId,
            LocalDate settlementDate,
            int sequenceNumber,
            ReconciliationFile previousFile,
            Instant generatedAt,
            Instant processingStartedAt,
            String ingestionSource,
            String validationStatus,
            String processingStatus,
            String rawContent) {
        this.fileId = fileId;
        this.filename = filename;
        this.issuerId = issuerId;
        this.settlementDate = settlementDate;
        this.sequenceNumber = sequenceNumber;
        this.previousFile = previousFile;
        this.generatedAt = generatedAt;
        this.processingStartedAt = processingStartedAt;
        this.ingestionSource = ingestionSource;
        this.validationStatus = validationStatus;
        this.processingStatus = processingStatus;
        this.rawContent = rawContent;
    }

    public Long getId() { return id; }
    public UUID getFileId() { return fileId; }
    public String getFilename() { return filename; }
    public String getIssuerId() { return issuerId; }
    public LocalDate getSettlementDate() { return settlementDate; }
    public int getSequenceNumber() { return sequenceNumber; }
    public ReconciliationFile getPreviousFile() { return previousFile; }
    public Instant getGeneratedAt() { return generatedAt; }
    public Instant getProcessingStartedAt() { return processingStartedAt; }
    public Instant getProcessingCompletedAt() { return processingCompletedAt; }
    public String getIngestionSource() { return ingestionSource; }
    public String getValidationStatus() { return validationStatus; }
    public String getProcessingStatus() { return processingStatus; }
    public String getValidationError() { return validationError; }
    public Integer getRecordCount() { return recordCount; }
    public Integer getCaptureCount() { return captureCount; }
    public Long getCaptureTotal() { return captureTotal; }
    public Integer getRefundCount() { return refundCount; }
    public Long getRefundTotal() { return refundTotal; }
    public Long getNetTotal() { return netTotal; }
    public Integer getMatchingCount() { return matchingCount; }
    public Integer getDiscrepancyCount() { return discrepancyCount; }
    public boolean isLatestValid() { return latestValid; }
    public List<ReconciliationDiscrepancy> getDiscrepancies() { return discrepancies; }

    public void markFailedValidation(String error, Instant completedAt) {
        validationStatus = "FAILED_VALIDATION";
        processingStatus = "FAILED_VALIDATION";
        validationError = error;
        processingCompletedAt = completedAt;
        latestValid = false;
    }

    public void markReconciled(
            int recordCount,
            int captureCount,
            long captureTotal,
            int refundCount,
            long refundTotal,
            long netTotal,
            int matchingCount,
            int discrepancyCount,
            Instant completedAt) {
        validationStatus = "VALID";
        processingStatus = "RECONCILED";
        processingCompletedAt = completedAt;
        this.recordCount = recordCount;
        this.captureCount = captureCount;
        this.captureTotal = captureTotal;
        this.refundCount = refundCount;
        this.refundTotal = refundTotal;
        this.netTotal = netTotal;
        this.matchingCount = matchingCount;
        this.discrepancyCount = discrepancyCount;
        latestValid = true;
    }

    public void clearLatestValid() {
        latestValid = false;
    }
}
