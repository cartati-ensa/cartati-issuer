package com.cartati.issuer.authorization;

public class AuthorizationRequestMismatchException extends RuntimeException {

    public AuthorizationRequestMismatchException() {
        super("The transaction ID header must match the request body");
    }
}
