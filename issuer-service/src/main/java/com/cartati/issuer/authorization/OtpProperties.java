package com.cartati.issuer.authorization;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

/**
 * CFL-48 : paramètres OTP.
 *
 * <p>{@code encryptionKey} doit être une clé AES fournie en Base64 et décodant sur
 * <b>exactement 32 octets</b> (contrôle à l'initialisation de {@link OtpCipher}). Une configuration
 * absente ou invalide empêche le démarrage : aucun mécanisme dégradé non sécurisé n'est activé.
 */
@Validated
@ConfigurationProperties(prefix = "cartati.issuer.otp")
public class OtpProperties {

    @NotBlank
    private String encryptionKey;

    private Duration ttl = Duration.ofMinutes(5);

    @Min(1)
    private int maxAttempts = 3;

    public String getEncryptionKey() {
        return encryptionKey;
    }

    public void setEncryptionKey(String encryptionKey) {
        this.encryptionKey = encryptionKey;
    }

    public Duration getTtl() {
        return ttl;
    }

    public void setTtl(Duration ttl) {
        this.ttl = ttl;
    }

    public int getMaxAttempts() {
        return maxAttempts;
    }

    public void setMaxAttempts(int maxAttempts) {
        this.maxAttempts = maxAttempts;
    }
}
