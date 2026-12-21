package com.cartati.issuer.authorization;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DeclineCodeMapperTest {

    private final DeclineCodeMapper mapper = new DeclineCodeMapper();

    @Test
    void mapsOnlyCfl23ApprovedRefusalReasons() {
        assertThat(mapper.codeFor(AuthorizationRefusalReason.INSUFFICIENT_FUNDS))
                .contains("SOLDE_INSUFFISANT");
        assertThat(mapper.codeFor(AuthorizationRefusalReason.CARD_BLOCKED)).contains("CARTE_BLOQUEE");
        assertThat(mapper.codeFor(AuthorizationRefusalReason.CARD_EXPIRED)).contains("CARTE_EXPIREE");
        assertThat(mapper.codeFor(AuthorizationRefusalReason.LIMIT_EXCEEDED)).contains("PLAFOND_DEPASSE");
        assertThat(mapper.codeFor(AuthorizationRefusalReason.OTP_INVALID)).contains("OTP_INVALIDE");
        assertThat(mapper.codeFor(AuthorizationRefusalReason.CONFIRMED_FRAUD)).contains("SUSPICION_FRAUDE");
        assertThat(mapper.codeFor(AuthorizationRefusalReason.INVALID_TOKEN_OR_CRYPTOGRAM))
                .contains("SUSPICION_FRAUDE");
        assertThat(mapper.codeFor(AuthorizationRefusalReason.BANK_UNAVAILABLE))
                .contains("BANQUE_INDISPONIBLE");
    }

    @Test
    void mapsUnusableCardsToBlockedAndWrongCvvToFraud() {
        assertThat(mapper.codeFor(AuthorizationRefusalReason.CARD_NOT_FOUND)).contains("CARTE_BLOQUEE");
        assertThat(mapper.codeFor(AuthorizationRefusalReason.CARD_CANCELLED)).contains("CARTE_BLOQUEE");
        assertThat(mapper.codeFor(AuthorizationRefusalReason.ACCOUNT_INACTIVE)).contains("CARTE_BLOQUEE");
        assertThat(mapper.codeFor(AuthorizationRefusalReason.CVV_INVALID)).contains("SUSPICION_FRAUDE");
    }

    @Test
    void leavesOutcomesWithoutAnAgreedCodeUnmapped() {
        assertThat(mapper.codeFor(AuthorizationRefusalReason.ACCOUNT_CURRENCY_MISMATCH)).isEmpty();
        assertThat(mapper.codeFor(AuthorizationRefusalReason.CARD_FUNDING_MODEL_UNAVAILABLE)).isEmpty();
    }
}
