package com.cartati.issuer.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.authorization.AuthorizationChannel;
import com.cartati.issuer.authorization.AuthorizationRecordRepository;
import com.cartati.issuer.authorization.AuthorizationRequest;
import com.cartati.issuer.authorization.AuthorizationResponse;
import com.cartati.issuer.authorization.AuthorizationService;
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

/** CFL-49 reversal locking and authorization/reversal ordering against PostgreSQL. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
class PostgresReversalConcurrencyTest {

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
    private ReversalService reversalService;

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
                "ACC-PG-REVERSAL",
                "PostgreSQL Reversal Test",
                new BigDecimal("1000.00"),
                BigDecimal.ZERO,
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

    @Test
    void concurrentDuplicateReversalsReleaseReservationOnlyOnce() throws Exception {
        UUID transactionId = UUID.randomUUID();
        authorizationService.authorize(authorizationRequest(transactionId));
        ReversalRequest request = new ReversalRequest(transactionId, ReversalReason.TIMEOUT);

        List<OperationResponse> responses = runConcurrently(
                () -> reversalService.reverse(request),
                () -> reversalService.reverse(request));

        assertThat(responses.get(0)).isEqualTo(responses.get(1));
        assertThat(responses.get(0).result()).isEqualTo("SUCCESS");
        assertThat(operationRepository.findByOperationTypeAndIdempotencyKey(OperationType.REVERSAL, transactionId))
                .isPresent();
        Account reloaded = accountRepository.findById(account.getId()).orElseThrow();
        assertThat(reloaded.getBalance()).isEqualByComparingTo("1000.00");
        assertThat(reloaded.getReservedBalance()).isEqualByComparingTo("0.00");
        assertThat(authorizationService.getState(transactionId).status()).isEqualTo("ANNULEE");
    }

    @Test
    void unknownReversalRacingLateAuthorizationNeverLeavesReservationBehind() throws Exception {
        UUID transactionId = UUID.randomUUID();
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Future<AuthorizationResponse> authorization = executor.submit(() -> {
                ready.countDown();
                await(start);
                return authorizationService.authorize(authorizationRequest(transactionId));
            });
            Future<OperationResponse> reversal = executor.submit(() -> {
                ready.countDown();
                await(start);
                return reversalService.reverse(new ReversalRequest(transactionId, ReversalReason.TIMEOUT));
            });
            assertTrue(ready.await(10, TimeUnit.SECONDS), "Both operations must be ready before release");
            start.countDown();

            AuthorizationResponse authorizationResponse = authorization.get(30, TimeUnit.SECONDS);
            OperationResponse reversalResponse = reversal.get(30, TimeUnit.SECONDS);
            Account reloaded = accountRepository.findById(account.getId()).orElseThrow();

            assertThat(authorizationResponse.status()).isIn("AUTORISEE", "REFUSEE");
            if ("REFUSEE".equals(authorizationResponse.status())) {
                assertThat(authorizationResponse.declineCode()).isEqualTo("BANQUE_INDISPONIBLE");
                assertThat(reversalResponse.result()).isEqualTo("NOTHING_TO_REVERSE");
            } else {
                assertThat(reversalResponse.result()).isEqualTo("SUCCESS");
                assertThat(authorizationService.getState(transactionId).status()).isEqualTo("ANNULEE");
            }
            assertThat(reloaded.getBalance()).isEqualByComparingTo("1000.00");
            assertThat(reloaded.getReservedBalance()).isEqualByComparingTo("0.00");
            assertThat(operationRepository.findByOperationTypeAndIdempotencyKey(OperationType.REVERSAL, transactionId))
                    .isPresent();
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private List<OperationResponse> runConcurrently(Callable<OperationResponse> first, Callable<OperationResponse> second)
            throws Exception {
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<OperationResponse>> futures = new ArrayList<>();
            for (Callable<OperationResponse> task : List.of(first, second)) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    await(start);
                    return task.call();
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS), "Both reversals must be ready before release");
            start.countDown();
            return List.of(
                    futures.get(0).get(30, TimeUnit.SECONDS),
                    futures.get(1).get(30, TimeUnit.SECONDS));
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private static void await(CountDownLatch latch) throws InterruptedException {
        if (!latch.await(10, TimeUnit.SECONDS)) {
            throw new IllegalStateException("Timed out waiting for concurrent start");
        }
    }

    private AuthorizationRequest authorizationRequest(UUID transactionId) {
        YearMonth expiry = YearMonth.now(ZoneOffset.UTC).plusYears(2);
        return new AuthorizationRequest(
                transactionId,
                PAN,
                expiry.getMonthValue(),
                expiry.getYear(),
                null,
                7_000L,
                "MAD",
                AuthorizationChannel.POS,
                "M-PG-REVERSAL",
                "MA",
                Instant.now());
    }
}
