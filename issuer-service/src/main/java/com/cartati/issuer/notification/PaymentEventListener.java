package com.cartati.issuer.notification;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

/**
 * CFL-30 : lit les notifications envoyées par le switch. Groupe séparé de la compensation (CFL-62) : un problème
 * sur l'une ne bloque pas l'autre.
 */
@Component
@ConditionalOnProperty(name = "cartati.issuer.notifications.kafka.enabled", havingValue = "true")
public class PaymentEventListener {

    private static final Logger log = LoggerFactory.getLogger(PaymentEventListener.class);

    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;

    public PaymentEventListener(NotificationService notificationService, ObjectMapper objectMapper) {
        this.notificationService = notificationService;
        this.objectMapper = objectMapper;
    }

    @KafkaListener(
            topics = "${cartati.issuer.notifications.kafka.topic:cartati.notifications}",
            groupId = "${cartati.issuer.notifications.kafka.group-id:issuer-service-notifications}")
    public void consume(String message) {
        PaymentEvent event;
        try {
            event = objectMapper.readValue(message, PaymentEvent.class);
        } catch (JsonProcessingException unreadable) {
            // Le relire ne le réparera pas : on passe au suivant, sans recopier son contenu dans les logs
            log.warn("Notification illisible ignorée");
            return;
        }
        notificationService.receive(event);
    }
}
