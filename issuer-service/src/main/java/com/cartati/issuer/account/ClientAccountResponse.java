package com.cartati.issuer.account;

import com.cartati.issuer.cardholder.CardholderCardResponse;
import java.util.List;

/** Espace Agence : un compte du client et ses cartes (numéros masqués, montants en centimes). */
public record ClientAccountResponse(AccountResponse account, List<CardholderCardResponse> cards) {
}
