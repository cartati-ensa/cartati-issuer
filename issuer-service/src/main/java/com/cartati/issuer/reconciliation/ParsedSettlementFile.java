package com.cartati.issuer.reconciliation;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

public record ParsedSettlementFile(
        String issuerId,
        LocalDate settlementDate,
        Instant generatedAt,
        UUID fileId,
        List<SettlementDetailRecord> details,
        int recordCount,
        int captureCount,
        long captureTotal,
        int refundCount,
        long refundTotal,
        long netTotal) {
}
