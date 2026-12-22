package com.cartati.issuer.cardholder;

import static org.assertj.core.api.Assertions.assertThat;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.authorization.AuthorizationRecord;
import com.cartati.issuer.authorization.AuthorizationRecordRepository;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardRepository;
import com.cartati.issuer.card.CardStatus;
import com.cartati.issuer.card.CardType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest
class PostgresCardholderPaginationTest {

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
    private AccountRepository accountRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private AuthorizationRecordRepository authorizationRecordRepository;

    private UUID ownerA;
    private UUID ownerB;
    private Card ownerACard;

    @BeforeEach
    void setUp() {
        authorizationRecordRepository.deleteAllInBatch();
        cardRepository.deleteAllInBatch();
        accountRepository.deleteAllInBatch();

        ownerA = UUID.randomUUID();
        ownerB = UUID.randomUUID();

        Account accountA = accountRepository.saveAndFlush(new Account(
                "ACC-PG-PAGE-A",
                "Pagination Owner A",
                new BigDecimal("1000.00"),
                BigDecimal.ZERO,
                "MAD",
                AccountStatus.ACTIVE));
        accountA.setOwnerUserId(ownerA);
        accountA = accountRepository.saveAndFlush(accountA);

        Account accountB = accountRepository.saveAndFlush(new Account(
                "ACC-PG-PAGE-B",
                "Pagination Owner B",
                new BigDecimal("1000.00"),
                BigDecimal.ZERO,
                "MAD",
                AccountStatus.ACTIVE));
        accountB.setOwnerUserId(ownerB);
        accountB = accountRepository.saveAndFlush(accountB);

        ownerACard = cardRepository.saveAndFlush(new Card(
                UUID.randomUUID().toString(),
                "400000******1001",
                12,
                2030,
                CardStatus.ACTIVE,
                CardType.DEBIT,
                accountA));
        Card ownerBCard = cardRepository.saveAndFlush(new Card(
                UUID.randomUUID().toString(),
                "400000******2002",
                12,
                2030,
                CardStatus.ACTIVE,
                CardType.DEBIT,
                accountB));

        for (int index = 0; index < 25; index++) {
            Instant timestamp = Instant.parse("2026-12-22T10:00:00Z").plusSeconds(index);
            AuthorizationRecord record = new AuthorizationRecord(
                    UUID.randomUUID(),
                    "pagination-fingerprint-" + index,
                    new BigDecimal("1.00"),
                    "MAD",
                    timestamp,
                    timestamp,
                    ownerACard.getMaskedPan());
            record.completeApproval(String.format("A%05d", index), ownerACard);
            authorizationRecordRepository.saveAndFlush(record);
        }

        AuthorizationRecord otherOwnerRecord = new AuthorizationRecord(
                UUID.randomUUID(),
                "other-owner-fingerprint",
                new BigDecimal("9.00"),
                "MAD",
                Instant.parse("2026-12-22T12:00:00Z"),
                Instant.parse("2026-12-22T12:00:01Z"),
                ownerBCard.getMaskedPan());
        otherOwnerRecord.completeApproval("B00001", ownerBCard);
        authorizationRecordRepository.saveAndFlush(otherOwnerRecord);
    }

    @Test
    void postgresOwnerOperationQueryPaginatesWithoutDuplicatesOrMissingRecords() {
        PageRequest firstPageRequest = PageRequest.of(
                0,
                20,
                Sort.by(Sort.Direction.DESC, "respondedAt"));
        Page<AuthorizationRecord> firstPage =
                authorizationRecordRepository.findOperationsByOwnerUserId(ownerA, firstPageRequest);

        assertThat(firstPage.getContent()).hasSize(20);
        assertThat(firstPage.getTotalElements()).isEqualTo(25);
        assertThat(firstPage.getTotalPages()).isEqualTo(2);
        assertThat(firstPage.isFirst()).isTrue();
        assertThat(firstPage.isLast()).isFalse();

        PageRequest secondPageRequest = PageRequest.of(
                1,
                20,
                Sort.by(Sort.Direction.DESC, "respondedAt"));
        Page<AuthorizationRecord> secondPage =
                authorizationRecordRepository.findOperationsByOwnerUserId(ownerA, secondPageRequest);

        assertThat(secondPage.getContent()).hasSize(5);
        assertThat(secondPage.getTotalElements()).isEqualTo(25);
        assertThat(secondPage.getTotalPages()).isEqualTo(2);
        assertThat(secondPage.isFirst()).isFalse();
        assertThat(secondPage.isLast()).isTrue();

        List<AuthorizationRecord> allRecords = new ArrayList<>(firstPage.getContent());
        allRecords.addAll(secondPage.getContent());
        Set<UUID> transactionIds = new HashSet<>();
        Instant previous = null;
        for (AuthorizationRecord record : allRecords) {
            transactionIds.add(record.getTransactionId());
            if (previous != null) {
                assertThat(record.getRespondedAt()).isBeforeOrEqualTo(previous);
            }
            previous = record.getRespondedAt();
            assertThat(record.getCard().getAccount().getOwnerUserId()).isEqualTo(ownerA);
        }
        assertThat(transactionIds).hasSize(25);

        Page<AuthorizationRecord> ownerBPage =
                authorizationRecordRepository.findOperationsByOwnerUserId(
                        ownerB,
                        PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "respondedAt")));
        assertThat(ownerBPage.getTotalElements()).isEqualTo(1);
        assertThat(ownerBPage.getContent()).hasSize(1);
    }
}
