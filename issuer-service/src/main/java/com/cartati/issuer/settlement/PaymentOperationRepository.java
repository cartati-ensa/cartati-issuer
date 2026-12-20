package com.cartati.issuer.settlement;

import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PaymentOperationRepository extends JpaRepository<PaymentOperation, Long> {

    /**
     * Recherche d'une opération par sa clé d'idempotence (transactionId pour une capture,
     * operationId pour un remboursement). Utilisée en rejeu rapide avant verrou, puis <b>à nouveau
     * après le verrou de la transaction</b> (avant toute garde d'état ou mouvement financier).
     */
    Optional<PaymentOperation> findByOperationTypeAndIdempotencyKey(OperationType operationType, UUID idempotencyKey);
}
