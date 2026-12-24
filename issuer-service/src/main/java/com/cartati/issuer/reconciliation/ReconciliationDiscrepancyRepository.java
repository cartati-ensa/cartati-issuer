package com.cartati.issuer.reconciliation;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;

public interface ReconciliationDiscrepancyRepository
        extends JpaRepository<ReconciliationDiscrepancy, Long> {

    List<ReconciliationDiscrepancy> findByFile_IdOrderByLineNumberAscIdAsc(Long fileId);
}
