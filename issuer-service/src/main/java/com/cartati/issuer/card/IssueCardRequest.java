package com.cartati.issuer.card;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;


public record IssueCardRequest(
        @NotBlank @Size(max = 64) String accountNumber,
        @NotNull CardType cardType,
        @NotNull @Positive Long dailyLimitCents,
        @NotNull @Positive Long monthlyLimitCents) {
}