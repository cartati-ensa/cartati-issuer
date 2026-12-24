package com.cartati.issuer.reconciliation;

import com.cartati.issuer.settlement.OperationType;
import com.cartati.issuer.settlement.PaymentOperation;
import com.cartati.issuer.settlement.PaymentOperationRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class SettlementReconciliationService {

    private static final Pattern FILENAME_PATTERN = Pattern.compile(
            "^CARTATI_SETTLEMENT_(.+)_(\\d{8})_(\\d{3})\\.csv$");

    private final ReconciliationFileRepository fileRepository;
    private final ReconciliationDiscrepancyRepository discrepancyRepository;
    private final PaymentOperationRepository paymentOperationRepository;
    private final SettlementCsvParser csvParser;
    private final Clock clock;
    private final String issuerId;
    private final TransactionTemplate transactionTemplate;

    public SettlementReconciliationService(
            ReconciliationFileRepository fileRepository,
            ReconciliationDiscrepancyRepository discrepancyRepository,
            PaymentOperationRepository paymentOperationRepository,
            SettlementCsvParser csvParser,
            Clock clock,
            @Value("${cartati.issuer.reconciliation.issuer-id:issuer-service}") String issuerId,
            PlatformTransactionManager transactionManager) {
        this.fileRepository = fileRepository;
        this.discrepancyRepository = discrepancyRepository;
        this.paymentOperationRepository = paymentOperationRepository;
        this.csvParser = csvParser;
        this.clock = clock;
        this.issuerId = issuerId;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public synchronized ReconciliationFile process(
            String filename,
            String csvContent,
            String ingestionSource,
            String kafkaIssuerId) {
        FilenameMetadata filenameMetadata = parseFilename(filename);

        UUID headerFileId = extractHeaderFileId(csvContent);
        if (headerFileId != null) {
            ReconciliationFile duplicate = fileRepository.findByFileId(headerFileId).orElse(null);
            if (duplicate != null) {
                return duplicate;
            }
        }

        try {
            return transactionTemplate.execute(status -> processInTransaction(
                    filename,
                    csvContent,
                    ingestionSource,
                    filenameMetadata,
                    headerFileId,
                    kafkaIssuerId));
        } catch (DataIntegrityViolationException exception) {
            if (headerFileId != null) {
                ReconciliationFile winner = fileRepository.findByFileId(headerFileId).orElse(null);
                if (winner != null) {
                    return winner;
                }
            }
            ReconciliationFile sequenceWinner =
                    fileRepository.findFirstByIssuerIdAndSettlementDateOrderBySequenceNumberDesc(
                            filenameMetadata.issuerId(),
                            filenameMetadata.settlementDate())
                            .orElse(null);
            if (sequenceWinner != null
                    && sequenceWinner.getSequenceNumber() == filenameMetadata.sequenceNumber()) {
                return sequenceWinner;
            }
            throw exception;
        }
    }

    private ReconciliationFile processInTransaction(
            String filename,
            String csvContent,
            String ingestionSource,
            FilenameMetadata filenameMetadata,
            UUID headerFileId,
            String kafkaIssuerId) {
        ReconciliationFile duplicate = headerFileId == null
                ? null
                : fileRepository.findByFileId(headerFileId).orElse(null);
        if (duplicate != null) {
            return duplicate;
        }

        ReconciliationFile previous = fileRepository
                .findFirstByIssuerIdAndSettlementDateOrderBySequenceNumberDesc(
                        filenameMetadata.issuerId(),
                        filenameMetadata.settlementDate())
                .orElse(null);
        if (previous != null && filenameMetadata.sequenceNumber() <= previous.getSequenceNumber()) {
            throw new SettlementValidationException(
                    "Sequence non superieure au fichier precedent pour issuerId et settlementDate");
        }

        Instant started = clock.instant();
        ReconciliationFile file = new ReconciliationFile(
                headerFileId,
                filename,
                filenameMetadata.issuerId(),
                filenameMetadata.settlementDate(),
                filenameMetadata.sequenceNumber(),
                previous,
                null,
                started,
                ingestionSource,
                "FAILED_VALIDATION",
                "PROCESSING",
                csvContent);
        fileRepository.saveAndFlush(file);

        ParsedSettlementFile parsed;
        try {
            parsed = csvParser.parse(csvContent);
        } catch (SettlementValidationException | ArithmeticException validationError) {
            file.markFailedValidation(validationError.getMessage(), clock.instant());
            fileRepository.saveAndFlush(file);
            return file;
        }

        if (!issuerId.equals(parsed.issuerId())) {
            file.markFailedValidation("issuerId ne correspond pas a cet emetteur", clock.instant());
            fileRepository.saveAndFlush(file);
            return file;
        }
        if (!filenameMetadata.issuerId().equals(parsed.issuerId())
                || !filenameMetadata.settlementDate().equals(parsed.settlementDate())) {
            file.markFailedValidation("Le nom de fichier ne correspond pas aux champs H", clock.instant());
            fileRepository.saveAndFlush(file);
            return file;
        }
        if (kafkaIssuerId != null && !kafkaIssuerId.equals(filenameMetadata.issuerId())) {
            file.markFailedValidation("Kafka issuerId ne correspond pas au nom de fichier", clock.instant());
            fileRepository.saveAndFlush(file);
            return file;
        }
        if (!parsed.fileId().equals(headerFileId)) {
            file.markFailedValidation("fileId inconsistant", clock.instant());
            fileRepository.saveAndFlush(file);
            return file;
        }

        reconcile(file, parsed);
        fileRepository.saveAndFlush(file);
        return file;
    }

    private void reconcile(ReconciliationFile file, ParsedSettlementFile received) {
        LocalDate date = received.settlementDate();
        Instant from = date.atStartOfDay(ZoneOffset.UTC).toInstant();
        Instant to = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant();

        Map<String, PaymentOperation> issuerMovements = new HashMap<>();
        for (PaymentOperation operation : paymentOperationRepository
                .findByOperationTypeAndRespondedAtGreaterThanEqualAndRespondedAtLessThan(
                        OperationType.CAPTURE, from, to)) {
            issuerMovements.put("CAPTURE:" + operation.getTransactionId(), operation);
        }
        for (PaymentOperation operation : paymentOperationRepository
                .findByOperationTypeAndRespondedAtGreaterThanEqualAndRespondedAtLessThan(
                        OperationType.REFUND, from, to)) {
            issuerMovements.put("REFUND:" + operation.getTransactionId() + ":" + operation.getIdempotencyKey(),
                    operation);
        }

        Map<String, SettlementDetailRecord> receivedMovements = new HashMap<>();
        int matchingCount = 0;
        List<ReconciliationDiscrepancy> discrepancies = new ArrayList<>();

        for (SettlementDetailRecord detail : received.details()) {
            String key = movementKey(detail);
            receivedMovements.put(key, detail);
            PaymentOperation issuerMovement = issuerMovements.get(key);

            if (issuerMovement == null) {
                discrepancies.add(new ReconciliationDiscrepancy(
                        file,
                        detail.lineNumber(),
                        detail.transactionId(),
                        detail.refundId(),
                        detail.movementType(),
                        "MISSING_AT_ISSUER",
                        null,
                        detail.amount(),
                        null,
                        detail.transactionStatus(),
                        "Movement present in the settlement file but absent from issuer persistence"));
                continue;
            }

            long issuerAmount = cents(issuerMovement);
            if (issuerAmount != detail.amount()) {
                discrepancies.add(new ReconciliationDiscrepancy(
                        file,
                        detail.lineNumber(),
                        detail.transactionId(),
                        detail.refundId(),
                        detail.movementType(),
                        "AMOUNT_MISMATCH",
                        issuerAmount,
                        detail.amount(),
                        issuerMovement.getTransactionStatus(),
                        detail.transactionStatus(),
                        "Movement amount differs from issuer persistence"));
                continue;
            }
            if (!issuerMovement.getTransactionStatus().equals(detail.transactionStatus())) {
                discrepancies.add(new ReconciliationDiscrepancy(
                        file,
                        detail.lineNumber(),
                        detail.transactionId(),
                        detail.refundId(),
                        detail.movementType(),
                        "STATUS_MISMATCH",
                        issuerAmount,
                        detail.amount(),
                        issuerMovement.getTransactionStatus(),
                        detail.transactionStatus(),
                        "Movement transaction status differs from issuer persistence"));
                continue;
            }
            matchingCount++;
        }

        for (Map.Entry<String, PaymentOperation> entry : issuerMovements.entrySet()) {
            if (!receivedMovements.containsKey(entry.getKey())) {
                PaymentOperation operation = entry.getValue();
                UUID refundId = "REFUND".equals(operation.getOperationType().name())
                        ? operation.getIdempotencyKey()
                        : null;
                discrepancies.add(new ReconciliationDiscrepancy(
                        file,
                        null,
                        operation.getTransactionId(),
                        refundId,
                        operation.getOperationType().name(),
                        "MISSING_IN_FILE",
                        cents(operation),
                        null,
                        operation.getTransactionStatus(),
                        null,
                        "Movement exists in issuer persistence for settlementDate but is absent from the file"));
            }
        }

        for (ReconciliationDiscrepancy discrepancy : discrepancies) {
            discrepancyRepository.save(discrepancy);
        }

        for (ReconciliationFile latest : fileRepository
                .findByIssuerIdAndSettlementDateAndLatestValidTrue(
                        file.getIssuerId(),
                        file.getSettlementDate())) {
            latest.clearLatestValid();
            // Écrit tout de suite : la base n'accepte qu'un seul « dernier fichier valide » par journée, et
            // Hibernate pourrait sinon enregistrer le nouveau avant d'avoir retiré l'ancien.
            fileRepository.saveAndFlush(latest);
        }

        file.markReconciled(
                received.recordCount(),
                received.captureCount(),
                received.captureTotal(),
                received.refundCount(),
                received.refundTotal(),
                received.netTotal(),
                matchingCount,
                discrepancies.size(),
                clock.instant());
    }

    private static long cents(PaymentOperation operation) {
        return operation.getAmount().movePointRight(2).longValueExact();
    }

    private static String movementKey(SettlementDetailRecord detail) {
        if ("CAPTURE".equals(detail.movementType())) {
            return "CAPTURE:" + detail.transactionId();
        }
        return "REFUND:" + detail.transactionId() + ":" + detail.refundId();
    }

    private FilenameMetadata parseFilename(String filename) {
        if (filename == null) {
            throw new SettlementValidationException("filename est obligatoire");
        }
        Matcher matcher = FILENAME_PATTERN.matcher(filename);
        if (!matcher.matches()) {
            throw new SettlementValidationException("filename invalide");
        }
        try {
            LocalDate settlementDate = LocalDate.parse(
                    matcher.group(2).substring(0, 4) + "-"
                            + matcher.group(2).substring(4, 6) + "-"
                            + matcher.group(2).substring(6, 8));
            int sequenceNumber = Integer.parseInt(matcher.group(3));
            if (sequenceNumber <= 0) {
                throw new SettlementValidationException("sequence invalide");
            }
            return new FilenameMetadata(matcher.group(1), settlementDate, sequenceNumber);
        } catch (java.time.format.DateTimeParseException | NumberFormatException exception) {
            throw new SettlementValidationException("filename invalide");
        }
    }

    private static UUID extractHeaderFileId(String csvContent) {
        if (csvContent == null) {
            return null;
        }
        String[] lines = csvContent.split("\\n", -1);
        if (lines.length == 0) {
            return null;
        }
        String[] header = lines[0].split(";", -1);
        if (header.length != 6 || !"H".equals(header[0])) {
            return null;
        }
        try {
            return UUID.fromString(header[5]);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private record FilenameMetadata(String issuerId, LocalDate settlementDate, int sequenceNumber) {
    }
}
