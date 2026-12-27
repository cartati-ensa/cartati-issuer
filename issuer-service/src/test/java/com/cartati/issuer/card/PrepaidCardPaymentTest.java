package com.cartati.issuer.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountStatus;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class PrepaidCardPaymentTest {

    private Card card;
    private Account account;

    @BeforeEach
    void setUp() {

        account = new Account(
                "ACC-TEST-001",
                "Test Holder",
                new BigDecimal("1000.00"),
                BigDecimal.ZERO,
                "MAD",
                AccountStatus.ACTIVE);

        card = new Card(
                UUID.randomUUID().toString(),
                "400000******1234",
                12,
                2099,
                CardStatus.ACTIVE,
                CardType.PREPAID,
                account);

        // Solde initial de la carte : 500 MAD
        assertThat(card.tryTopUp(
                new BigDecimal("500.00"),
                new BigDecimal("2000.00"))).isTrue();
    }

    private void assertBalances(
            String balance,
            String reserved,
            String available) {

        assertThat(card.getPrepaidBalance())
                .isEqualByComparingTo(balance);

        assertThat(card.getPrepaidReservedBalance())
                .isEqualByComparingTo(reserved);

        assertThat(card.getAvailablePrepaidBalance())
                .isEqualByComparingTo(available);

        // Le compte bancaire reste inchangé
        assertThat(account.getBalance())
                .isEqualByComparingTo("1000.00");

        assertThat(account.getReservedBalance()).isZero();
    }

    @Test
    void shouldReserveFundsSuccessfully() {

        boolean result = card.tryReservePrepaid(
                new BigDecimal("200.00"));

        assertThat(result).isTrue();

        assertBalances("500.00", "200.00", "300.00");
    }

    @Test
    void shouldRejectInsufficientBalance() {

        boolean result = card.tryReservePrepaid(
                new BigDecimal("600.00"));

        assertThat(result).isFalse();

        assertBalances("500.00", "0.00", "500.00");
    }

    @Test
    void shouldAllowExactAvailableBalance() {

        boolean result = card.tryReservePrepaid(
                new BigDecimal("500.00"));

        assertThat(result).isTrue();

        assertBalances("500.00", "500.00", "0.00");
    }

    @Test
    void shouldPreventDoubleReservationBeyondBalance() {

        assertThat(card.tryReservePrepaid(
                new BigDecimal("300.00"))).isTrue();

        assertThat(card.tryReservePrepaid(
                new BigDecimal("250.00"))).isFalse();

        assertBalances("500.00", "300.00", "200.00");
    }

    @Test
    void shouldReleaseReservationAfterReversal() {

        card.tryReservePrepaid(new BigDecimal("200.00"));

        card.releasePrepaidReservation(
                new BigDecimal("200.00"));

        assertBalances("500.00", "0.00", "500.00");
    }

    @Test
    void shouldCaptureFullAmount() {

        card.tryReservePrepaid(new BigDecimal("200.00"));

        card.capturePrepaid(
                new BigDecimal("200.00"),
                new BigDecimal("200.00"));

        assertBalances("300.00", "0.00", "300.00");
    }

    @Test
    void shouldCapturePartialAmount() {

        card.tryReservePrepaid(new BigDecimal("200.00"));

        card.capturePrepaid(
                new BigDecimal("200.00"),
                new BigDecimal("150.00"));

        assertBalances("350.00", "0.00", "350.00");
    }

    @Test
    void shouldRejectCaptureAboveAuthorization() {

        card.tryReservePrepaid(new BigDecimal("200.00"));

        assertThrows(IllegalArgumentException.class,
                () -> card.capturePrepaid(
                        new BigDecimal("200.00"),
                        new BigDecimal("250.00")));

        assertBalances("500.00", "200.00", "300.00");
    }

    @Test
    void shouldRejectReleaseAboveReservation() {

        card.tryReservePrepaid(new BigDecimal("100.00"));

        assertThrows(IllegalStateException.class,
                () -> card.releasePrepaidReservation(
                        new BigDecimal("200.00")));

        assertBalances("500.00", "100.00", "400.00");
    }

    @Test
    void shouldRejectNegativeAmount() {

        assertThrows(IllegalArgumentException.class,
                () -> card.tryReservePrepaid(
                        new BigDecimal("-100.00")));

        assertBalances("500.00", "0.00", "500.00");
    }

    @Test
    void shouldRejectBlockedCard() {

        card.blockForLoss();

        assertThrows(IllegalStateException.class,
                () -> card.tryReservePrepaid(
                        new BigDecimal("100.00")));

        assertBalances("500.00", "0.00", "500.00");
    }

    @Test
    void shouldPreserveOtherReservationsDuringCapture() {

        card.tryReservePrepaid(new BigDecimal("200.00"));
        card.tryReservePrepaid(new BigDecimal("100.00"));

        card.capturePrepaid(
                new BigDecimal("200.00"),
                new BigDecimal("150.00"));

        assertBalances("350.00", "100.00", "250.00");
    }
}