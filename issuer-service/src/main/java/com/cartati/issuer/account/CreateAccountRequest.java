package com.cartati.issuer.account;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * CFL-46 : ouverture d'un compte par le personnel de la banque.
 * Sans {@code accountNumber}, la banque génère le numéro.
 * Montant en centimes (règle commune des messages) ; {@code ownerUserId} = id du porteur dans le socle,
 * nécessaire pour qu'il consulte ses OTP et mette sa carte en opposition.
 */
public record CreateAccountRequest(
        @Size(max = 64) @Pattern(regexp = ".*\\S.*", message = "ne doit pas être vide") String accountNumber,
        @NotBlank @Size(max = 255) String accountHolderName,
        UUID ownerUserId,
        @NotNull @PositiveOrZero Long initialBalanceCents,
        @Pattern(regexp = "MAD", message = "seule la devise MAD est acceptée") String currency) {
}
