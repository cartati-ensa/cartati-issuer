package com.cartati.issuer.cardholder;

import com.cartati.issuer.account.AccountStatus;

public record CardholderAccountResponse(
        String accountNumber,
        long balanceCents,
        long reservedBalanceCents,
        String currency,
        AccountStatus status) {
}
