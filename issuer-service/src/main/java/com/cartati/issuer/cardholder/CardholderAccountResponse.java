package com.cartati.issuer.cardholder;

import com.cartati.issuer.account.AccountStatus;

public record CardholderAccountResponse(
        long balanceCents,
        long reservedBalanceCents,
        String currency,
        AccountStatus status) {
}
