package com.cartati.issuer.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.authorization.AuthorizationChannel;
import com.cartati.issuer.authorization.AuthorizationRecordRepository;
import com.cartati.issuer.authorization.AuthorizationRequest;
import com.cartati.issuer.authorization.AuthorizationService;
import com.cartati.issuer.authorization.IdempotencyConflictException;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardHasher;
import com.cartati.issuer.card.CardRepository;
import com.cartati.issuer.card.CardStatus;
import com.cartati.issuer.card.CardType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * CFL-50 : capture/remboursement sous concurrence réelle PostgreSQL. Nécessite Docker ; sans Docker
 * le test est ignoré (jamais présenté comme vert). Prouve : captures identiques simultanées (deux
 * réponses identiques, un seul débit), même operationId simultané (même réponse, un seul crédit),
 * remboursements concurrents dépassant ensemble le capturé (un seul montant admissible), et
 * reproductibilité de la réponse rejouée après une nouvelle transaction.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
class PostgresSettlementConcurrencyTest {

    private static final String PAN = "4000001234567890";

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void configurePostgres(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
    }

    @Autowired
    private SettlementService settlementService;

    @Autowired
    private AuthorizationService authorizationService;

    @Autowired
    private AuthorizationRecordRepository recordRepository;

    @Autowired
    private PaymentOperationRepository operationRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private CardHasher cardHasher;

    private Account account;
    private Card card;

    @BeforeEach
    void setUp() {
        operationRepository.deleteAllInBatch();
        recordRepository.deleteAllInBatch();
        cardRepository.deleteAllInBatch();
        accountRepository.deleteAllInBatch();

        account = accountRepository.saveAndFlush(new Account(
                "ACC-PG-SETTLE",
                "PostgreSQL Settlement Test",
                new BigDecimal("1000.00"),
                new BigDecimal("100.00"),
                "MAD",
                AccountStatus.ACTIVE));

        YearMonth expiry = YearMonth.now(ZoneOffset.UTC).plusYears(2);
        card = new Card(
                UUID.randomUUID().toString(),
                "400000******7890",
                expiry.getMonthValue(),
                expiry.getYear(),
                CardStatus.ACTIVE,
                CardType.DEBIT,
                account);
        card.setPanHash(cardHasher.hashPan(PAN));
        card = cardRepository.saveAndFlush(card);
    }

    private UUID authorizeAndCapture(long captureCents) {
        UUID transactionId = UUID.randomUUID();
        authorizationService.authorize(new AuthorizationRequest(
                transactionId, PAN, card.getExpiryMonth(), card.getExpiryYear(), null,
                10_000L, "MAD", AuthorizationChannel.POS, "M-PG-SETTLE", "MA", Instant.now()));
        settlementService.capture(new CaptureRequest(transactionId, captureCents));
        return transactionId;
    }

    private BigDecimal balance() {
        return accountRepository.findById(account.getId()).orElseThrow().getBalance();
    }

    @Test
    void concurrentIdenticalCapturesDebitOnceAndReturnSameResponse() throws Exception {
        UUID transactionId = UUID.randomUUID();
        authorizationService.authorize(new AuthorizationRequest(
                transactionId, PAN, card.getExpiryMonth(), card.getExpiryYear(), null,
                10_000L, "MAD", AuthorizationChannel.POS, "M-PG-SETTLE", "MA", Instant.now()));

        List<Outcome> outcomes = runConcurrently(
                () -> settlementService.capture(new CaptureRequest(transactionId, 8_000L)),
                () -> settlementService.capture(new CaptureRequest(transactionId, 8_000L)));

        assertThat(outcomes).allSatisfy(o -> assertThat(o.error).isNull());
        assertThat(outcomes.get(0).response).isEqualTo(outcomes.get(1).response);
        assertThat(outcomes.get(0).response.respondedAt()).isEqualTo(outcomes.get(1).response.respondedAt());
        assertThat(operationRepository.count()).isEqualTo(1);
        assertThat(balance()).isEqualByComparingTo("920.00");
    }

    @Test
    void concurrentSameOperationIdRefundsCreditOnceAndReturnSameResponse() throws Exception {
        UUID transactionId = authorizeAndCapture(8_000L);
        UUID operationId = UUID.randomUUID();

        List<Outcome> outcomes = runConcurrently(
                () -> settlementService.refund(new RefundRequest(operationId, transactionId, 3_000L, null)),
                () -> settlementService.refund(new RefundRequest(operationId, transactionId, 3_000L, null)));

        assertThat(outcomes).allSatisfy(o -> assertThat(o.error).isNull());
        assertThat(outcomes.get(0).response).isEqualTo(outcomes.get(1).response);
        assertThat(balance()).isEqualByComparingTo("950.00");
        // 1 capture (préparation) + 1 seul remboursement effectif (le rejeu ne crée pas de 2e opération).
        assertThat(operationRepository.count()).isEqualTo(2);
    }

    @Test
    void concurrentRefundsExceedingCapturedTogetherAdmitOnlyOne() throws Exception {
        UUID transactionId = authorizeAndCapture(8_000L); // capturé 80.00, solde 920

        List<Outcome> outcomes = runConcurrently(
                () -> settlementService.refund(new RefundRequest(UUID.randomUUID(), transactionId, 5_000L, null)),
                () -> settlementService.refund(new RefundRequest(UUID.randomUUID(), transactionId, 5_000L, null)));

        long successes = outcomes.stream().filter(o -> o.error == null).count();
        long exceeded = outcomes.stream()
                .filter(o -> o.error instanceof AmountExceededException)
                .count();
        assertThat(successes).isEqualTo(1);
        assertThat(exceeded).isEqualTo(1);
        // Un seul remboursement de 50 admis : solde 970.
        assertThat(balance()).isEqualByComparingTo("970.00");
        // 1 capture (préparation) + 1 seul remboursement admis.
        assertThat(operationRepository.count()).isEqualTo(2);
    }

    @Test
    void replayedCaptureResponseIsReproducibleAfterReload() {
        UUID transactionId = UUID.randomUUID();
        authorizationService.authorize(new AuthorizationRequest(
                transactionId, PAN, card.getExpiryMonth(), card.getExpiryYear(), null,
                10_000L, "MAD", AuthorizationChannel.POS, "M-PG-SETTLE", "MA", Instant.now()));

        OperationResponse original = settlementService.capture(new CaptureRequest(transactionId, 8_000L));
        // Rejeu après relecture PostgreSQL : réponse strictement identique (respondedAt figé/microsecondes).
        OperationResponse replay = settlementService.capture(new CaptureRequest(transactionId, 8_000L));

        assertThat(replay).isEqualTo(original);
    }

    @Test
    void concurrentRefundKeyOnDifferentAccountsCreditsOnlyTheWinner() throws Exception {
        UUID firstTransaction = authorizeAndCapture(8_000L);
        String otherPan = "4000001234567809";
        Account otherAccount = accountRepository.saveAndFlush(new Account(
                "ACC-PG-SETTLE-OTHER", "Other settlement test",
                new BigDecimal("1000.00"), new BigDecimal("100.00"), "MAD", AccountStatus.ACTIVE));
        Card otherCard = new Card(
                UUID.randomUUID().toString(), "400000******7809", card.getExpiryMonth(), card.getExpiryYear(),
                CardStatus.ACTIVE, CardType.DEBIT, otherAccount);
        otherCard.setPanHash(cardHasher.hashPan(otherPan));
        cardRepository.saveAndFlush(otherCard);
        UUID secondTransaction = UUID.randomUUID();
        var authorization = authorizationService.authorize(new AuthorizationRequest(
                secondTransaction, otherPan, otherCard.getExpiryMonth(), otherCard.getExpiryYear(), null,
                10_000L, "MAD", AuthorizationChannel.POS, "M-PG-SETTLE", "MA", Instant.now()));
        assertThat(authorization.status()).isEqualTo("AUTORISEE");
        settlementService.capture(new CaptureRequest(secondTransaction, 8_000L));
        UUID operationId = UUID.randomUUID();

        List<Outcome> outcomes = runConcurrently(
                () -> settlementService.refund(new RefundRequest(operationId, firstTransaction, 5_000L, null)),
                () -> settlementService.refund(new RefundRequest(operationId, secondTransaction, 5_000L, null)));

        assertThat(outcomes.stream().filter(o -> o.error == null).count()).isEqualTo(1);
        assertThat(outcomes.stream().filter(o -> o.error instanceof IdempotencyConflictException).count())
                .isEqualTo(1);
        Account firstReloaded = accountRepository.findById(account.getId()).orElseThrow();
        Account otherReloaded = accountRepository.findById(otherAccount.getId()).orElseThrow();
        assertThat(firstReloaded.getBalance().add(otherReloaded.getBalance()))
                .isEqualByComparingTo("1890.00");
        assertThat(firstReloaded.getReservedBalance()).isEqualByComparingTo("100.00");
        assertThat(otherReloaded.getReservedBalance()).isEqualByComparingTo("100.00");
        assertThat(operationRepository.count()).isEqualTo(3); // Deux captures et un seul remboursement.
        OperationResponse winner = outcomes.stream().filter(o -> o.error == null)
                .findFirst().orElseThrow().response;
        assertThat(firstReloaded.getBalance()).isEqualByComparingTo(
                winner.transactionId().equals(firstTransaction) ? "970.00" : "920.00");
        assertThat(otherReloaded.getBalance()).isEqualByComparingTo(
                winner.transactionId().equals(secondTransaction) ? "970.00" : "920.00");
    }

    private List<Outcome> runConcurrently(Callable<OperationResponse> first, Callable<OperationResponse> second)
            throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<Outcome>> futures = new ArrayList<>();
            for (Callable<OperationResponse> task : List.of(first, second)) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting for concurrent start");
                    }
                    try {
                        return new Outcome(task.call(), null);
                    } catch (Exception exception) {
                        return new Outcome(null, exception);
                    }
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS), "Both threads must be ready before release");
            start.countDown();
            List<Outcome> outcomes = new ArrayList<>();
            for (Future<Outcome> future : futures) {
                outcomes.add(future.get(30, TimeUnit.SECONDS));
            }
            return outcomes;
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private record Outcome(OperationResponse response, Exception error) {
    }
}
