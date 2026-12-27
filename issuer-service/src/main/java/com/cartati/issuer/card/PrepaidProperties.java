package com.cartati.issuer.card;

import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Positive;
import java.math.BigDecimal;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.validation.annotation.Validated;

/**
 * CFL-52 : configuration des plafonds de solde
 * des cartes prépayées rechargeables.
 */
@Validated
@ConfigurationProperties(prefix = "cartati.issuer.prepaid")
public record PrepaidProperties(

        @DefaultValue("200000")
        @Positive
        long anonymousMaxBalanceCents,

        @DefaultValue("2000000")
        @Positive
        long verifiedMaxBalanceCents
) {

    @AssertTrue(message =
            "Le plafond vérifié doit être supérieur au plafond anonyme")
    public boolean isLimitConfigurationValid() {
        return verifiedMaxBalanceCents > anonymousMaxBalanceCents;
    }

    public BigDecimal maxBalanceFor(PrepaidLevel level) {
        return switch (level) {
            case ANONYMOUS ->
                    BigDecimal.valueOf(anonymousMaxBalanceCents, 2);

            case VERIFIED ->
                    BigDecimal.valueOf(verifiedMaxBalanceCents, 2);
        };
    }
}