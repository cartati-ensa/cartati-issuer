package com.cartati.issuer.notification;

import com.cartati.issuer.authorization.AuthorizationRecord;
import com.cartati.issuer.authorization.AuthorizationRecordRepository;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** CFL-30 : garde les nouvelles reçues du switch et les rend à leur seul destinataire. */
@Service
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final CardholderNotificationRepository notifications;
    private final AuthorizationRecordRepository authorizations;

    public NotificationService(
            CardholderNotificationRepository notifications, AuthorizationRecordRepository authorizations) {
        this.notifications = notifications;
        this.authorizations = authorizations;
    }

    /**
     * Le client est retrouvé par la transaction : le message ne contient aucune donnée de carte. Une transaction
     * inconnue (refusée par le switch avant d'arriver ici) ou sans carte n'a pas de destinataire.
     */
    @Transactional
    public void receive(PaymentEvent event) {
        if (!event.isComplete()) {
            log.warn("Notification incomplète ignorée");
            return;
        }
        if (notifications.existsByEventId(event.eventId())) {
            return; // Kafka peut livrer deux fois le même message
        }
        AuthorizationRecord payment = authorizations.findByTransactionId(event.transactionId()).orElse(null);
        UUID owner = payment == null || payment.getCard() == null
                ? null : payment.getCard().getAccount().getOwnerUserId();
        if (owner == null) {
            log.info("[transactionId={}] Notification {} sans destinataire", event.transactionId(), event.type());
            return;
        }
        notifications.save(new CardholderNotification(event, owner, payment.getMaskedPan()));
        log.info("[transactionId={}] Notification {} enregistrée", event.transactionId(), event.type());
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> latest(UUID ownerUserId) {
        return notifications.findTop20ByOwnerUserIdOrderByOccurredAtDescIdDesc(ownerUserId).stream()
                .map(NotificationResponse::from)
                .toList();
    }
}
