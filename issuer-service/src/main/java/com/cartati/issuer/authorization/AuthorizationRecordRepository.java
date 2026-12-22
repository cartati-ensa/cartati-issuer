package com.cartati.issuer.authorization;

import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuthorizationRecordRepository extends JpaRepository<AuthorizationRecord, Long> {

    Optional<AuthorizationRecord> findByTransactionId(UUID transactionId);

    @Query("""
            select record
            from AuthorizationRecord record
              join fetch record.card card
              join fetch card.account account
            where account.ownerUserId = :ownerUserId
            """)
    Page<AuthorizationRecord> findOperationsByOwnerUserId(
            @Param("ownerUserId") UUID ownerUserId,
            Pageable pageable);

    /** CFL-48 : verrou pessimiste sur la ligne pour la soumission OTP et le balayage d'expiration. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select record from AuthorizationRecord record where record.transactionId = :transactionId")
    Optional<AuthorizationRecord> findByTransactionIdForUpdate(@Param("transactionId") UUID transactionId);

    /** CFL-48 : transactions en attente d'OTP dont le délai est dépassé (balayage par lots bornés). */
    @Query("""
            select record.transactionId
            from AuthorizationRecord record
            where record.outcome = com.cartati.issuer.authorization.AuthorizationOutcome.PENDING_OTP
              and record.cancelledAt is null
              and record.otpExpiresAt < :now
            order by record.otpExpiresAt asc
            """)
    List<UUID> findExpiredPendingOtp(@Param("now") Instant now, Pageable pageable);

    /**
     * CFL-53 : paiements en attente d'OTP dont la carte virtuelle a expiré (balayage par lots bornés),
     * libérés sans requête du porteur comme pour l'expiration d'OTP.
     */
    @Query("""
            select record.transactionId
            from AuthorizationRecord record
              join record.card card
            where record.outcome = com.cartati.issuer.authorization.AuthorizationOutcome.PENDING_OTP
              and record.cancelledAt is null
              and card.virtualExpiresAt is not null
              and card.virtualExpiresAt < :now
            order by card.virtualExpiresAt asc
            """)
    List<UUID> findPendingWithExpiredVirtualCard(@Param("now") Instant now, Pageable pageable);

    @Query("""
            select coalesce(sum(record.amount), 0)
            from AuthorizationRecord record
            where record.card.id = :cardId
              and record.outcome in :outcomes
              and record.cancelledAt is null
              and record.respondedAt >= :periodStart
              and record.respondedAt < :periodEnd
            """)
    BigDecimal sumAmountForCardAndOutcomesBetween(
            @Param("cardId") Long cardId,
            @Param("outcomes") Collection<AuthorizationOutcome> outcomes,
            @Param("periodStart") Instant periodStart,
            @Param("periodEnd") Instant periodEnd);

    /**
     * CFL-53 : enveloppe cumulée d'une carte virtuelle sur toute sa vie (sans fenêtre temporelle).
     * Somme des montants tenant une réservation (hors annulés) pour l'ensemble des transactions.
     */
    @Query("""
            select coalesce(sum(record.amount), 0)
            from AuthorizationRecord record
            where record.card.id = :cardId
              and record.outcome in :outcomes
              and record.cancelledAt is null
            """)
    BigDecimal sumAmountForCardAndOutcomes(
            @Param("cardId") Long cardId,
            @Param("outcomes") Collection<AuthorizationOutcome> outcomes);

    /** CFL-48 : paiements en attente d'OTP non expirés, pour l'application du porteur propriétaire. */
    @Query("""
            select record
            from AuthorizationRecord record
              join fetch record.card card
              join fetch card.account account
            where record.outcome = com.cartati.issuer.authorization.AuthorizationOutcome.PENDING_OTP
              and record.cancelledAt is null
              and record.otpExpiresAt > :now
              and account.ownerUserId = :ownerUserId
            order by record.otpExpiresAt desc
            """)
    List<AuthorizationRecord> findPendingOtpForOwner(@Param("ownerUserId") UUID ownerUserId, @Param("now") Instant now);
}
