package com.cartati.issuer.authorization;

import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
public class DeclineCodeMapper {

    private static final Map<AuthorizationRefusalReason, String> CONTRACT_LISTED_CODES;

    static {
        EnumMap<AuthorizationRefusalReason, String> codes = new EnumMap<>(AuthorizationRefusalReason.class);
        codes.put(AuthorizationRefusalReason.CARD_BLOCKED, "CARTE_BLOQUEE");
        codes.put(AuthorizationRefusalReason.CARD_EXPIRED, "CARTE_EXPIREE");
        codes.put(AuthorizationRefusalReason.INSUFFICIENT_FUNDS, "SOLDE_INSUFFISANT");
        codes.put(AuthorizationRefusalReason.LIMIT_EXCEEDED, "PLAFOND_DEPASSE");
        codes.put(AuthorizationRefusalReason.OTP_INVALID, "OTP_INVALIDE");
        codes.put(AuthorizationRefusalReason.CONFIRMED_FRAUD, "SUSPICION_FRAUDE");
        codes.put(AuthorizationRefusalReason.INVALID_TOKEN_OR_CRYPTOGRAM, "SUSPICION_FRAUDE");
        CONTRACT_LISTED_CODES = Map.copyOf(codes);
    }

    public Optional<String> codeFor(AuthorizationRefusalReason reason) {
        return Optional.ofNullable(CONTRACT_LISTED_CODES.get(reason));
    }
}
