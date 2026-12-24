package com.cartati.issuer.reconciliation;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface ReconciliationFileRepository extends JpaRepository<ReconciliationFile, Long> {

    Optional<ReconciliationFile> findByFileId(UUID fileId);

    Optional<ReconciliationFile> findFirstByIssuerIdAndSettlementDateOrderBySequenceNumberDesc(
            String issuerId,
            LocalDate settlementDate);

    @Query("""
            select file
            from ReconciliationFile file
            where (:issuerId is null or file.issuerId = :issuerId)
              and (:settlementDate is null or file.settlementDate = :settlementDate)
            order by file.settlementDate desc, file.sequenceNumber desc
            """)
    Page<ReconciliationFile> search(
            @Param("issuerId") String issuerId,
            @Param("settlementDate") LocalDate settlementDate,
            Pageable pageable);

    List<ReconciliationFile> findByIssuerIdAndSettlementDateAndLatestValidTrue(
            String issuerId,
            LocalDate settlementDate);
}
