package com.cartati.issuer.reconciliation;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record SettlementReportResponse(
        UUID fileId,
        String filename,
        String issuerId,
        LocalDate settlementDate,
        int sequenceNumber,
        UUID previousFileId,
        Instant generatedAt,
        Instant processingTimestamp,
        String validationStatus,
        String processingStatus,
        String validationError,
        Integer totalRecords,
        Integer matchingCount,
        Integer discrepancyCount,
        Integer captureCount,
        Long captureTotal,
        Integer refundCount,
        Long refundTotal,
        Long netTotal,
        boolean latestValid,
        List<SettlementDiscrepancyResponse> discrepancies) {

    public static SettlementReportResponse from(
            ReconciliationFile file,
            List<SettlementDiscrepancyResponse> discrepancies) {
        return new SettlementReportResponse(
                file.getFileId(),
                file.getFilename(),
                file.getIssuerId(),
                file.getSettlementDate(),
                file.getSequenceNumber(),
                file.getPreviousFile() == null ? null : file.getPreviousFile().getFileId(),
                file.getGeneratedAt(),
                file.getProcessingCompletedAt(),
                file.getValidationStatus(),
                file.getProcessingStatus(),
                file.getValidationError(),
                file.getRecordCount(),
                file.getMatchingCount(),
                file.getDiscrepancyCount(),
                file.getCaptureCount(),
                file.getCaptureTotal(),
                file.getRefundCount(),
                file.getRefundTotal(),
                file.getNetTotal(),
                file.isLatestValid(),
                discrepancies);
    }
}
