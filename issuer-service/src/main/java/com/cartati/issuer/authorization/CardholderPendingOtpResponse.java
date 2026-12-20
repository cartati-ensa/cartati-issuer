package com.cartati.issuer.authorization;

import java.time.Instant;
import java.util.UUID;

/**
 * CFL-48 : paiement en attente de confirmation, tel que l'application du porteur l'affiche
 * (équivalent d'une notification de la banque). Montant en centimes. Jamais renvoyé à A/B, jamais journalisé.
 */
public record CardholderPendingOtpResponse(
        UUID transactionId,
        long amountCents,
        String currency,
        String maskedPan,
        String otp,
        Instant otpExpiresAt) {
}
