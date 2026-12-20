package com.cartati.issuer.account;

import java.util.UUID;

/** Vue d'un compte (montants en centimes). */
public record AccountResponse(
        String accountNumber,
        String accountHolderName,
        UUID ownerUserId,
        long balanceCents,
        long reservedBalanceCents,
        String currency,
        AccountStatus status) {

    static AccountResponse from(Account account) {
        return new AccountResponse(
                account.getAccountNumber(),
                account.getAccountHolderName(),
                account.getOwnerUserId(),
                toCents(account.getBalance()),
                toCents(account.getReservedBalance()),
                account.getCurrency(),
                account.getStatus());
    }

    private static long toCents(java.math.BigDecimal amount) {
        return amount.movePointRight(2).longValueExact();
    }
}
