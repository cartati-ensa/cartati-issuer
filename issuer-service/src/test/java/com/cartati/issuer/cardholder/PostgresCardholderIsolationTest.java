package com.cartati.issuer.cardholder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.authorization.AuthorizationRecord;
import com.cartati.issuer.authorization.AuthorizationRecordRepository;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardBlockingEventRepository;
import com.cartati.issuer.card.CardRepository;
import com.cartati.issuer.card.CardStatus;
import com.cartati.issuer.card.CardType;
import com.cartati.issuer.security.TestJwt;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
@AutoConfigureMockMvc
class PostgresCardholderIsolationTest {

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void configurePostgres(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "create-drop");
        properties.add("bankati.jwt.secret", () -> TestJwt.SECRET);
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
    private CardBlockingEventRepository cardBlockingEventRepository;

    private UUID ownerA;
    private UUID ownerB;
    private Card cardA;
    private Card cardB;

    @BeforeEach
    void setUp() {
        cardBlockingEventRepository.deleteAllInBatch();
        authorizationRecordRepository.deleteAllInBatch();
        cardRepository.deleteAllInBatch();
        accountRepository.deleteAllInBatch();

        ownerA = UUID.randomUUID();
        ownerB = UUID.randomUUID();

        Account accountA = accountRepository.saveAndFlush(new Account(
                "ACC-CF54-A",
                "Owner A",
                new BigDecimal("100.00"),
                new BigDecimal("10.00"),
                "MAD",
                AccountStatus.ACTIVE));
        accountA.setOwnerUserId(ownerA);
        accountA = accountRepository.saveAndFlush(accountA);

        Account accountB = accountRepository.saveAndFlush(new Account(
                "ACC-CF54-B",
                "Owner B",
                new BigDecimal("200.00"),
                new BigDecimal("20.00"),
                "MAD",
                AccountStatus.ACTIVE));
        accountB.setOwnerUserId(ownerB);
        accountB = accountRepository.saveAndFlush(accountB);

        cardA = cardRepository.saveAndFlush(new Card(
                UUID.randomUUID().toString(),
                "400000******0001",
                12,
                2030,
                CardStatus.ACTIVE,
                CardType.DEBIT,
                accountA));
        cardA.setDailyLimit(new BigDecimal("500.00"));
        cardA.setMonthlyLimit(new BigDecimal("3000.00"));
        cardA = cardRepository.saveAndFlush(cardA);

        cardB = cardRepository.saveAndFlush(new Card(
                UUID.randomUUID().toString(),
                "400000******0002",
                12,
                2030,
                CardStatus.ACTIVE,
                CardType.DEBIT,
                accountB));
        cardB.setDailyLimit(new BigDecimal("600.00"));
        cardB.setMonthlyLimit(new BigDecimal("4000.00"));
        cardB = cardRepository.saveAndFlush(cardB);

        AuthorizationRecord recordA = new AuthorizationRecord(
                UUID.randomUUID(),
                "owner-a-fingerprint",
                new BigDecimal("25.00"),
                "MAD",
                Instant.parse("2026-12-22T15:00:00Z"),
                Instant.parse("2026-12-22T15:00:01Z"),
                cardA.getMaskedPan());
        recordA.completeApproval("A00001", cardA);
        recordA.capture(new BigDecimal("25.00"));
        authorizationRecordRepository.saveAndFlush(recordA);

        AuthorizationRecord recordB = new AuthorizationRecord(
                UUID.randomUUID(),
                "owner-b-fingerprint",
                new BigDecimal("45.00"),
                "MAD",
                Instant.parse("2026-12-22T15:10:00Z"),
                Instant.parse("2026-12-22T15:10:01Z"),
                cardB.getMaskedPan());
        recordB.completeApproval("B00002", cardB);
        recordB.capture(new BigDecimal("45.00"));
        authorizationRecordRepository.saveAndFlush(recordB);
    }

    @Test
    void distinctClientsRetrieveOnlyOwnAccountsCardsAndOperations() throws Exception {
        mockMvc.perform(get("/api/v1/cardholder/accounts/me")
                        .header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT", ownerA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].balanceCents").value(10000))
                .andExpect(jsonPath("$[0].reservedBalanceCents").value(1000));

        MvcResult cardsA = mockMvc.perform(get("/api/v1/cardholder/cards")
                        .header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT", ownerA)))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode cardNodesA = objectMapper.readTree(cardsA.getResponse().getContentAsString());
        assertThat(cardNodesA).hasSize(1);
        assertThat(cardNodesA.get(0).get("maskedPan").asText()).isEqualTo("400000******0001");
        assertThat(cardNodesA.get(0).get("cardToken").asText()).isEqualTo(cardA.getCardToken());

        MvcResult operationsA = mockMvc.perform(get("/api/v1/cardholder/operations")
                        .header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT", ownerA))
                        .param("page", "0")
                        .param("size", "20"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode operationsNodesA = objectMapper.readTree(operationsA.getResponse().getContentAsString());
        assertThat(operationsNodesA.get("content")).hasSize(1);
        assertThat(operationsNodesA.get("content").get(0).get("maskedPan").asText())
                .isEqualTo("400000******0001");

        mockMvc.perform(get("/api/v1/cardholder/accounts/me")
                        .header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT", ownerB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].balanceCents").value(20000))
                .andExpect(jsonPath("$[0].reservedBalanceCents").value(2000));

        mockMvc.perform(get("/api/v1/cardholder/cards")
                        .header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT", ownerB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].maskedPan").value("400000******0002"));

        mockMvc.perform(get("/api/v1/cardholder/operations")
                        .header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT", ownerB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].maskedPan").value("400000******0002"));
    }

    @Test
    void clientCannotBlockAnotherClientsCard() throws Exception {
        mockMvc.perform(post("/api/issuer/cards/" + cardB.getCardToken() + "/block")
                        .header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT", ownerA)))
                .andExpect(status().isNotFound());

        cardB = cardRepository.findById(cardB.getId()).orElseThrow();
        assertThat(cardB.getStatus()).isEqualTo(CardStatus.ACTIVE);
    }

    @Test
    void clientWithoutAccountGets404() throws Exception {
        UUID noAccountOwner = UUID.randomUUID();

        mockMvc.perform(get("/api/v1/cardholder/accounts/me")
                        .header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT", noAccountOwner)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Compte introuvable"));
    }
}
