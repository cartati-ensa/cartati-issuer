package com.cartati.issuer.authorization;

public class MissingAuthorizationCvvException extends RuntimeException {

    public MissingAuthorizationCvvException() {
        super("cvv is required for ECOMMERCE authorizations");
    }
}
