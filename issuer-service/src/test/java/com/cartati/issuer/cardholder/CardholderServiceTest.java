package com.cartati.issuer.cardholder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.authorization.AuthorizationRecord;
import com.cartati.issuer.authorization.AuthorizationRecordRepository;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardRepository;
import com.cartati.issuer.card.CardStatus;
import com.cartati.issuer.card.CardType;
import com.cartati.issuer.card.PrepaidLevel;
import com.cartati.issuer.card.PrepaidProperties;
import com.cartati.issuer.exception.AccountNotFoundException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mock;
import org.mockito.MockitoAnnotations;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.domain.Pageable;

class CardholderServiceTest {

    @Mock
    private AccountRepository accountRepository;
    @Mock
    private CardRepository cardRepository;
    @Mock
    private AuthorizationRecordRepository authorizationRecordRepository;

    private CardholderService service;

    @BeforeEach
    void setUp() {
        MockitoAnnotations.openMocks(this);
        service = new CardholderService(accountRepository, cardRepository, authorizationRecordRepository,
                new PrepaidProperties(200_000, 2_000_000));
    }

    @Test
    void mapsOwnedAccountBalanceAndReservedBalance() {
        UUID ownerId = UUID.randomUUID();
        Account account = new Account(
                "ACC-1", "Owner", new BigDecimal("125.50"), new BigDecimal("20.00"), "MAD", AccountStatus.ACTIVE);
        account.setOwnerUserId(ownerId);
        when(accountRepository.findAllByOwnerUserId(ownerId)).thenReturn(List.of(account));

        List<CardholderAccountResponse> response = service.accounts(ownerId);

        assertThat(response).hasSize(1);
        assertThat(response.getFirst().accountNumber()).isEqualTo("ACC-1");
        assertThat(response.getFirst().balanceCents()).isEqualTo(12550);
        assertThat(response.getFirst().reservedBalanceCents()).isEqualTo(2000);
        assertThat(response.getFirst().currency()).isEqualTo("MAD");
    }

    @Test
    void throwsAccountNotFoundWhenClientOwnsNoAccount() {
        UUID ownerId = UUID.randomUUID();
        when(accountRepository.findAllByOwnerUserId(ownerId)).thenReturn(List.of());

        assertThatThrownBy(() -> service.accounts(ownerId))
                .isInstanceOf(AccountNotFoundException.class);
    }

    @Test
    void mapsMaskedPanLimitsAndDoesNotReturnPanHash() {
        UUID ownerId = UUID.randomUUID();
        Card card = new Card(
                "opaque-card-token",
                "400000******7890",
                12,
                2030,
                CardStatus.ACTIVE,
                CardType.DEBIT,
                null);
        card.setDailyLimit(new BigDecimal("500.00"));
        card.setMonthlyLimit(new BigDecimal("3000.00"));
        when(cardRepository.findAllByOwnerUserId(ownerId)).thenReturn(List.of(card));

        List<CardholderCardResponse> response = service.cards(ownerId);

        assertThat(response).hasSize(1);
        assertThat(response.getFirst().cardToken()).isEqualTo("opaque-card-token");
        assertThat(response.getFirst().maskedPan()).isEqualTo("400000******7890");
        assertThat(response.getFirst().dailyLimitCents()).isEqualTo(50000);
        assertThat(response.getFirst().monthlyLimitCents()).isEqualTo(300000);
        assertThat(response.getFirst().prepaid()).isNull();
        assertThat(response.getFirst().virtualCard()).isNull();
        assertThat(response.getFirst().inWallet()).isFalse();
    }

    /** CFL-55 : l'application montre ses limites, et la dit expirée dès que l'heure est passée. */
    @Test
    void virtualCardShowsItsLimitsAndExpiresOnTime() {
        UUID ownerId = UUID.randomUUID();
        Instant later = Instant.now().plusSeconds(3600);
        when(cardRepository.findAllByOwnerUserId(ownerId))
                .thenReturn(List.of(virtualCard(later), virtualCard(Instant.now().minusSeconds(1))));

        List<CardholderCardResponse> response = service.cards(ownerId);

        assertThat(response.getFirst().status()).isEqualTo(CardStatus.ACTIVE);
        assertThat(response.getFirst().virtualCard())
                .isEqualTo(new CardholderCardResponse.VirtualCard(later, 50000L, "M-0001"));
        assertThat(response.getLast().status()).isEqualTo(CardStatus.EXPIRED);
    }

    private static Card virtualCard(Instant expiresAt) {
        Card card = new Card("virtual-token", "400000******7890", 12, 2030, CardStatus.ACTIVE, CardType.DEBIT, null);
        card.setVirtualExpiresAt(expiresAt);
        card.setMaxAmount(new BigDecimal("500.00"));
        card.setMerchantRestriction("M-0001");
        return card;
    }

    /** CFL-73 : le porteur voit le solde de sa carte, son plafond et ce que son compte peut y verser. */
    @Test
    void prepaidCardShowsItsOwnBalanceAndCeiling() {
        UUID ownerId = UUID.randomUUID();
        Account account = new Account(
                "ACC-1", "Owner", new BigDecimal("1000.00"), new BigDecimal("100.00"), "MAD", AccountStatus.ACTIVE);
        Card card = new Card(
                "prepaid-token", "400000******7890", 12, 2030, CardStatus.ACTIVE, CardType.PREPAID, account);
        card.tryTopUp(new BigDecimal("300.00"), new BigDecimal("2000.00"));
        card.tryReservePrepaid(new BigDecimal("50.00"));
        when(cardRepository.findAllByOwnerUserId(ownerId)).thenReturn(List.of(card));

        assertThat(service.cards(ownerId).getFirst().prepaid()).isEqualTo(new CardholderCardResponse.Prepaid(
                30_000, 5_000, PrepaidLevel.ANONYMOUS, 200_000, 90_000));

        card.upgradePrepaidLevel();
        assertThat(service.cards(ownerId).getFirst().prepaid().maxBalanceCents()).isEqualTo(2_000_000);
    }

    @Test
    void mapsPersistedOperationHistory() {
        UUID ownerId = UUID.randomUUID();
        AuthorizationRecord record = org.mockito.Mockito.mock(AuthorizationRecord.class);
        UUID transactionId = UUID.randomUUID();
        when(record.getTransactionId()).thenReturn(transactionId);
        when(record.currentStatus()).thenReturn("CAPTUREE");
        when(record.getDeclineCode()).thenReturn(null);
        when(record.getAuthorizationCode()).thenReturn("A1B2C3");
        when(record.getAmount()).thenReturn(new BigDecimal("125.50"));
        when(record.getCurrency()).thenReturn("MAD");
        when(record.getMaskedPan()).thenReturn("400000******7890");
        when(record.getRequestedAt()).thenReturn(Instant.parse("2026-12-22T16:00:00Z"));
        when(record.getRespondedAt()).thenReturn(Instant.parse("2026-12-22T16:00:01Z"));
        when(record.capturedAmountCents()).thenReturn(12550L);
        when(record.refundedAmountCents()).thenReturn(0L);

        PageRequest pageable = PageRequest.of(0, 20, Sort.by(Sort.Direction.DESC, "respondedAt"));
        when(authorizationRecordRepository.findOperationsByOwnerUserId(ownerId, pageable))
                .thenReturn(new PageImpl<>(List.of(record), pageable, 1));

        CardholderOperationPageResponse response = service.operations(ownerId, pageable);

        assertThat(response.content()).hasSize(1);
        assertThat(response.content().getFirst().transactionId()).isEqualTo(transactionId);
        assertThat(response.content().getFirst().status()).isEqualTo("CAPTUREE");
        assertThat(response.content().getFirst().amountCents()).isEqualTo(12550);
        assertThat(response.content().getFirst().capturedAmountCents()).isEqualTo(12550);
    }

    @Test
    void normalizesNegativePageAndInvalidSizeForOwnerOperations() {
        UUID ownerId = UUID.randomUUID();
        PageRequest expectedDefault = PageRequest.of(
                0,
                20,
                Sort.by(Sort.Direction.DESC, "respondedAt"));
        when(authorizationRecordRepository.findOperationsByOwnerUserId(ownerId, expectedDefault))
                .thenReturn(new PageImpl<>(List.of(), expectedDefault, 0));

        Pageable invalid = org.mockito.Mockito.mock(Pageable.class);
        when(invalid.getPageNumber()).thenReturn(-3);
        when(invalid.getPageSize()).thenReturn(0);
        when(invalid.getSort()).thenReturn(Sort.by(Sort.Direction.DESC, "respondedAt"));

        CardholderOperationPageResponse response = service.operations(
                ownerId,
                invalid);

        assertThat(response.number()).isZero();
        assertThat(response.size()).isEqualTo(20);
    }

    @Test
    void capsOwnerOperationsPageSizeAt100() {
        UUID ownerId = UUID.randomUUID();
        PageRequest expected = PageRequest.of(
                2,
                100,
                Sort.by(Sort.Direction.DESC, "respondedAt"));
        when(authorizationRecordRepository.findOperationsByOwnerUserId(ownerId, expected))
                .thenReturn(new PageImpl<>(List.of(), expected, 0));

        CardholderOperationPageResponse response = service.operations(
                ownerId,
                PageRequest.of(2, 500, Sort.by(Sort.Direction.DESC, "respondedAt")));

        assertThat(response.number()).isEqualTo(2);
        assertThat(response.size()).isEqualTo(100);
    }
}
