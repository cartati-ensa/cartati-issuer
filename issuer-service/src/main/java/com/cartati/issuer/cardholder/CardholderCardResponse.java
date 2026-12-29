package com.cartati.issuer.cardholder;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardStatus;
import com.cartati.issuer.card.CardType;
import com.cartati.issuer.card.PrepaidLevel;
import com.cartati.issuer.card.PrepaidProperties;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Une carte sans donnée secrète, vue par son porteur ou par l'agence. {@code prepaid} est null pour les autres types.
 * {@code virtualCard} est null pour une carte ordinaire. {@code inWallet} : ajoutée au téléphone (CFL-55).
 */
public record CardholderCardResponse(
        String cardToken,
        String maskedPan,
        int expiryMonth,
        int expiryYear,
        CardStatus status,
        CardType cardType,
        Long dailyLimitCents,
        Long monthlyLimitCents,
        Prepaid prepaid,
        VirtualCard virtualCard,
        boolean inWallet) {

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

    /** CFL-55 : limites d'une carte virtuelle, fixées à sa création. {@code merchantId} null : tous les commerçants. */
    public record VirtualCard(Instant expiresAt, Long maxAmountCents, String merchantId) {
    }

    /** À appeler dans une transaction : lit le compte lié d'une carte prépayée. */
    public static CardholderCardResponse from(Card card, PrepaidProperties properties) {
        return new CardholderCardResponse(
                card.getCardToken(),
                card.getMaskedPan(),
                card.getExpiryMonth(),
                card.getExpiryYear(),
                // Une carte virtuelle expire à une heure précise : son statut en base ne change pas
                card.getStatus() == CardStatus.ACTIVE && card.isVirtualExpired(Instant.now())
                        ? CardStatus.EXPIRED : card.getStatus(),
                card.getCardType(),
                toCents(card.getDailyLimit()),
                toCents(card.getMonthlyLimit()),
                card.isPrepaid() ? prepaid(card, properties) : null,
                card.isVirtual() ? new VirtualCard(card.getVirtualExpiresAt(), toCents(card.getMaxAmount()),
                        card.getMerchantRestriction()) : null,
                card.getWalletToken() != null);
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
