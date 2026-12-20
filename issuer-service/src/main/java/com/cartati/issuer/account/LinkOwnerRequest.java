package com.cartati.issuer.account;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

/** Rattache un compte existant à un porteur du socle (id utilisateur). */
public record LinkOwnerRequest(@NotNull UUID ownerUserId) {
}
