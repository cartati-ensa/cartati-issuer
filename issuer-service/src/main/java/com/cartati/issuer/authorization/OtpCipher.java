package com.cartati.issuer.authorization;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

/**
 * CFL-48 : chiffrement authentifié (AES-GCM) du secret OTP persisté.
 *
 * <p>Réversible pour permettre la consultation par le porteur authentifié ; la clé serveur
 * (Base64, exactement 32 octets après décodage) protège le secret au repos. Le {@code transactionId}
 * sert de données authentifiées additionnelles (AAD) : un secret ne peut pas être déchiffré pour une
 * autre transaction. Un IV aléatoire est tiré à chaque chiffrement. Le secret n'apparaît jamais en
 * clair en base, ni dans les logs.
 */
@Component
public class OtpCipher {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int IV_LENGTH = 12;
    private static final int TAG_LENGTH_BITS = 128;
    private static final int KEY_LENGTH_BYTES = 32;

    private final SecretKey key;
    private final SecureRandom secureRandom = new SecureRandom();

    public OtpCipher(OtpProperties properties) {
        byte[] raw;
        try {
            raw = Base64.getDecoder().decode(properties.getEncryptionKey());
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException("OTP encryption key must be valid Base64", exception);
        }
        if (raw.length != KEY_LENGTH_BYTES) {
            throw new IllegalStateException(
                    "OTP encryption key must decode to exactly " + KEY_LENGTH_BYTES + " bytes");
        }
        this.key = new SecretKeySpec(raw, "AES");
    }

    /** Chiffre l'OTP (lié à sa transaction par l'AAD) et renvoie base64(IV || chiffré+tag). */
    public String encrypt(String otp, UUID transactionId) {
        byte[] iv = new byte[IV_LENGTH];
        secureRandom.nextBytes(iv);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            cipher.updateAAD(aad(transactionId));
            byte[] ciphertext = cipher.doFinal(otp.getBytes(StandardCharsets.US_ASCII));
            byte[] out = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, out, 0, iv.length);
            System.arraycopy(ciphertext, 0, out, iv.length, ciphertext.length);
            return Base64.getEncoder().encodeToString(out);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("OTP encryption unavailable", exception);
        }
    }

    /** Déchiffre un secret stocké ; toute altération, mauvaise clé ou mauvais transactionId échoue. */
    public String decrypt(String stored, UUID transactionId) {
        byte[] blob = Base64.getDecoder().decode(stored);
        if (blob.length <= IV_LENGTH) {
            throw new IllegalStateException("OTP ciphertext is too short");
        }
        byte[] iv = Arrays.copyOfRange(blob, 0, IV_LENGTH);
        byte[] ciphertext = Arrays.copyOfRange(blob, IV_LENGTH, blob.length);
        try {
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_LENGTH_BITS, iv));
            cipher.updateAAD(aad(transactionId));
            return new String(cipher.doFinal(ciphertext), StandardCharsets.US_ASCII);
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("OTP decryption failed", exception);
        }
    }

    private static byte[] aad(UUID transactionId) {
        return transactionId.toString().getBytes(StandardCharsets.US_ASCII);
    }
}
