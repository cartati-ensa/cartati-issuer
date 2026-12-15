package com.cartati.issuer.card;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * Empreinte à clé (HMAC-SHA256) du PAN pour sa recherche sans stockage du numéro,
 * et calcul du CVV.
 *
 * <p>Le CVV n'est jamais stocké, même haché : comme une vraie banque (clé CVK), l'émetteur le
 * <b>recalcule</b> à partir du PAN, de l'expiration et d'une clé secrète. Il est donc vérifiable
 * à l'autorisation sans aucune donnée dérivée du CVV en base.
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

    /**
     * CVV à 3 chiffres calculé à partir du PAN et de l'expiration (préfixe "CVV|" pour séparer
     * cet usage de l'empreinte du PAN). Même entrée = même CVV, sans rien stocker.
     */
    public String deriveCvv(String pan, int expiryMonth, int expiryYear) {
        byte[] digest = rawHmac("CVV|" + pan + "|" + expiryYear + "-" + expiryMonth);
        int value = ((digest[0] & 0xFF) << 24 | (digest[1] & 0xFF) << 16
                | (digest[2] & 0xFF) << 8 | (digest[3] & 0xFF)) & 0x7FFFFFFF;
        return String.format("%03d", value % 1000);
    }

    /** Comparaison en temps constant du CVV reçu avec le CVV recalculé. */
    public boolean cvvMatches(String pan, int expiryMonth, int expiryYear, String cvv) {
        if (cvv == null) {
            return false;
        }
        return MessageDigest.isEqual(
                deriveCvv(pan, expiryMonth, expiryYear).getBytes(StandardCharsets.US_ASCII),
                cvv.getBytes(StandardCharsets.US_ASCII));
    }

    private String hmac(String data) {
        return HexFormat.of().formatHex(rawHmac(data));
    }

    private byte[] rawHmac(String data) {
        try {
            Mac mac = Mac.getInstance(ALGORITHM);
            mac.init(key);
            return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC indisponible", e);
        }
    }
}