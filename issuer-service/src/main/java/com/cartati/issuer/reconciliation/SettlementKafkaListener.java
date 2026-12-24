package com.cartati.issuer.reconciliation;

import java.nio.charset.StandardCharsets;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnProperty(
        name = "cartati.issuer.reconciliation.kafka.enabled",
        havingValue = "true")
public class SettlementKafkaListener {

    private final SettlementReconciliationService reconciliationService;

    public SettlementKafkaListener(SettlementReconciliationService reconciliationService) {
        this.reconciliationService = reconciliationService;
    }

    @KafkaListener(
            topics = "${cartati.issuer.reconciliation.kafka.topic:cartati.settlement}",
            groupId = "${cartati.issuer.reconciliation.kafka.group-id:issuer-service}")
    public void consume(
            ConsumerRecord<String, String> record,
            @Header(name = "fileName", required = false) byte[] fileNameBytes) {
        if (fileNameBytes == null) {
            throw new SettlementValidationException("Kafka fileName header is required");
        }
        String filename = new String(fileNameBytes, StandardCharsets.UTF_8);
        reconciliationService.process(
                filename,
                record.value(),
                "KAFKA",
                record.key());
    }
}
