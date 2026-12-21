package com.cartati.issuer.settlement;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.stereotype.Component;

/**
 * CFL-49/50 : empreinte d'une demande de reversal/capture/remboursement, pour distinguer un rejeu identique
 * (même réponse) d'une réutilisation de clé avec un contenu différent ({@code IDEMPOTENCY_CONFLICT}).
 *
 * <p>SHA-256 d'une sérialisation canonique longueur-préfixée. Aucune donnée sensible n'entre ici
 * (ni PAN, ni CVV, ni OTP ne figurent dans ces requêtes) : une simple empreinte suffit, sans secret.
 */
@Component
public class OperationFingerprinter {

    public String capture(CaptureRequest request) {
        StringBuilder canonical = new StringBuilder();
        append(canonical, "CAPTURE");
        append(canonical, request.transactionId().toString());
        append(canonical, Long.toString(request.amountCents()));
        return digest(canonical.toString());
    }

    public String refund(RefundRequest request) {
        StringBuilder canonical = new StringBuilder();
        append(canonical, "REFUND");
        append(canonical, request.operationId().toString());
        append(canonical, request.transactionId().toString());
        append(canonical, Long.toString(request.amountCents()));
        append(canonical, request.reason());
        return digest(canonical.toString());
    }

    public String reversal(ReversalRequest request) {
        StringBuilder canonical = new StringBuilder();
        append(canonical, "REVERSAL");
        append(canonical, request.transactionId().toString());
        append(canonical, request.reason().name());
        return digest(canonical.toString());
    }

    private static String digest(String canonical) {
        try {
            MessageDigest sha256 = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(sha256.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required to fingerprint settlement operations", exception);
        }
    }

    private static void append(StringBuilder canonical, String value) {
        if (value == null) {
            canonical.append("-1:");
        } else {
            canonical.append(value.length()).append(':').append(value);
        }
    }
}
