package com.cartati.issuer.settlement;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentOperationRepository extends JpaRepository<PaymentOperation, Long> {

    /**
     * Recherche par clé d'idempotence (transactionId pour reversal/capture, operationId pour
     * remboursement). L'opération est relue sous le verrou transactionnel avant tout mouvement financier.
     */
    Optional<PaymentOperation> findByOperationTypeAndIdempotencyKey(OperationType operationType, UUID idempotencyKey);
}
