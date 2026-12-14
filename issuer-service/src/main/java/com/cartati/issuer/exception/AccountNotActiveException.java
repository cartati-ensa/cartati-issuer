package com.cartati.issuer.exception;

import com.cartati.issuer.account.AccountStatus;

public class AccountNotActiveException extends RuntimeException {

    public AccountNotActiveException(String accountNumber, AccountStatus status) {
        super("Le compte " + accountNumber + " n'est pas actif (statut : " + status + ")");
    }
}