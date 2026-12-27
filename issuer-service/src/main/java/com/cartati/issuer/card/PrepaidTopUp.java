package com.cartati.issuer.card;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * CFL-52 : historique des recharges prépayées réussies.
 */
@Entity
@Table(
        name = "prepaid_top_ups",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_prepaid_top_up_transaction",
                columnNames = "transaction_id"))
public class PrepaidTopUp {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "transaction_id", nullable = false,
            updatable = false)
    private UUID transactionId;

    @Column(name = "card_id", nullable = false,
            updatable = false)
    private Long cardId;

    @Column(name = "account_id", nullable = false,
            updatable = false)
    private Long accountId;

    @Column(name = "actor_id", nullable = false,
            updatable = false)
    private UUID actorId;

    @Column(nullable = false, precision = 19, scale = 2,
            updatable = false)
    private BigDecimal amount;

    @Column(name = "balance_after", nullable = false,
            precision = 19, scale = 2, updatable = false)
    private BigDecimal balanceAfter;

    @Column(name = "available_balance_after", nullable = false,
            precision = 19, scale = 2, updatable = false)
    private BigDecimal availableBalanceAfter;

    @Column(name = "processed_at", nullable = false,
            updatable = false)
    private Instant processedAt;

    protected PrepaidTopUp() {
    }

    public PrepaidTopUp(
            UUID transactionId,
            Long cardId,
            Long accountId,
            UUID actorId,
            BigDecimal amount,
            BigDecimal balanceAfter,
            BigDecimal availableBalanceAfter,
            Instant processedAt) {

        this.transactionId = transactionId;
        this.cardId = cardId;
        this.accountId = accountId;
        this.actorId = actorId;
        this.amount = amount;
        this.balanceAfter = balanceAfter;
        this.availableBalanceAfter = availableBalanceAfter;
        this.processedAt = processedAt;
    }

    public Long getId() {
        return id;
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public Long getCardId() {
        return cardId;
    }

    public Long getAccountId() {
        return accountId;
    }

    public UUID getActorId() {
        return actorId;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public BigDecimal getBalanceAfter() {
        return balanceAfter;
    }

    public BigDecimal getAvailableBalanceAfter() {
        return availableBalanceAfter;
    }

    public Instant getProcessedAt() {
        return processedAt;
    }
}