package com.cartati.issuer.authorization;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * CFL-48 : génération, chiffrement et vérification de l'OTP (6 chiffres).
 *
 * <p>Génération cryptographiquement sûre ({@link SecureRandom}), zéros initiaux conservés
 * ({@code %06d}). Le secret est chiffré par {@link OtpCipher} avant persistance et comparé en temps
 * constant. L'OTP n'est jamais journalisé.
 */
@Component
public class OtpService {

    private static final int OTP_BOUND = 1_000_000;

    private final OtpCipher cipher;
    private final OtpProperties properties;
    private final SecureRandom secureRandom = new SecureRandom();

    public OtpService(OtpCipher cipher, OtpProperties properties) {
        this.cipher = cipher;
        this.properties = properties;
    }

    /** OTP à 6 chiffres, zéros initiaux conservés. */
    public String generate() {
        return String.format("%06d", secureRandom.nextInt(OTP_BOUND));
    }

    public String encrypt(String otp, UUID transactionId) {
        return cipher.encrypt(otp, transactionId);
    }

    /** OTP en clair pour la consultation par le porteur authentifié (jamais loggé). */
    public String reveal(String storedSecret, UUID transactionId) {
        return cipher.decrypt(storedSecret, transactionId);
    }

    /** Comparaison en temps constant de l'OTP soumis avec le secret déchiffré. */
    public boolean matches(String storedSecret, String submittedOtp, UUID transactionId) {
        if (storedSecret == null || submittedOtp == null) {
            return false;
        }
        String clear = cipher.decrypt(storedSecret, transactionId);
        return MessageDigest.isEqual(
                clear.getBytes(StandardCharsets.US_ASCII),
                submittedOtp.getBytes(StandardCharsets.US_ASCII));
    }

    public Instant expiryFrom(Instant generatedAt) {
        return generatedAt.plus(properties.getTtl());
    }

    public int maxAttempts() {
        return properties.getMaxAttempts();
    }
}
