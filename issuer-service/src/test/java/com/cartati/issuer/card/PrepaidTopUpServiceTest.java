package com.cartati.issuer.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.authorization.IdempotencyConflictException;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:cfl52_topup;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "cartati.issuer.prepaid.anonymous-max-balance-cents=200000",
        "cartati.issuer.prepaid.verified-max-balance-cents=2000000"
})
class PrepaidTopUpServiceTest {

    @Autowired
    private PrepaidTopUpService service;

    @Autowired
    private CardIssuanceService issuanceService;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private PrepaidTopUpRepository topUpRepository;

    private UUID ownerId;
    private Account account;
    private String cardToken;

    @BeforeEach
    void setUp() {

        ownerId = UUID.randomUUID();

        account = new Account(
                "ACC-" + UUID.randomUUID(),
                "Test Holder",
                new BigDecimal("3000.00"),
                BigDecimal.ZERO,
                "MAD",
                AccountStatus.ACTIVE);

        account.setOwnerUserId(ownerId);

        account = accountRepository.saveAndFlush(account);

        IssuedCardResponse issued = issuanceService.issueCard(
                new IssueCardRequest(
                        account.getAccountNumber(),
                        CardType.PREPAID,
                        100_000L,
                        500_000L));

        cardToken = issued.cardToken();
    }

    private Account reloadAccount() {
        return accountRepository.findById(account.getId())
                .orElseThrow();
    }

    private Card reloadCard() {
        return cardRepository.findByCardToken(cardToken)
                .orElseThrow();
    }

    private void assertBalancesUnchanged() {

        assertThat(reloadAccount().getBalance())
                .isEqualByComparingTo("3000.00");

        assertThat(reloadCard().getPrepaidBalance())
                .isZero();
    }

    @Test
    void shouldTopUpSuccessfully() {

        UUID transactionId = UUID.randomUUID();

        PrepaidTopUpRequest request =
                new PrepaidTopUpRequest(transactionId, 30_000L);

        PrepaidTopUpResponse response =
                service.topUp(cardToken, ownerId, request);

        assertThat(response.transactionId())
                .isEqualTo(transactionId);

        assertThat(response.amountCents()).isEqualTo(30_000L);
        assertThat(response.balanceCents()).isEqualTo(30_000L);
        assertThat(response.availableBalanceCents())
                .isEqualTo(30_000L);

        assertThat(reloadAccount().getBalance())
                .isEqualByComparingTo("2700.00");

        assertThat(reloadCard().getPrepaidBalance())
                .isEqualByComparingTo("300.00");

        assertThat(topUpRepository.findByTransactionId(transactionId))
                .isPresent();
    }

    @Test
    void shouldAcceptExactAnonymousLimit() {

        PrepaidTopUpRequest request =
                new PrepaidTopUpRequest(
                        UUID.randomUUID(), 200_000L);

        service.topUp(cardToken, ownerId, request);

        assertThat(reloadCard().getPrepaidBalance())
                .isEqualByComparingTo("2000.00");

        assertThat(reloadAccount().getBalance())
                .isEqualByComparingTo("1000.00");
    }

    @Test
    void shouldRejectExceededLimit() {

        UUID transactionId = UUID.randomUUID();

        PrepaidTopUpRequest request =
                new PrepaidTopUpRequest(transactionId, 200_001L);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.topUp(cardToken, ownerId, request));

        assertThat(exception.getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        assertBalancesUnchanged();

        assertThat(topUpRepository.findByTransactionId(transactionId))
                .isEmpty();
    }

    @Test
    void shouldRejectInsufficientAvailableBalance() {

        Account current = reloadAccount();

        current.setReservedBalance(
                new BigDecimal("2800.00"));

        accountRepository.saveAndFlush(current);

        PrepaidTopUpRequest request =
                new PrepaidTopUpRequest(
                        UUID.randomUUID(), 30_000L);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.topUp(cardToken, ownerId, request));

        assertThat(exception.getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        assertBalancesUnchanged();

        assertThat(reloadAccount().getReservedBalance())
                .isEqualByComparingTo("2800.00");
    }

    @Test
    void shouldRejectAnotherOwner() {

        PrepaidTopUpRequest request =
                new PrepaidTopUpRequest(
                        UUID.randomUUID(), 10_000L);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.topUp(
                        cardToken, UUID.randomUUID(), request));

        assertThat(exception.getStatusCode())
                .isEqualTo(HttpStatus.NOT_FOUND);

        assertBalancesUnchanged();
    }

    @Test
    void shouldRejectBlockedCard() {

        Card card = reloadCard();

        card.blockForLoss();

        cardRepository.saveAndFlush(card);

        PrepaidTopUpRequest request =
                new PrepaidTopUpRequest(
                        UUID.randomUUID(), 10_000L);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.topUp(cardToken, ownerId, request));

        assertThat(exception.getStatusCode())
                .isEqualTo(HttpStatus.CONFLICT);

        assertBalancesUnchanged();
    }

    @Test
    void shouldNotDebitTwiceForSameTransactionId() {

        PrepaidTopUpRequest request =
                new PrepaidTopUpRequest(
                        UUID.randomUUID(), 30_000L);

        PrepaidTopUpResponse first =
                service.topUp(cardToken, ownerId, request);

        PrepaidTopUpResponse second =
                service.topUp(cardToken, ownerId, request);

        assertThat(second).isEqualTo(first);

        assertThat(reloadAccount().getBalance())
                .isEqualByComparingTo("2700.00");

        assertThat(reloadCard().getPrepaidBalance())
                .isEqualByComparingTo("300.00");
    }

    @Test
    void shouldRejectSameTransactionIdWithDifferentAmount() {

        UUID transactionId = UUID.randomUUID();

        service.topUp(
                cardToken,
                ownerId,
                new PrepaidTopUpRequest(transactionId, 30_000L));

        assertThrows(
                IdempotencyConflictException.class,
                () -> service.topUp(
                        cardToken,
                        ownerId,
                        new PrepaidTopUpRequest(
                                transactionId, 50_000L)));

        assertThat(reloadAccount().getBalance())
                .isEqualByComparingTo("2700.00");

        assertThat(reloadCard().getPrepaidBalance())
                .isEqualByComparingTo("300.00");
    }

    @Test
    void shouldRejectNegativeAmount() {

        PrepaidTopUpRequest request =
                new PrepaidTopUpRequest(
                        UUID.randomUUID(), -100L);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class,
                () -> service.topUp(cardToken, ownerId, request));

        assertThat(exception.getStatusCode())
                .isEqualTo(HttpStatus.BAD_REQUEST);

        assertBalancesUnchanged();
    }
}