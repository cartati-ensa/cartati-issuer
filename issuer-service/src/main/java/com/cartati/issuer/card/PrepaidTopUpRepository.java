package com.cartati.issuer.card;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

public interface PrepaidTopUpRepository
        extends JpaRepository<PrepaidTopUp, Long> {

    Optional<PrepaidTopUp> findByTransactionId(
            UUID transactionId);
}