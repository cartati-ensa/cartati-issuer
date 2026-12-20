package com.cartati.issuer.settlement;

import static org.assertj.core.api.Assertions.assertThat;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.authorization.AuthorizationChannel;
import com.cartati.issuer.authorization.AuthorizationRequest;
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
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * CFL-50 : démarrage complet sur une base PostgreSQL vierge dans l'ordre réel de production —
 * Flyway (migrations, sans effet sur les tables absentes) PUIS Hibernate {@code ddl-auto=update}
 * (création du schéma d'après les entités). Prouve que le schéma est bien présent et qu'une vraie
 * capture puis un vrai remboursement sont persistés. Nécessite Docker ; ignoré sans Docker.
 */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
class PostgresSettlementBootstrapTest {

    private static final String PAN = "4000001234567890";

    @Container
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16");

    @DynamicPropertySource
    static void configurePostgres(DynamicPropertyRegistry properties) {
        properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        properties.add("spring.datasource.username", POSTGRES::getUsername);
        properties.add("spring.datasource.password", POSTGRES::getPassword);
        // Ordre de production : Flyway activé AVANT Hibernate ddl-auto=update.
        properties.add("spring.flyway.enabled", () -> "true");
        properties.add("spring.flyway.baseline-on-migrate", () -> "true");
        properties.add("spring.flyway.baseline-version", () -> "0");
        properties.add("spring.jpa.hibernate.ddl-auto", () -> "update");
    }

    @Autowired
    private AuthorizationService authorizationService;

    @Autowired
    private SettlementService settlementService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private CardHasher cardHasher;

    @Test
    void capturesAndRefundsPersistOnFreshlyBootstrappedSchema() {
        Account account = accountRepository.saveAndFlush(new Account(
                "ACC-PG-BOOT",
                "PostgreSQL Bootstrap Test",
                new BigDecimal("1000.00"),
                new BigDecimal("100.00"),
                "MAD",
                AccountStatus.ACTIVE));
        YearMonth expiry = YearMonth.now(ZoneOffset.UTC).plusYears(2);
        Card card = new Card(
                UUID.randomUUID().toString(),
                "400000******7890",
                expiry.getMonthValue(),
                expiry.getYear(),
                CardStatus.ACTIVE,
                CardType.DEBIT,
                account);
        card.setPanHash(cardHasher.hashPan(PAN));
        card = cardRepository.saveAndFlush(card);

        UUID transactionId = UUID.randomUUID();
        authorizationService.authorize(new AuthorizationRequest(
                transactionId, PAN, card.getExpiryMonth(), card.getExpiryYear(), null,
                10_000L, "MAD", AuthorizationChannel.POS, "M-PG-BOOT", "MA", Instant.now()));

        OperationResponse capture = settlementService.capture(new CaptureRequest(transactionId, 8_000L));
        assertThat(capture.transactionStatus()).isEqualTo("CAPTUREE");
        assertThat(capture.capturedAmountCents()).isEqualTo(8_000L);

        OperationResponse refund = settlementService.refund(
                new RefundRequest(UUID.randomUUID(), transactionId, 8_000L, "test"));
        assertThat(refund.transactionStatus()).isEqualTo("REMBOURSEE");
        assertThat(refund.refundedAmountCents()).isEqualTo(8_000L);

        Account reloaded = accountRepository.findById(account.getId()).orElseThrow();
        assertThat(reloaded.getBalance()).isEqualByComparingTo("1000.00");
        assertThat(reloaded.getReservedBalance()).isEqualByComparingTo("100.00");
    }
}
