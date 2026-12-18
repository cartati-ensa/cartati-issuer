package com.cartati.issuer.authorization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardHasher;
import com.cartati.issuer.card.CardRepository;
import com.cartati.issuer.card.CardStatus;
import com.cartati.issuer.card.CardType;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.containers.PostgreSQLContainer;
import com.cartati.issuer.card.CardBlockingService;
import com.cartati.issuer.card.CardBlockingEventRepository;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
class PostgresAuthorizationConcurrencyTest {

    private static final String PAN = "4000001234567890";
    private static final String ACCOUNT_NUMBER = "ACC-PG-AUTH";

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
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private AuthorizationRecordRepository authorizationRecordRepository;

    @Autowired
    private CardBlockingService cardBlockingService;

    @Autowired
    private CardBlockingEventRepository cardBlockingEventRepository;

    @Autowired
    private CardHasher cardHasher;

    @Autowired
    private AuthorizationService authorizationService;

    @Autowired
    private OtpService otpService;

    private Account account;
    private Card card;

    @BeforeEach
    void setUp() {
        cardBlockingEventRepository.deleteAllInBatch();
        authorizationRecordRepository.deleteAllInBatch();
        cardRepository.deleteAllInBatch();
        accountRepository.deleteAllInBatch();

        account = accountRepository.saveAndFlush(new Account(
                ACCOUNT_NUMBER,
                "PostgreSQL Authorization Test",
                new BigDecimal("100.00"),
                BigDecimal.ZERO,
                "MAD",
                AccountStatus.ACTIVE));

        String cardToken = UUID.randomUUID().toString();
        YearMonth expiry = YearMonth.now(ZoneOffset.UTC).plusYears(2);
        card = new Card(
                cardToken,
                "400000******7890",
                expiry.getMonthValue(),
                expiry.getYear(),
                CardStatus.ACTIVE,
                CardType.DEBIT,
                account);
        card.setPanHash(cardHasher.hashPan(PAN));
        card.setDailyLimit(new BigDecimal("500.00"));
        card.setMonthlyLimit(new BigDecimal("3000.00"));
        card = cardRepository.saveAndFlush(card);
    }

    @Test
    void concurrentDifferentTransactionsCannotOverReserveAccount() throws Exception {
        Instant requestedAt = Instant.now();
        AuthorizationRequest first = request(UUID.randomUUID(), 7_000L, requestedAt);
        AuthorizationRequest second = request(UUID.randomUUID(), 7_000L, requestedAt);

        List<MvcResult> results = submitConcurrently(first, second);

        assertThat(results).hasSize(2);
        List<JsonNode> bodies = results.stream().map(this::jsonBody).toList();
        assertThat(results).allSatisfy(result -> assertThat(result.getResponse().getStatus()).isEqualTo(200));
        assertThat(bodies.stream().filter(body -> body.path("status").asText().equals("AUTORISEE"))).hasSize(1);
        assertThat(bodies.stream().filter(body -> body.path("status").asText().equals("REFUSEE"))).hasSize(1);
        assertThat(bodies.stream()
                        .filter(body -> body.path("status").asText().equals("REFUSEE"))
                        .findFirst()
                        .orElseThrow()
                        .path("declineCode")
                        .asText())
                .isEqualTo("SOLDE_INSUFFISANT");

        Account finalAccount = accountRepository.findById(account.getId()).orElseThrow();
        assertThat(finalAccount.getBalance()).isEqualByComparingTo("100.00");
        assertThat(finalAccount.getReservedBalance()).isEqualByComparingTo("70.00");
        assertThat(finalAccount.getBalance().subtract(finalAccount.getReservedBalance()))
                .isEqualByComparingTo("30.00");
        assertThat(finalAccount.getReservedBalance()).isNotNegative();
        assertThat(authorizationRecordRepository.count()).isEqualTo(2);
    }

    @Test
    void concurrentIdenticalTransactionIdsReturnOneStoredResultAndReserveOnce() throws Exception {
        AuthorizationRequest request = request(UUID.randomUUID(), 7_000L, Instant.now());

        List<MvcResult> results = submitConcurrently(request, request);

        assertThat(results).hasSize(2);
        assertThat(results).allSatisfy(result -> assertThat(result.getResponse().getStatus()).isEqualTo(200));
        assertThat(results.get(0).getResponse().getContentAsString())
                .isEqualTo(results.get(1).getResponse().getContentAsString());
        assertThat(authorizationRecordRepository.count()).isEqualTo(1);
        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("70.00");
    }

    @Test
    void concurrentSameTransactionIdWithDifferentPayloadReturnsConflictAndReservesOnce() throws Exception {
        UUID transactionId = UUID.randomUUID();
        Instant requestedAt = Instant.now();
        AuthorizationRequest first = request(transactionId, 7_000L, requestedAt);
        AuthorizationRequest changed = request(transactionId, 6_000L, requestedAt);

        List<MvcResult> results = submitConcurrently(first, changed);

        assertThat(results).hasSize(2);
        List<MvcResult> accepted = results.stream()
                .filter(result -> result.getResponse().getStatus() == 200)
                .toList();
        List<MvcResult> conflicts = results.stream()
                .filter(result -> result.getResponse().getStatus() == 409)
                .toList();
        assertThat(accepted).hasSize(1);
        assertThat(conflicts).hasSize(1);
        assertThat(jsonBody(conflicts.getFirst()).path("code").asText()).isEqualTo("IDEMPOTENCY_CONFLICT");
        assertThat(jsonBody(conflicts.getFirst()).path("transactionId").asText()).isEqualTo(transactionId.toString());

        long acceptedAmount = jsonBody(accepted.getFirst()).path("authorizedAmountCents").asLong();
        Account finalAccount = accountRepository.findById(account.getId()).orElseThrow();
        assertThat(finalAccount.getReservedBalance())
                .isEqualByComparingTo(BigDecimal.valueOf(acceptedAmount, 2));
        assertThat(finalAccount.getReservedBalance()).isNotNegative();
        assertThat(authorizationRecordRepository.count()).isEqualTo(1);
    }

    private List<MvcResult> submitConcurrently(AuthorizationRequest... requests) throws Exception {
        CountDownLatch ready = new CountDownLatch(requests.length);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(requests.length);
        try {
            List<Future<MvcResult>> futures = new ArrayList<>();
            for (AuthorizationRequest request : requests) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timed out waiting for concurrent test start");
                    }
                    return mockMvc.perform(post("/api/v1/authorizations")
                                    .header("X-Transaction-Id", request.transactionId().toString())
                                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                                    .content(objectMapper.writeValueAsString(request)))
                            .andReturn();
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS), "Both request threads must be ready before release");
            start.countDown();
            return futures.stream().map(future -> {
                try {
                    return future.get(30, TimeUnit.SECONDS);
                } catch (Exception exception) {
                    throw new IllegalStateException("Concurrent authorization request failed", exception);
                }
            }).toList();
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentCorrectOtpSubmissionsConfirmOnceWithoutDoubleReservation() throws Exception {
        UUID transactionId = UUID.randomUUID();
        String cvv = cardHasher.deriveCvv(PAN, card.getExpiryMonth(), card.getExpiryYear());
        AuthorizationResponse pending = authorizationService.authorize(new AuthorizationRequest(
                transactionId, PAN, card.getExpiryMonth(), card.getExpiryYear(), cvv, 7_000L, "MAD",
                AuthorizationChannel.ECOMMERCE, "M-PG-OTP", "MA", Instant.now()));
        assertThat(pending.status()).isEqualTo("EN_ATTENTE");

        String otp = otpService.reveal(
                authorizationRecordRepository.findByTransactionId(transactionId).orElseThrow().getOtpSecret(),
                transactionId);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<AuthorizationResponse>> futures = new ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(executor.submit(() -> {
                    ready.countDown();
                    if (!start.await(10, TimeUnit.SECONDS)) {
                        throw new IllegalStateException("Timeout");
                    }
                    return authorizationService.submitOtp(transactionId, otp);
                }));
            }
            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();

            List<AuthorizationResponse> responses = new ArrayList<>();
            for (Future<AuthorizationResponse> future : futures) {
                responses.add(future.get(30, TimeUnit.SECONDS));
            }

            // Les deux voient la décision finale (une confirme, l'autre rejoue), même authorizationCode.
            assertThat(responses).allSatisfy(r -> assertThat(r.status()).isEqualTo("AUTORISEE"));
            assertThat(responses.get(0).authorizationCode()).isEqualTo(responses.get(1).authorizationCode());

            Account finalAccount = accountRepository.findById(account.getId()).orElseThrow();
            // Réservation unique : ni double réservation ni double libération.
            assertThat(finalAccount.getReservedBalance()).isEqualByComparingTo("70.00");
            assertThat(finalAccount.getReservedBalance()).isNotNegative();
            assertThat(authorizationRecordRepository.findByTransactionId(transactionId).orElseThrow().getOutcome())
                    .isEqualTo(AuthorizationOutcome.AUTHORIZED);
        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    private JsonNode jsonBody(MvcResult result) {
        try {
            return objectMapper.readTree(result.getResponse().getContentAsString());
        } catch (Exception exception) {
            throw new IllegalStateException("Authorization response was not valid JSON", exception);
        }
    }

    private AuthorizationRequest request(UUID transactionId, long amountCents, Instant requestedAt) {
        return new AuthorizationRequest(
                transactionId,
                PAN,
                card.getExpiryMonth(),
                card.getExpiryYear(),
                null,
                amountCents,
                "MAD",
                AuthorizationChannel.POS,
                "M-PG-TEST",
                "MA",
                requestedAt);
    }


    @Test
    void concurrentCardBlockingCreatesOnlyOneAuditOnPostgres()
            throws Exception {

        UUID ownerId = UUID.randomUUID();

        account.setOwnerUserId(ownerId);
        accountRepository.saveAndFlush(account);

        String token = card.getCardToken();

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        try {
            Future<CardStatus> first = executor.submit(() -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timeout");
                }

                return cardBlockingService.blockForLoss(
                        token, ownerId);
            });

            Future<CardStatus> second = executor.submit(() -> {
                ready.countDown();

                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timeout");
                }

                return cardBlockingService.blockForLoss(
                        token, ownerId);
            });

            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();

            assertThat(first.get(30, TimeUnit.SECONDS))
                    .isEqualTo(CardStatus.BLOCKED);

            assertThat(second.get(30, TimeUnit.SECONDS))
                    .isEqualTo(CardStatus.BLOCKED);

            // Vérifier le statut en base
            assertThat(cardRepository.findById(card.getId())
                    .orElseThrow().getStatus())
                    .isEqualTo(CardStatus.BLOCKED);

            // Vérifier l'absence de duplication de l'audit
            assertThat(cardBlockingEventRepository
                    .findAllByCardId(card.getId()))
                    .hasSize(1);

        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentPaymentAndCardBlocking() throws Exception {

        UUID ownerId = UUID.randomUUID();

        account.setOwnerUserId(ownerId);
        accountRepository.saveAndFlush(account);

        String token = card.getCardToken();

        AuthorizationRequest paymentRequest =
                request(UUID.randomUUID(), 7_000L, Instant.now());

        ExecutorService executor =
                Executors.newFixedThreadPool(2);

        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {

            Future<CardStatus> blocking = executor.submit(() -> {
                ready.countDown();
                if (!start.await(10, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("Timeout");
                }
                return cardBlockingService.blockForLoss(token, ownerId);
            });

            Future<AuthorizationResponse> payment =
                    executor.submit(() -> {
                        ready.countDown();
                        if (!start.await(10, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("Timeout");
                        }
                        return authorizationService.authorize(paymentRequest);
                    });

            assertTrue(ready.await(10, TimeUnit.SECONDS));
            start.countDown();

            assertThat(blocking.get(30, TimeUnit.SECONDS))
                    .isEqualTo(CardStatus.BLOCKED);

            AuthorizationResponse response =
                    payment.get(30, TimeUnit.SECONDS);

            Account reloadedAccount = accountRepository
                    .findById(account.getId()).orElseThrow();

            if ("AUTORISEE".equals(response.status())) {

                assertThat(reloadedAccount.getReservedBalance())
                        .isEqualByComparingTo("70.00");

            } else {

                assertThat(response.status())
                        .isEqualTo("REFUSEE");

                assertThat(response.declineCode())
                        .isEqualTo("CARTE_BLOQUEE");

                assertThat(reloadedAccount.getReservedBalance())
                        .isEqualByComparingTo("0.00");
            }

            assertThat(cardRepository.findById(card.getId())
                    .orElseThrow().getStatus())
                    .isEqualTo(CardStatus.BLOCKED);

            assertThat(cardBlockingEventRepository
                    .findAllByCardId(card.getId()))
                    .hasSize(1);

            // Tout nouveau paiement après le blocage
            // doit obligatoirement être refusé.

            AuthorizationResponse nextPayment =
                    authorizationService.authorize(
                            request(UUID.randomUUID(),
                                    1_000L, Instant.now()));

            assertThat(nextPayment.status())
                    .isEqualTo("REFUSEE");

            assertThat(nextPayment.declineCode())
                    .isEqualTo("CARTE_BLOQUEE");

        } finally {
            start.countDown();
            executor.shutdownNow();
        }
    }


}
