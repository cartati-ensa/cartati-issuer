package com.cartati.issuer.reconciliation;

import jakarta.validation.constraints.NotBlank;

public record SettlementManualRequest(
        @NotBlank String filename,
        @NotBlank String csvContent) {
}
