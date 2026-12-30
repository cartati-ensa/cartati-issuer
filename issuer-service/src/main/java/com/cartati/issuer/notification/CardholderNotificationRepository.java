package com.cartati.issuer.notification;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;

public interface CardholderNotificationRepository extends JpaRepository<CardholderNotification, Long> {

    boolean existsByEventId(String eventId);

    List<CardholderNotification> findTop20ByOwnerUserIdOrderByOccurredAtDescIdDesc(UUID ownerUserId);
}
