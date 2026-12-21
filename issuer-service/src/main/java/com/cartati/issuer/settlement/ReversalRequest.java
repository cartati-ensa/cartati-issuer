package com.cartati.issuer.settlement;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** Request body for the B→C reversal operation. */
public record ReversalRequest(@NotNull UUID transactionId, @NotNull ReversalReason reason) {
}
