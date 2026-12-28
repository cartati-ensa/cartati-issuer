package com.cartati.issuer.reconciliation;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.authorization.AuthorizationRecord;
import com.cartati.issuer.authorization.AuthorizationRecordRepository;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardRepository;
import com.cartati.issuer.card.CardStatus;
import com.cartati.issuer.card.CardType;
import com.cartati.issuer.settlement.OperationType;
import com.cartati.issuer.settlement.PaymentOperation;
import com.cartati.issuer.settlement.PaymentOperationRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.PageRequest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
class PostgresSettlementReconciliationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void configurePostgres(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
        properties.add("cartati.issuer.reconciliation.issuer-id", () -> "issuer-service");
    }

    @Autowired
    private SettlementReconciliationService reconciliationService;

    @Autowired
    private ReconciliationFileRepository fileRepository;

    @Autowired
    private ReconciliationDiscrepancyRepository discrepancyRepository;

    @Autowired
    private PaymentOperationRepository paymentOperationRepository;

    @Autowired
    private AuthorizationRecordRepository authorizationRecordRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Account account;
    private Card card;

    @BeforeEach
    void setUp() {
        discrepancyRepository.deleteAllInBatch();
        fileRepository.deleteAllInBatch();
        paymentOperationRepository.deleteAllInBatch();
        authorizationRecordRepository.deleteAllInBatch();
        cardRepository.deleteAllInBatch();
        accountRepository.deleteAllInBatch();

        account = accountRepository.saveAndFlush(new Account(
                "ACC-REC",
                "Reconciliation Test",
                new BigDecimal("1000.00"),
                BigDecimal.ZERO,
                "MAD",
                AccountStatus.ACTIVE));

        card = cardRepository.saveAndFlush(new Card(
                UUID.randomUUID().toString(),
                "400000******7890",
                12,
                2030,
                CardStatus.ACTIVE,
                CardType.DEBIT,
                account));
        card.setDailyLimit(new BigDecimal("500.00"));
        card.setMonthlyLimit(new BigDecimal("3000.00"));
        card = cardRepository.saveAndFlush(card);
    }

    @Test
    void fullyMatchingCaptureAndPartialFullRefundStatuses() {
        UUID transactionId = UUID.randomUUID();
        UUID partialRefundId = UUID.randomUUID();
        UUID fullRefundId = UUID.randomUUID();
        AuthorizationRecord record = authorizationRecord(transactionId);
        authorizationRecordRepository.saveAndFlush(record);

        paymentOperationRepository.saveAndFlush(PaymentOperation.capture(
                transactionId,
                "capture-fingerprint",
                new BigDecimal("125.50"),
                "CAPTUREE",
                12550L,
                Instant.parse("2026-12-14T18:02:10Z")));
        paymentOperationRepository.saveAndFlush(PaymentOperation.refund(
                partialRefundId,
                transactionId,
                "partial-fingerprint",
                new BigDecimal("50.00"),
                "CAPTUREE",
                12550L,
                5000L,
                Instant.parse("2026-12-14T19:02:10Z")));
        paymentOperationRepository.saveAndFlush(PaymentOperation.refund(
                fullRefundId,
                transactionId,
                "full-fingerprint",
                new BigDecimal("75.50"),
                "REMBOURSEE",
                12550L,
                12550L,
                Instant.parse("2026-12-14T20:02:10Z")));

        String csv = settlementCsv(
                UUID.randomUUID(),
                "2026-12-14",
                "issuer-service",
                1,
                List.of(
                        detail("1", "CAPTURE", transactionId, null, "12550", "CAPTUREE", "2026-12-14T18:02:10Z"),
                        detail("2", "REFUND", transactionId, partialRefundId, "5000", "CAPTUREE", "2026-12-14T19:02:10Z"),
                        detail("3", "REFUND", transactionId, fullRefundId, "7550", "REMBOURSEE", "2026-12-14T20:02:10Z")));

        ReconciliationFile file = reconciliationService.process(
                "CARTATI_SETTLEMENT_issuer-service_20261214_001.csv",
                csv,
                "MANUAL",
                null);

        assertThat(file.getProcessingStatus()).isEqualTo("RECONCILED");
        assertThat(file.getMatchingCount()).isEqualTo(3);
        assertThat(file.getDiscrepancyCount()).isZero();
        assertThat(file.isLatestValid()).isTrue();
    }

    /** Vu sur la VM : avec une date, PostgreSQL répondait par une erreur (H2 ne la montre pas). */
    @Test
    void theListIsFilteredByDateAndIssuerOrNotAtAll() {
        for (String day : List.of("2026-12-13", "2026-12-14")) {
            reconciliationService.process(
                    "CARTATI_SETTLEMENT_issuer-service_" + day.replace("-", "") + "_001.csv",
                    settlementCsv(UUID.randomUUID(), day, "issuer-service", 1, List.of()),
                    "MANUAL",
                    null);
        }
        LocalDate day = LocalDate.parse("2026-12-14");

        assertThat(found("issuer-service", day)).containsExactly(day);
        assertThat(found(null, day)).containsExactly(day);
        assertThat(found("issuer-service", null)).containsExactly(day, day.minusDays(1));
        assertThat(found(null, null)).containsExactly(day, day.minusDays(1));
        assertThat(found("autre-banque", day)).isEmpty();
    }

    private List<LocalDate> found(String issuerId, LocalDate settlementDate) {
        return fileRepository.search(issuerId, settlementDate, PageRequest.of(0, 20))
                .map(ReconciliationFile::getSettlementDate).getContent();
    }

    @Test
    void reportsMissingAtIssuerAndMissingInFile() {
        UUID issuerTransaction = UUID.randomUUID();
        paymentOperationRepository.saveAndFlush(PaymentOperation.capture(
                issuerTransaction,
                "issuer-fingerprint",
                new BigDecimal("10.00"),
                "CAPTUREE",
                1000L,
                Instant.parse("2026-12-14T18:00:00Z")));

        UUID unknownTransaction = UUID.randomUUID();
        String csv = settlementCsv(
                UUID.randomUUID(),
                "2026-12-14",
                "issuer-service",
                1,
                List.of(detail("1", "CAPTURE", unknownTransaction, null, "1000", "CAPTUREE", "2026-12-14T18:30:00Z")));

        ReconciliationFile file = reconciliationService.process(
                "CARTATI_SETTLEMENT_issuer-service_20261214_001.csv",
                csv,
                "MANUAL",
                null);

        assertThat(file.getDiscrepancyCount()).isEqualTo(2);
        assertThat(discrepancyRepository.findByFile_IdOrderByLineNumberAscIdAsc(file.getId()))
                .extracting(ReconciliationDiscrepancy::getDiscrepancyType)
                .contains("MISSING_AT_ISSUER", "MISSING_IN_FILE");
    }

    @Test
    void reportsAmountAndStatusMismatch() {
        UUID transactionId = UUID.randomUUID();
        paymentOperationRepository.saveAndFlush(PaymentOperation.capture(
                transactionId,
                "capture-fingerprint",
                new BigDecimal("10.00"),
                "CAPTUREE",
                1000L,
                Instant.parse("2026-12-14T18:00:00Z")));

        String amountCsv = settlementCsv(
                UUID.randomUUID(),
                "2026-12-14",
                "issuer-service",
                1,
                List.of(detail("1", "CAPTURE", transactionId, null, "900", "CAPTUREE", "2026-12-14T18:00:00Z")));
        ReconciliationFile amountFile = reconciliationService.process(
                "CARTATI_SETTLEMENT_issuer-service_20261214_001.csv",
                amountCsv,
                "MANUAL",
                null);
        assertThat(discrepancyRepository.findByFile_IdOrderByLineNumberAscIdAsc(amountFile.getId()))
                .extracting(ReconciliationDiscrepancy::getDiscrepancyType)
                .containsExactly("AMOUNT_MISMATCH");

        String statusCsv = settlementCsv(
                UUID.randomUUID(),
                "2026-12-14",
                "issuer-service",
                1,
                List.of(detail("1", "CAPTURE", transactionId, null, "1000", "REMBOURSEE", "2026-12-14T18:00:00Z")));
        ReconciliationFile statusFile = reconciliationService.process(
                "CARTATI_SETTLEMENT_issuer-service_20261214_002.csv",
                statusCsv,
                "MANUAL",
                null);
        assertThat(discrepancyRepository.findByFile_IdOrderByLineNumberAscIdAsc(statusFile.getId()))
                .extracting(ReconciliationDiscrepancy::getDiscrepancyType)
                .containsExactly("STATUS_MISMATCH");
    }

    @Test
    void emptyFileIsValidAndCaptureOnDifferentRefundDateIsHandled() {
        UUID captureTransaction = UUID.randomUUID();
        paymentOperationRepository.saveAndFlush(PaymentOperation.capture(
                captureTransaction,
                "capture-fingerprint",
                new BigDecimal("10.00"),
                "CAPTUREE",
                1000L,
                Instant.parse("2026-12-14T18:00:00Z")));

        UUID refundId = UUID.randomUUID();
        paymentOperationRepository.saveAndFlush(PaymentOperation.refund(
                refundId,
                captureTransaction,
                "refund-fingerprint",
                new BigDecimal("3.00"),
                "CAPTUREE",
                1000L,
                300L,
                Instant.parse("2026-12-15T10:00:00Z")));

        UUID emptyFileId = UUID.randomUUID();
        ReconciliationFile empty = reconciliationService.process(
                "CARTATI_SETTLEMENT_issuer-service_20261214_001.csv",
                "H;1.0;issuer-service;2026-12-14;2026-12-15T00:05:00Z;" + emptyFileId + "\n"
                        + "T;0;0;0;0;0;0\n",
                "MANUAL",
                null);
        assertThat(empty.getValidationStatus()).isEqualTo("VALID");
        assertThat(empty.getDiscrepancyCount()).isEqualTo(1);

        UUID refundFileId = UUID.randomUUID();
        ReconciliationFile refundFile = reconciliationService.process(
                "CARTATI_SETTLEMENT_issuer-service_20261215_001.csv",
                settlementCsv(
                        refundFileId,
                        "2026-12-15",
                        "issuer-service",
                        1,
                        List.of(detail("1", "REFUND", captureTransaction, refundId, "300", "CAPTUREE", "2026-12-15T10:00:00Z"))),
                "MANUAL",
                null);
        assertThat(refundFile.getMatchingCount()).isEqualTo(1);
    }

    @Test
    void invalidFileIsPersistedAndDuplicateFileIdIsNotReprocessed() {
        UUID fileId = UUID.randomUUID();
        String invalid = "H;9.9;issuer-service;2026-12-14;2026-12-15T00:05:00Z;" + fileId + "\n"
                + "T;0;0;0;0;0;0\n";

        ReconciliationFile first = reconciliationService.process(
                "CARTATI_SETTLEMENT_issuer-service_20261214_001.csv",
                invalid,
                "MANUAL",
                null);
        ReconciliationFile duplicate = reconciliationService.process(
                "CARTATI_SETTLEMENT_issuer-service_20261214_001.csv",
                invalid,
                "MANUAL",
                null);

        assertThat(first.getValidationStatus()).isEqualTo("FAILED_VALIDATION");
        assertThat(duplicate.getId()).isEqualTo(first.getId());
        assertThat(fileRepository.findAll()).hasSize(1);
    }

    @Test
    void duplicateAndConcurrentDeliveryCreateOneReport() throws Exception {
        UUID fileId = UUID.randomUUID();
        String csv = "H;1.0;issuer-service;2026-12-14;2026-12-15T00:05:00Z;" + fileId + "\n"
                + "T;0;0;0;0;0;0\n";
        String filename = "CARTATI_SETTLEMENT_issuer-service_20261214_001.csv";

        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<ReconciliationFile> first = executor.submit(
                    () -> reconciliationService.process(filename, csv, "MANUAL", null));
            Future<ReconciliationFile> second = executor.submit(
                    () -> reconciliationService.process(filename, csv, "MANUAL", null));
            ReconciliationFile firstFile = first.get();
            ReconciliationFile secondFile = second.get();
            assertThat(firstFile.getId()).isEqualTo(secondFile.getId());
            assertThat(fileRepository.findAll()).hasSize(1);
        } finally {
            executor.shutdown();
        }
    }

    @Test
    void correctedHigherSequencePreservesHistoryAndLatestValid() {
        UUID firstFileId = UUID.randomUUID();
        UUID secondFileId = UUID.randomUUID();
        String firstCsv = "H;1.0;issuer-service;2026-12-14;2026-12-15T00:05:00Z;" + firstFileId + "\n"
                + "T;0;0;0;0;0;0\n";
        String secondCsv = "H;1.0;issuer-service;2026-12-14;2026-12-15T00:10:00Z;" + secondFileId + "\n"
                + "T;0;0;0;0;0;0\n";

        ReconciliationFile first = reconciliationService.process(
                "CARTATI_SETTLEMENT_issuer-service_20261214_001.csv",
                firstCsv,
                "MANUAL",
                null);
        ReconciliationFile corrected = reconciliationService.process(
                "CARTATI_SETTLEMENT_issuer-service_20261214_002.csv",
                secondCsv,
                "MANUAL",
                null);

        assertThat(corrected.getPreviousFile().getId()).isEqualTo(first.getId());
        assertThat(fileRepository.findById(first.getId()).orElseThrow().isLatestValid()).isFalse();
        assertThat(corrected.isLatestValid()).isTrue();
    }

    /** Fichier valide, puis fichier refusé, puis fichier corrigé : le dernier doit remplacer le premier. */
    @Test
    void validFileAfterARejectedOneReplacesTheFirstValidFile() {
        // Index de la migration V9 : ici le schéma vient d'Hibernate, qui ne le crée pas.
        jdbcTemplate.execute("CREATE UNIQUE INDEX IF NOT EXISTS uk_reconciliation_latest_valid "
                + "ON reconciliation_files (issuer_id, settlement_date) WHERE latest_valid = TRUE");

        ReconciliationFile first = processEmptyFile("1.0", 1);
        ReconciliationFile rejected = processEmptyFile("9.9", 2);
        ReconciliationFile corrected = processEmptyFile("1.0", 3);

        assertThat(rejected.getValidationStatus()).isEqualTo("FAILED_VALIDATION");
        assertThat(corrected.getProcessingStatus()).isEqualTo("RECONCILED");
        assertThat(corrected.isLatestValid()).isTrue();
        assertThat(fileRepository.findById(first.getId()).orElseThrow().isLatestValid()).isFalse();

        // Liste de l'onglet « Écarts » : sans filtre, le fichier le plus récent d'abord
        assertThat(fileRepository.search(null, null, PageRequest.of(0, 60)).getContent())
                .extracting(ReconciliationFile::getSequenceNumber)
                .containsExactly(3, 2, 1);
    }

    private ReconciliationFile processEmptyFile(String formatVersion, int sequence) {
        return reconciliationService.process(
                "CARTATI_SETTLEMENT_issuer-service_20261214_%03d.csv".formatted(sequence),
                "H;" + formatVersion + ";issuer-service;2026-12-14;2026-12-15T00:05:00Z;" + UUID.randomUUID()
                        + "\nT;0;0;0;0;0;0\n",
                "MANUAL",
                null);
    }

    private AuthorizationRecord authorizationRecord(UUID transactionId) {
        return new AuthorizationRecord(
                transactionId,
                "reconciliation-fingerprint",
                new BigDecimal("125.50"),
                "MAD",
                Instant.parse("2026-12-14T10:15:31Z"),
                Instant.parse("2026-12-14T10:15:32Z"),
                card.getMaskedPan());
    }

    private static String settlementCsv(
            UUID fileId,
            String settlementDate,
            String issuerId,
            int ignoredSequence,
            List<String> details) {
        StringBuilder csv = new StringBuilder();
        csv.append("H;1.0;").append(issuerId).append(";").append(settlementDate)
                .append(";2026-12-15T00:05:00Z;").append(fileId).append('\n');
        csv.append(String.join("", details));
        int captureCount = 0;
        int refundCount = 0;
        long captureTotal = 0;
        long refundTotal = 0;
        for (String detail : details) {
            String[] fields = detail.split(";", -1);
            if ("CAPTURE".equals(fields[2])) {
                captureCount++;
                captureTotal += Long.parseLong(fields[10]);
            } else if ("REFUND".equals(fields[2])) {
                refundCount++;
                refundTotal += Long.parseLong(fields[10]);
            }
        }
        csv.append("T;").append(details.size()).append(';')
                .append(captureCount).append(';').append(captureTotal).append(';')
                .append(refundCount).append(';').append(refundTotal).append(';')
                .append(captureTotal - refundTotal).append('\n');
        return csv.toString();
    }

    private static String detail(
            String lineNumber,
            String movementType,
            UUID transactionId,
            UUID refundId,
            String amount,
            String status,
            String movementAt) {
        String refund = refundId == null ? "" : refundId.toString();
        return "D;" + lineNumber + ";" + movementType + ";" + transactionId + ";" + refund
                + ";A1B2C3;497010;497010******7890;M-0001;WEB-01;"
                + amount + ";MAD;" + status + ";2026-12-14T10:15:31Z;" + movementAt + "\n";
    }
}
