package com.cartati.issuer.authorization;

import com.cartati.issuer.card.CardIssuanceProperties;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

@Component
public class AuthorizationRequestFingerprinter {

    private static final String ALGORITHM = "HmacSHA256";
    private final SecretKeySpec key;

    public AuthorizationRequestFingerprinter(
            AuthorizationFingerprintProperties properties, CardIssuanceProperties cardIssuanceProperties) {
        if (properties.fingerprintKey().equals(cardIssuanceProperties.hmacKey())) {
            throw new IllegalStateException("Authorization fingerprint key must differ from the card HMAC key");
        }
        key = new SecretKeySpec(properties.fingerprintKey().getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    public String fingerprint(AuthorizationRequest request) {
        if (request.cvv() != null) {
            throw new CvvVerificationUnavailableException();
        }

        StringBuilder canonical = new StringBuilder();
        append(canonical, request.transactionId().toString());
        append(canonical, request.pan());
        append(canonical, request.expiryMonth().toString());
        append(canonical, request.expiryYear().toString());
        append(canonical, request.amountCents().toString());
        append(canonical, request.currency());
        append(canonical, request.channel().name());
        append(canonical, request.merchantId());
        append(canonical, request.merchantCountry());
        append(canonical, request.requestedAt().toString());

        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(canonical.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("Authorization request fingerprinting is unavailable", exception);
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
