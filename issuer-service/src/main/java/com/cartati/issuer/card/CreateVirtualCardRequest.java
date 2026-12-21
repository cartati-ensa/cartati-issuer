package com.cartati.issuer.card;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

/**
 * CFL-53 : demande de création d'une carte virtuelle temporaire par le porteur.
 *
 * <ul>
 *   <li>{@code accountNumber} : compte existant, actif, en MAD, appartenant au porteur authentifié.</li>
 *   <li>{@code maxAmountCents} : plafond cumulé des montants autorisés (centimes entiers, strictement positif).</li>
 *   <li>{@code merchantId} : restriction facultative à un seul commerçant (null = aucune restriction).</li>
 * </ul>
 */
public record CreateVirtualCardRequest(
        @NotBlank @Size(max = 64) String accountNumber,
        @NotNull @Positive Long maxAmountCents,
        @Size(max = 32) String merchantId) {
}
