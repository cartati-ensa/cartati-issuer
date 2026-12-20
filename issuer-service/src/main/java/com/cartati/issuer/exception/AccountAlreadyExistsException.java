package com.cartati.issuer.exception;

public class AccountAlreadyExistsException extends RuntimeException {
    public AccountAlreadyExistsException(String accountNumber) {
        super("Un compte existe déjà avec le numéro : " + accountNumber);
    }
}
