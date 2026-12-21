package com.cartati.issuer.settlement;

/**
 * CFL-49/50 : nature d'une opération post-autorisation.
 * La clé d'idempotence diffère selon le type (transactionId pour la capture, operationId pour le
 * remboursement) ; le type entre dans la contrainte d'unicité pour éviter toute collision de clés.
 */
public enum OperationType {
    CAPTURE,
    REFUND,
    REVERSAL
}
