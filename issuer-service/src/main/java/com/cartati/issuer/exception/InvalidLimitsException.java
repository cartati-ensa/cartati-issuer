package com.cartati.issuer.exception;

public class InvalidLimitsException extends RuntimeException {

    public InvalidLimitsException() {
        super("Le plafond journalier ne peut pas dépasser le plafond mensuel");
    }
}
