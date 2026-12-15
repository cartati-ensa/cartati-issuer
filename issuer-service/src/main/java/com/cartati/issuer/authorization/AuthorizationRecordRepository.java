package com.cartati.issuer.authorization;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface AuthorizationRecordRepository extends JpaRepository<AuthorizationRecord, Long> {

    Optional<AuthorizationRecord> findByTransactionId(java.util.UUID transactionId);

    @Query("""
            select coalesce(sum(record.amount), 0)
            from AuthorizationRecord record
            where record.card.id = :cardId
              and record.outcome = :outcome
              and record.respondedAt >= :periodStart
              and record.respondedAt < :periodEnd
            """)
    BigDecimal sumAmountForCardAndOutcomeBetween(
            @Param("cardId") Long cardId,
            @Param("outcome") AuthorizationOutcome outcome,
            @Param("periodStart") Instant periodStart,
            @Param("periodEnd") Instant periodEnd);
}
