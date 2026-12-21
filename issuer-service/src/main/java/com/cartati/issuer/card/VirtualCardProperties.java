package com.cartati.issuer.card;

import jakarta.validation.constraints.AssertTrue;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * CFL-53 : paramètres des cartes virtuelles temporaires (application.yml, préfixe
 * {@code cartati.issuer.virtual-card}).
 *
 * <p>La variante retenue est la durée courte (pas l'usage unique). La durée est configurable côté
 * serveur et validée au démarrage : l'application refuse de démarrer si elle n'est pas strictement
 * positive. Valeur par défaut : 2 heures.
 */
@Validated
@ConfigurationProperties(prefix = "cartati.issuer.virtual-card")
public record VirtualCardProperties(
        @DefaultValue("2h") Duration validity) {

    @AssertTrue(message = "cartati.issuer.virtual-card.validity doit être strictement positive")
    public boolean isValidityStrictlyPositive() {
        return validity != null && !validity.isZero() && !validity.isNegative();
    }
}
