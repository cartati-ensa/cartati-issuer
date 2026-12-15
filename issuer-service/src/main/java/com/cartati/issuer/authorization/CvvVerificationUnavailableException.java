package com.cartati.issuer.authorization;

public class CvvVerificationUnavailableException extends RuntimeException {

    public CvvVerificationUnavailableException() {
        super("An approved CVV verification provider is not configured");
    }
}
