package com.cartati.issuer.authorization;

import com.cartati.issuer.card.Card;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
        name = "authorization_records",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_authorization_transaction_id",
                columnNames = "transaction_id"))
public class AuthorizationRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "transaction_id", nullable = false, updatable = false)
    private UUID transactionId;

    @Column(name = "request_fingerprint", length = 64, updatable = false)
    private String requestFingerprint;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private AuthorizationOutcome outcome;

    @Column(name = "decline_code", length = 32)
    private String declineCode;

    @Column(name = "authorization_code", length = 6)
    private String authorizationCode;

    @Column(nullable = false, precision = 19, scale = 2)
    private BigDecimal amount;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "responded_at", nullable = false)
    private Instant respondedAt;

    @Column(name = "authorized_amount_cents")
    private Long authorizedAmountCents;

    @Column(name = "masked_pan", nullable = false, length = 32)
    private String maskedPan;

    @Column(length = 255)
    private String message;

    /**
     * CFL-48 : indicateur historique « cette transaction a exigé un OTP ».
     * Reste {@code true} après l'état terminal (sert à distinguer « OTP requis puis terminé »
     * d'« OTP jamais applicable »), alors que la réponse ne porte {@code otpRequired=true} qu'en EN_ATTENTE.
     */
    @Column(name = "otp_required", nullable = false)
    private boolean otpRequired = false;

    /** Secret OTP chiffré (AES-GCM, base64 de IV||chiffré). Jamais en clair, effacé à l'état terminal. */
    @Column(name = "otp_secret", length = 512)
    private String otpSecret;

    @Column(name = "otp_expires_at")
    private Instant otpExpiresAt;

    @Column(name = "otp_attempts", nullable = false)
    private int otpAttempts = 0;

    /**
     * CFL-50 : montant réellement capturé (débité), fixé une seule fois à la capture. Distinct du
     * montant autorisé {@link #amount}, jamais écrasé. Null tant que la transaction n'est pas capturée.
     */
    @Column(name = "captured_amount", precision = 19, scale = 2)
    private BigDecimal capturedAmount;

    /** CFL-50 : cumul remboursé (0 par défaut). La transaction devient REMBOURSEE quand il égale le capturé. */
    @Column(name = "refunded_amount", nullable = false, precision = 19, scale = 2)
    private BigDecimal refundedAmount = BigDecimal.ZERO;

    @Column(name = "cancelled_at")
    private Instant cancelledAt;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "card_id")
    private Card card;

    protected AuthorizationRecord() {
    }

    public AuthorizationRecord(
            UUID transactionId,
            String requestFingerprint,
            BigDecimal amount,
            String currency,
            Instant requestedAt,
            Instant respondedAt,
            String maskedPan) {
        this.transactionId = transactionId;
        this.requestFingerprint = requestFingerprint;
        this.amount = amount;
        this.currency = currency;
        this.requestedAt = requestedAt;
        this.respondedAt = respondedAt;
        this.maskedPan = maskedPan;
        this.outcome = AuthorizationOutcome.PROCESSING;
    }

    public void completeApproval(String authorizationCode, Card card) {
        outcome = AuthorizationOutcome.AUTHORIZED;
        this.authorizationCode = authorizationCode;
        authorizedAmountCents = amount.movePointRight(2).longValueExact();
        this.card = card;
        maskedPan = card.getMaskedPan();
    }

    public void completeRefusal(String declineCode, String message, Card card) {
        outcome = AuthorizationOutcome.REFUSED;
        this.declineCode = declineCode;
        this.message = message;
        this.card = card;
        if (card != null) {
            maskedPan = card.getMaskedPan();
        }
    }

    /**
     * CFL-48 : fonds déjà réservés, passage en attente d'OTP. Ne fixe pas d'authorizationCode.
     * Le secret est fourni déjà chiffré.
     */
    public void completeOtpPending(String encryptedOtp, Instant otpExpiresAt, Card card) {
        outcome = AuthorizationOutcome.PENDING_OTP;
        otpRequired = true;
        this.otpSecret = encryptedOtp;
        this.otpExpiresAt = otpExpiresAt;
        this.otpAttempts = 0;
        this.card = card;
        if (card != null) {
            maskedPan = card.getMaskedPan();
        }
    }

    /** Incrémente le compteur d'essais OTP et pose un message non sensible (sans declineCode). */
    public void registerFailedOtpAttempt(String message) {
        this.otpAttempts++;
        this.message = message;
    }

    /**
     * Confirme une transaction en attente d'OTP (OTP correct, contrôles d'état re-vérifiés OK).
     * La réservation reste en place ; on efface le secret et on ne touche pas au compteur.
     */
    public void confirmAfterOtp(String authorizationCode) {
        outcome = AuthorizationOutcome.AUTHORIZED;
        this.authorizationCode = authorizationCode;
        authorizedAmountCents = amount.movePointRight(2).longValueExact();
        this.message = null; // ne pas reporter le message d'un essai incorrect précédent sur la réponse finale
        clearOtpSecret();
    }

    /** Refuse une transaction en attente d'OTP (3e échec, expiration, ou refus métier à la confirmation). */
    public void refuseAfterOtp(String declineCode, String message) {
        outcome = AuthorizationOutcome.REFUSED;
        this.declineCode = declineCode;
        this.message = message;
        clearOtpSecret();
    }

    /** Efface le secret OTP (usage unique) : il n'est plus ni vérifiable ni consultable. */
    public void clearOtpSecret() {
        this.otpSecret = null;
    }

    public boolean isOtpExpired(Instant now) {
        return otpExpiresAt != null && !now.isBefore(otpExpiresAt);
    }

    public boolean isPendingOtp() {
        return outcome == AuthorizationOutcome.PENDING_OTP && cancelledAt == null;
    }

    /** Records a reversal without replacing the original authorization decision used for idempotent replay. */
    public void cancel(Instant cancelledAt) {
        this.cancelledAt = cancelledAt;
        clearOtpSecret();
    }

    public boolean isCancelled() {
        return cancelledAt != null;
    }

    public Instant getCancelledAt() {
        return cancelledAt;
    }

    public void setMaskedPan(String maskedPan) {
        this.maskedPan = maskedPan;
    }

    public AuthorizationResponse toResponse() {
        String status = switch (outcome) {
            case AUTHORIZED -> "AUTORISEE";
            case REFUSED -> "REFUSEE";
            case PENDING_OTP -> "EN_ATTENTE";
            case PROCESSING -> throw new IllegalStateException("Authorization result is not complete");
        };
        boolean pending = outcome == AuthorizationOutcome.PENDING_OTP;
        // otpRequired/otpExpiresAt ne sont exposés que pendant l'attente ; nuls/false à l'état terminal
        // (l'historique est conservé dans la colonne otp_required, non renvoyée).
        return new AuthorizationResponse(
                transactionId,
                status,
                declineCode,
                authorizationCode,
                pending,
                pending ? otpExpiresAt : null,
                authorizedAmountCents,
                maskedPan,
                message,
                respondedAt);
    }

    /**
     * CFL-50 : capture (AUTORISEE → CAPTUREE). On ne change <b>pas</b> {@link #outcome} : la décision
     * d'autorisation reste AUTHORIZED (rejeu de décision et consommation de plafond préservés). Le
     * statut courant CAPTUREE/REMBOURSEE est dérivé par {@link #currentStatus()}.
     */
    public void capture(BigDecimal amount) {
        this.capturedAmount = amount;
    }

    /** CFL-50 : ajoute un remboursement au cumul (la transition vers REMBOURSEE est dérivée). */
    public void refund(BigDecimal amount) {
        this.refundedAmount = this.refundedAmount.add(amount);
    }

    public boolean isCaptured() {
        return capturedAmount != null;
    }

    public boolean isFullyRefunded() {
        return capturedAmount != null && refundedAmount.compareTo(capturedAmount) == 0;
    }

    public BigDecimal getCapturedAmount() {
        return capturedAmount;
    }

    public BigDecimal getRefundedAmount() {
        return refundedAmount;
    }

    public Long capturedAmountCents() {
        return capturedAmount == null ? null : capturedAmount.movePointRight(2).longValueExact();
    }

    public long refundedAmountCents() {
        return refundedAmount.movePointRight(2).longValueExact();
    }

    /**
     * CFL-50 : statut métier courant de la transaction. Si elle est capturée, il dérive du cumul
     * remboursé (CAPTUREE, ou REMBOURSEE quand le cumul égale le capturé) ; sinon il reflète la
     * décision d'autorisation. Utilisé pour la lecture d'état (GET) et le statut figé des opérations.
     */
    public String currentStatus() {
        if (cancelledAt != null) {
            return "ANNULEE";
        }
        if (capturedAmount != null) {
            return refundedAmount.compareTo(capturedAmount) == 0 ? "REMBOURSEE" : "CAPTUREE";
        }
        return switch (outcome) {
            case AUTHORIZED -> "AUTORISEE";
            case REFUSED -> "REFUSEE";
            case PENDING_OTP -> "EN_ATTENTE";
            case PROCESSING -> throw new IllegalStateException("Authorization result is not complete");
        };
    }

    /**
     * CFL-50 : projection « état courant » pour le GET B→C, distincte de {@link #toResponse()} (qui
     * rejoue la <b>décision finale</b> d'autorisation/OTP). Reflète CAPTUREE/REMBOURSEE après les
     * opérations sans modifier la réponse de décision rejouée par les POST d'autorisation/OTP.
     */
    public AuthorizationResponse toStateResponse() {
        String status = currentStatus();
        boolean pending = isPendingOtp() && capturedAmount == null;
        return new AuthorizationResponse(
                transactionId,
                status,
                declineCode,
                "AUTORISEE".equals(status) ? authorizationCode : null,
                pending,
                pending ? otpExpiresAt : null,
                authorizedAmountCents,
                maskedPan,
                message,
                respondedAt);
    }

    public UUID getTransactionId() {
        return transactionId;
    }

    public Long getId() {
        return id;
    }

    public String getRequestFingerprint() {
        return requestFingerprint;
    }

    public AuthorizationOutcome getOutcome() {
        return outcome;
    }

    public BigDecimal getAmount() {
        return amount;
    }

    public String getCurrency() {
        return currency;
    }

    public String getMaskedPan() {
        return maskedPan;
    }

    public String getDeclineCode() {
        return declineCode;
    }

    public String getAuthorizationCode() {
        return authorizationCode;
    }

    public Instant getRequestedAt() {
        return requestedAt;
    }

    public Instant getRespondedAt() {
        return respondedAt;
    }

    public Card getCard() {
        return card;
    }

    public boolean isOtpRequired() {
        return otpRequired;
    }

    public String getOtpSecret() {
        return otpSecret;
    }

    public Instant getOtpExpiresAt() {
        return otpExpiresAt;
    }

    public int getOtpAttempts() {
        return otpAttempts;
    }
}
