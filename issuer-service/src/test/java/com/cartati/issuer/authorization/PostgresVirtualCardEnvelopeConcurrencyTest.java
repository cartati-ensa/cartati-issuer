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
import org.springframework.http.MediaType;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * CFL-53 : sur PostgreSQL réel, deux autorisations concurrentes sur la même carte virtuelle ne peuvent
 * pas dépasser ensemble l'enveloppe. Le verrou pessimiste sur la carte (findByPanHashForUpdate) sérialise
 * le calcul de l'enveloppe : exactement une AUTORISEE, une REFUSEE (PLAFOND_DEPASSE). Nécessite Docker.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
class PostgresVirtualCardEnvelopeConcurrencyTest {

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

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private AccountRepository accountRepository;
    @Autowired private CardRepository cardRepository;
    @Autowired private AuthorizationRecordRepository authorizationRecordRepository;
    @Autowired private CardHasher cardHasher;

    private Account account;
    private Card card;

    @BeforeEach
    void setUp() {
        authorizationRecordRepository.deleteAllInBatch();
        cardRepository.deleteAllInBatch();
        accountRepository.deleteAllInBatch();

        // Solde largement suffisant : seule l'enveloppe (100 MAD) doit contraindre.
        account = accountRepository.saveAndFlush(new Account(
                "ACC-PG-VC", "PostgreSQL Virtual Card", new BigDecimal("1000.00"), BigDecimal.ZERO, "MAD",
                AccountStatus.ACTIVE));

        YearMonth expiry = YearMonth.now(ZoneOffset.UTC).plusYears(2);
        card = new Card(UUID.randomUUID().toString(), "400000******7890", expiry.getMonthValue(), expiry.getYear(),
                CardStatus.ACTIVE, CardType.DEBIT, account);
        card.setPanHash(cardHasher.hashPan(PAN));
        card.setMaxAmount(new BigDecimal("100.00"));
        card.setVirtualExpiresAt(Instant.now().plusSeconds(7_200));
        card = cardRepository.saveAndFlush(card);
    }

    @Test
    void concurrentAuthorizationsCannotExceedEnvelopeTogether() throws Exception {
        Instant requestedAt = Instant.now();
        AuthorizationRequest first = request(UUID.randomUUID(), 7_000L, requestedAt);
        AuthorizationRequest second = request(UUID.randomUUID(), 7_000L, requestedAt); // 70 + 70 > 100

        List<MvcResult> results = submitConcurrently(first, second);

        assertThat(results).hasSize(2);
        assertThat(results).allSatisfy(r -> assertThat(r.getResponse().getStatus()).isEqualTo(200));
        List<JsonNode> bodies = results.stream().map(this::jsonBody).toList();
        assertThat(bodies.stream().filter(b -> b.path("status").asText().equals("AUTORISEE"))).hasSize(1);
        List<JsonNode> refused = bodies.stream()
                .filter(b -> b.path("status").asText().equals("REFUSEE")).toList();
        assertThat(refused).hasSize(1);
        assertThat(refused.get(0).path("declineCode").asText()).isEqualTo("PLAFOND_DEPASSE");

        Account finalAccount = accountRepository.findById(account.getId()).orElseThrow();
        assertThat(finalAccount.getReservedBalance()).isEqualByComparingTo("70.00");
        assertThat(finalAccount.getReservedBalance()).isNotNegative();
        assertThat(authorizationRecordRepository.count()).isEqualTo(2);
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
                                    .contentType(MediaType.APPLICATION_JSON)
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

    private JsonNode jsonBody(MvcResult result) {
        try {
            return objectMapper.readTree(result.getResponse().getContentAsString());
        } catch (Exception exception) {
            throw new IllegalStateException("Authorization response was not valid JSON", exception);
        }
    }

    private AuthorizationRequest request(UUID transactionId, long amountCents, Instant requestedAt) {
        return new AuthorizationRequest(transactionId, PAN, card.getExpiryMonth(), card.getExpiryYear(), null,
                amountCents, "MAD", AuthorizationChannel.POS, "M-PG-VC", "MA", requestedAt);
    }
}
