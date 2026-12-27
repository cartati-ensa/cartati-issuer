package com.cartati.issuer.cardholder;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardStatus;
import com.cartati.issuer.card.CardType;
import com.cartati.issuer.card.PrepaidLevel;
import com.cartati.issuer.card.PrepaidProperties;
import java.math.BigDecimal;

/** Une carte sans donnée secrète, vue par son porteur ou par l'agence. {@code prepaid} est null pour les autres types. */
public record CardholderCardResponse(
        String cardToken,
        String maskedPan,
        int expiryMonth,
        int expiryYear,
        CardStatus status,
        CardType cardType,
        Long dailyLimitCents,
        Long monthlyLimitCents,
        Prepaid prepaid) {

    /**
     * CFL-73 : solde propre d'une carte prépayée.
     *
     * @param maxBalanceCents plafond du solde pour son niveau : il limite les recharges
     * @param accountAvailableCents ce que le compte lié peut encore verser sur la carte
     */
    public record Prepaid(
            long balanceCents,
            long reservedBalanceCents,
            PrepaidLevel level,
            long maxBalanceCents,
            long accountAvailableCents) {
    }

    /** À appeler dans une transaction : lit le compte lié d'une carte prépayée. */
    public static CardholderCardResponse from(Card card, PrepaidProperties properties) {
        return new CardholderCardResponse(
                card.getCardToken(),
                card.getMaskedPan(),
                card.getExpiryMonth(),
                card.getExpiryYear(),
                card.getStatus(),
                card.getCardType(),
                toCents(card.getDailyLimit()),
                toCents(card.getMonthlyLimit()),
                card.isPrepaid() ? prepaid(card, properties) : null);
    }

    private static Prepaid prepaid(Card card, PrepaidProperties properties) {
        Account account = card.getAccount();
        return new Prepaid(
                toCents(card.getPrepaidBalance()),
                toCents(card.getPrepaidReservedBalance()),
                card.getPrepaidLevel(),
                toCents(properties.maxBalanceFor(card.getPrepaidLevel())),
                toCents(account.getBalance().subtract(account.getReservedBalance())));
    }

    private static Long toCents(BigDecimal amount) {
        return amount == null ? null : amount.movePointRight(2).longValueExact();
    }
}
