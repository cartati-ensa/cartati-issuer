package com.cartati.issuer.card;

import static org.assertj.core.api.Assertions.assertThat;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.authorization.AuthorizationChannel;
import com.cartati.issuer.authorization.AuthorizationRequest;
import com.cartati.issuer.authorization.AuthorizationResponse;
import com.cartati.issuer.authorization.AuthorizationService;
import com.cartati.issuer.settlement.CaptureRequest;
import com.cartati.issuer.settlement.SettlementService;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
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
 * CFL-52 : tests de concurrence sur les cartes prépayées.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
class PostgresPrepaidConcurrencyTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void configurePostgres(
            DynamicPropertyRegistry properties) {

        properties.add(
                "spring.datasource.url",
                POSTGRES::getJdbcUrl);

        properties.add(
                "spring.datasource.username",
                POSTGRES::getUsername);

        properties.add(
                "spring.datasource.password",
                POSTGRES::getPassword);

        properties.add(
                "spring.jpa.hibernate.ddl-auto",
                () -> "create-drop");
    }

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private CardIssuanceService issuanceService;

    @Autowired
    private PrepaidTopUpService topUpService;

    @Autowired
    private AuthorizationService authorizationService;

    @Autowired
    private SettlementService settlementService;

    @Autowired
    private PrepaidClosureService closureService;

    private UUID ownerId;
    private Long accountId;
    private IssuedCardResponse issued;

    @BeforeEach
    void setUp() {

        ownerId = UUID.randomUUID();

        String accountNumber = "ACC-" + UUID.randomUUID();

        Account account = new Account(
                accountNumber,
                "Test Concurrence CFL-52",
                new BigDecimal("1000.00"),
                BigDecimal.ZERO,
                "MAD",
                AccountStatus.ACTIVE
        );

        account.setOwnerUserId(ownerId);

        accountId = accountRepository
                .saveAndFlush(account)
                .getId();

        issued = issuanceService.issueCard(
                new IssueCardRequest(
                        accountNumber,
                        CardType.PREPAID,
                        100_000L,
                        500_000L
                )
        );

        // Recharge initiale de 300 MAD
        topUp(30_000L);

        assertBalances("300.00", "0.00", "700.00");
    }

    // TEST 1 : recharge et paiement simultanés
    @Test
    void concurrentTopUpAndPaymentKeepCorrectBalance()
            throws Exception {

        runTogether(
                () -> {
                    topUp(10_000L);
                    return true;
                },
                () -> {
                    UUID transactionId = UUID.randomUUID();

                    AuthorizationResponse response =
                            authorize(transactionId, 7_000L);

                    assertThat(response.status())
                            .isEqualTo("AUTORISEE");

                    var capture = settlementService.capture(
                            new CaptureRequest(
                                    transactionId, 7_000L)
                    );

                    assertThat(capture.transactionStatus())
                            .isEqualTo("CAPTUREE");

                    return true;
                }
        );

        // 300 + 100 - 70 = 330 MAD
        assertBalances("330.00", "0.00", "600.00");
    }

    // TEST 2 : recharge et capture simultanées
    @Test
    void concurrentTopUpAndCaptureKeepCorrectBalance()
            throws Exception {

        UUID transactionId = UUID.randomUUID();

        AuthorizationResponse response =
                authorize(transactionId, 7_000L);

        assertThat(response.status())
                .isEqualTo("AUTORISEE");

        assertBalances("300.00", "70.00", "700.00");

        runTogether(
                () -> {
                    topUp(10_000L);
                    return true;
                },
                () -> {
                    var capture = settlementService.capture(
                            new CaptureRequest(
                                    transactionId, 7_000L)
                    );

                    assertThat(capture.transactionStatus())
                            .isEqualTo("CAPTUREE");

                    return true;
                }
        );

        assertBalances("330.00", "0.00", "600.00");
    }

    // TEST 3 : deux paiements simultanés sans découvert
    @Test
    void concurrentPaymentsCannotOverdrawPrepaidCard()
            throws Exception {

        List<AuthorizationResponse> results = runTogether(
                () -> authorize(UUID.randomUUID(), 20_000L),
                () -> authorize(UUID.randomUUID(), 20_000L)
        );

        // Deux paiements de 200 MAD pour seulement 300 MAD
        assertThat(results)
                .extracting(AuthorizationResponse::status)
                .containsExactlyInAnyOrder(
                        "AUTORISEE", "REFUSEE");

        AuthorizationResponse refused = results.stream()
                .filter(r -> "REFUSEE".equals(r.status()))
                .findFirst()
                .orElseThrow();

        assertThat(refused.declineCode())
                .isEqualTo("SOLDE_INSUFFISANT");

        assertBalances("300.00", "200.00", "700.00");

        Card card = reloadCard();

        assertThat(card.getAvailablePrepaidBalance())
                .isEqualByComparingTo("100.00");
    }

    // TEST 4 : deux clôtures simultanées
    @Test
    void concurrentClosuresRefundOnlyOnce()
            throws Exception {

        List<CardStatus> results = runTogether(
                () -> closureService.close(
                        issued.cardToken(), ownerId),

                () -> closureService.close(
                        issued.cardToken(), ownerId)
        );

        assertThat(results)
                .containsExactly(
                        CardStatus.CANCELLED,
                        CardStatus.CANCELLED);

        assertBalances("0.00", "0.00", "1000.00");

        assertThat(reloadCard().getStatus())
                .isEqualTo(CardStatus.CANCELLED);
    }

    // Méthodes utilitaires

    private void topUp(long amountCents) {

        topUpService.topUp(
                issued.cardToken(),
                ownerId,
                new PrepaidTopUpRequest(
                        UUID.randomUUID(),
                        amountCents
                )
        );
    }

    private AuthorizationResponse authorize(
            UUID transactionId,
            long amountCents) {

        return authorizationService.authorize(
                new AuthorizationRequest(
                        transactionId,
                        issued.pan(),
                        issued.expiryMonth(),
                        issued.expiryYear(),
                        null,
                        amountCents,
                        "MAD",
                        AuthorizationChannel.POS,
                        "M-CFL52",
                        "MA",
                        Instant.now()
                )
        );
    }

    private Card reloadCard() {

        return cardRepository
                .findByCardToken(issued.cardToken())
                .orElseThrow();
    }

    private void assertBalances(
            String cardBalance,
            String reservedBalance,
            String accountBalance) {

        Card card = reloadCard();

        Account account = accountRepository
                .findById(accountId)
                .orElseThrow();

        assertThat(card.getPrepaidBalance())
                .isEqualByComparingTo(cardBalance);

        assertThat(card.getPrepaidReservedBalance())
                .isEqualByComparingTo(reservedBalance);

        assertThat(card.getAvailablePrepaidBalance())
                .isEqualByComparingTo(
                        new BigDecimal(cardBalance)
                                .subtract(
                                        new BigDecimal(reservedBalance)
                                )
                );

        assertThat(card.getAvailablePrepaidBalance())
                .isNotNegative();

        assertThat(account.getBalance())
                .isEqualByComparingTo(accountBalance);

        assertThat(account.getReservedBalance())
                .isEqualByComparingTo("0.00");
    }

    /**
     * Synchronise le départ de deux opérations
     * exécutées dans deux threads distincts.
     */
    private <T> List<T> runTogether(
            Callable<T> first,
            Callable<T> second) throws Exception {

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CyclicBarrier barrier = new CyclicBarrier(2);

        try {

            Future<T> firstResult = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return first.call();
            });

            Future<T> secondResult = executor.submit(() -> {
                barrier.await(10, TimeUnit.SECONDS);
                return second.call();
            });

            return List.of(
                    firstResult.get(30, TimeUnit.SECONDS),
                    secondResult.get(30, TimeUnit.SECONDS)
            );

        } finally {
            executor.shutdownNow();
            executor.awaitTermination(10, TimeUnit.SECONDS);
        }
    }
}