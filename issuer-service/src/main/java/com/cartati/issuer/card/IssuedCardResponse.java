package com.cartati.issuer.card;

public record IssuedCardResponse(
        String cardToken,
        String pan,
        String maskedPan,
        String cvv,
        int expiryMonth,
        int expiryYear,
        CardType cardType,
        CardStatus status,
        long dailyLimitCents,
        long monthlyLimitCents,
        String accountNumber) {

    @Override
    public String toString() {
        return "IssuedCardResponse[cardToken=" + cardToken + ", maskedPan=" + maskedPan + "]";
    }
}