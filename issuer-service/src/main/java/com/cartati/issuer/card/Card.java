package com.cartati.issuer.card;

import com.cartati.issuer.account.Account;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import java.math.BigDecimal;

@Entity
@Table(
        name = "cards",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_card_card_token", columnNames = "card_token"),
                // CFL-46 : empreinte du PAN, unique (plusieurs NULL autorisés : cartes créées avant CFL-46)
                @UniqueConstraint(name = "uk_card_pan_hash", columnNames = "pan_hash")
        })
public class Card {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @NotBlank
    @Size(max = 128)
    @Column(name = "card_token", nullable = false, length = 128)
    private String cardToken;

    @NotBlank
    @Size(max = 32)
    @Column(name = "masked_pan", nullable = false, length = 32)
    private String maskedPan;


    /** HMAC-SHA256 du PAN (clé secrète)  */
    @Size(max = 64)
    @Column(name = "pan_hash", length = 64)
    private String panHash;

    @DecimalMin("0.01")
    @Digits(integer = 17, fraction = 2)
    @Column(name = "daily_limit", precision = 19, scale = 2)
    private BigDecimal dailyLimit;

    @DecimalMin("0.01")
    @Digits(integer = 17, fraction = 2)
    @Column(name = "monthly_limit", precision = 19, scale = 2)
    private BigDecimal monthlyLimit;

    @NotNull
    @Min(1)
    @Max(12)
    @Column(name = "expiry_month", nullable = false)
    private Integer expiryMonth;

    @NotNull
    @Min(1)
    @Column(name = "expiry_year", nullable = false)
    private Integer expiryYear;

    /**
     * CFL-53 : instant d'expiration d'une carte virtuelle temporaire (UTC). Null pour une carte
     * ordinaire ; sa présence marque la carte comme virtuelle.
     */
    @Column(name = "virtual_expires_at")
    private Instant virtualExpiresAt;

    /**
     * CFL-53 : enveloppe cumulée des montants autorisés (AUTORISEE + EN_ATTENTE) d'une carte virtuelle.
     * Null pour une carte ordinaire (plafonds journalier/mensuel habituels).
     */
    @Digits(integer = 17, fraction = 2)
    @Column(name = "max_amount", precision = 19, scale = 2)
    private BigDecimal maxAmount;

    /**
     * CFL-53 : restriction facultative à un seul commerçant (merchantId du contrat d'autorisation).
     * Null = aucune restriction.
     */
    @Size(max = 32)
    @Column(name = "merchant_restriction", length = 32)
    private String merchantRestriction;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private CardStatus status;

    @NotNull
    @Enumerated(EnumType.STRING)
    @Column(name = "card_type", nullable = false, length = 16)
    private CardType cardType;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @NotNull
    @ManyToOne(optional = false, fetch = FetchType.LAZY)
    @JoinColumn(
            name = "account_id",
            nullable = false,
            foreignKey = @ForeignKey(name = "fk_card_account"))
    private Account account;

    protected Card() {
    }

    public Card(
            String cardToken,
            String maskedPan,
            Integer expiryMonth,
            Integer expiryYear,
            CardStatus status,
            CardType cardType,
            Account account) {
        this.cardToken = cardToken;
        this.maskedPan = maskedPan;
        this.expiryMonth = expiryMonth;
        this.expiryYear = expiryYear;
        this.status = status;
        this.cardType = cardType;
        this.account = account;
    }

    @PrePersist
    void onCreate() {
        Instant now = Instant.now();
        createdAt = now;
        updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = Instant.now();
    }

    public Long getId() {
        return id;
    }

    public String getCardToken() {
        return cardToken;
    }

    public void setCardToken(String cardToken) {
        this.cardToken = cardToken;
    }

    public String getMaskedPan() {
        return maskedPan;
    }

    public void setMaskedPan(String maskedPan) {
        this.maskedPan = maskedPan;
    }

    public String getPanHash() {
        return panHash;
    }

    public void setPanHash(String panHash) {
        this.panHash = panHash;
    }

    public BigDecimal getDailyLimit() {
        return dailyLimit;
    }

    public void setDailyLimit(BigDecimal dailyLimit) {
        this.dailyLimit = dailyLimit;
    }

    public BigDecimal getMonthlyLimit() {
        return monthlyLimit;
    }

    public void setMonthlyLimit(BigDecimal monthlyLimit) {
        this.monthlyLimit = monthlyLimit;
    }

    public Integer getExpiryMonth() {
        return expiryMonth;
    }

    public void setExpiryMonth(Integer expiryMonth) {
        this.expiryMonth = expiryMonth;
    }

    public Integer getExpiryYear() {
        return expiryYear;
    }

    public void setExpiryYear(Integer expiryYear) {
        this.expiryYear = expiryYear;
    }

    public CardStatus getStatus() {
        return status;
    }

    public void setStatus(CardStatus status) {
        this.status = status;
    }

    public boolean blockForLoss() {
        if (this.status == CardStatus.BLOCKED) {
            return false;
        }

        if (this.status != CardStatus.ACTIVE) {
            throw new IllegalStateException(
                    "Seule une carte active peut être bloquée");
        }

        this.status = CardStatus.BLOCKED;
        return true;
    }
    public CardType getCardType() {
        return cardType;
    }

    public void setCardType(CardType cardType) {
        this.cardType = cardType;
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Account getAccount() {
        return account;
    }

    public void setAccount(Account account) {
        this.account = account;
    }

    public Instant getVirtualExpiresAt() {
        return virtualExpiresAt;
    }

    public void setVirtualExpiresAt(Instant virtualExpiresAt) {
        this.virtualExpiresAt = virtualExpiresAt;
    }

    public BigDecimal getMaxAmount() {
        return maxAmount;
    }

    public void setMaxAmount(BigDecimal maxAmount) {
        this.maxAmount = maxAmount;
    }

    public String getMerchantRestriction() {
        return merchantRestriction;
    }

    public void setMerchantRestriction(String merchantRestriction) {
        this.merchantRestriction = merchantRestriction;
    }

    /** CFL-53 : une carte virtuelle temporaire porte un instant d'expiration dédié. */
    public boolean isVirtual() {
        return virtualExpiresAt != null;
    }

    /**
     * CFL-53 : vraie dès l'instant exact d'expiration ({@code now >= virtualExpiresAt}, borne
     * incluse). Toujours fausse pour une carte ordinaire.
     */
    public boolean isVirtualExpired(Instant now) {
        return virtualExpiresAt != null && !now.isBefore(virtualExpiresAt);
    }
}
