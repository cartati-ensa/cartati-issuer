package com.cartati.issuer.authorization;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.UUID;

public record AuthorizationRequest(
        @NotNull UUID transactionId,
        @NotBlank @Pattern(regexp = "^[0-9]{16}$") String pan,
        @NotNull @Min(1) @Max(12) Integer expiryMonth,
        @NotNull @Min(2026) @Max(2099) Integer expiryYear,
        @Pattern(regexp = "^[0-9]{3}$") String cvv,
        @NotNull @Positive Long amountCents,
        @NotBlank @Pattern(regexp = "^MAD$") String currency,
        @NotNull AuthorizationChannel channel,
        @NotBlank @Size(max = 32) String merchantId,
        @Pattern(regexp = "^[A-Z]{2}$") String merchantCountry,
        @NotNull Instant requestedAt) {

    @Override
    public String toString() {
        return "AuthorizationRequest[transactionId=" + transactionId + ", sensitive fields redacted]";
    }
}
