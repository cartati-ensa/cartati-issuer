package com.cartati.issuer.exception;

/**
 * CFL-53 : une carte virtuelle ne peut être liée qu'à un compte en MAD. Levée quand le compte ciblé
 * existe et appartient au porteur mais n'est pas libellé en MAD.
 */
public class VirtualCardCurrencyException extends RuntimeException {

    public VirtualCardCurrencyException(String accountNumber, String currency) {
        super("Le compte " + accountNumber + " n'est pas en MAD (devise : " + currency + ")");
    }
}
