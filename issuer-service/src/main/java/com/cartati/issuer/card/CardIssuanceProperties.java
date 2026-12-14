package com.cartati.issuer.card;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * Paramètres d'émission (application.yml, préfixe cartati.issuer.card).
 * Validés au démarrage : l'application refuse de démarrer si la clé HMAC est absente ou trop courte.
 */
@Validated
@ConfigurationProperties(prefix = "cartati.issuer.card")
public record CardIssuanceProperties(
        /** BIN de la banque émettrice (6 chiffres) : le même que celui utilisé par le switch pour router. */
        @NotBlank @Pattern(regexp = "\\d{6}") String bin,
        /** Durée de validité d'une carte, en années. */
        @DefaultValue("4") @Min(1) @Max(10) int validityYears,
        /** Clé secrète HMAC (variable d'environnement CARD_HMAC_KEY, jamais dans Git). */
        @NotBlank @Size(min = 32) String hmacKey) {
}