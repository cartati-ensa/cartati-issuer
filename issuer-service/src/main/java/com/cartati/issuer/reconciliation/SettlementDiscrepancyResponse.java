package com.cartati.issuer.reconciliation;

import java.util.UUID;

public record SettlementDiscrepancyResponse(
        UUID transactionId,
        UUID refundId,
        String movementType,
        String discrepancyType,
        Long expectedAmount,
        Long receivedAmount,
        String expectedStatus,
        String receivedStatus,
        String explanation) {

    public static SettlementDiscrepancyResponse from(ReconciliationDiscrepancy discrepancy) {
        return new SettlementDiscrepancyResponse(
                discrepancy.getTransactionId(),
                discrepancy.getRefundId(),
                discrepancy.getMovementType(),
                discrepancy.getDiscrepancyType(),
                discrepancy.getExpectedAmount(),
                discrepancy.getReceivedAmount(),
                discrepancy.getExpectedStatus(),
                discrepancy.getReceivedStatus(),
                discrepancy.getExplanation());
    }
}
