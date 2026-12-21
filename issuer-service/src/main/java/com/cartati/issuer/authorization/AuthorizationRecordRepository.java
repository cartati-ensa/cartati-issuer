package com.cartati.issuer.authorization;

import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuthorizationRecordRepository extends JpaRepository<AuthorizationRecord, Long> {

    Optional<AuthorizationRecord> findByTransactionId(UUID transactionId);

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
