package com.cartati.issuer.exception;

import com.cartati.issuer.card.CardType;

public class UnsupportedCardTypeException extends RuntimeException {

    public UnsupportedCardTypeException(CardType cardType) {
        super("Type de carte non géré par cette émission : " + cardType);
    }
}