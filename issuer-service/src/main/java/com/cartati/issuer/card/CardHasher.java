package com.cartati.issuer.card;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Empreinte à clé (HMAC-SHA256) du PAN pour sa recherche sans stockage du numéro.
 */
@Component
public class CardHasher {

    private static final String ALGORITHM = "HmacSHA256";

    private final SecretKeySpec key;

    public CardHasher(CardIssuanceProperties properties) {
        this.key = new SecretKeySpec(properties.hmacKey().getBytes(StandardCharsets.UTF_8), ALGORITHM);
    }

    /** Empreinte du PAN : sert de clé de recherche (CFL-47) sans stocker le numéro. */
    public String hashPan(String pan) {
        return hmac(pan);
    }

    private String hmac(String data) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(data.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC indisponible", e);
        }
    }
}