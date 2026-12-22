package com.cartati.issuer.cardholder;

import com.cartati.issuer.card.CardStatus;
import com.cartati.issuer.card.CardType;

public record CardholderCardResponse(
        String cardToken,
        String maskedPan,
        int expiryMonth,
        int expiryYear,
        CardStatus status,
        CardType cardType,
        Long dailyLimitCents,
        Long monthlyLimitCents) {
}
