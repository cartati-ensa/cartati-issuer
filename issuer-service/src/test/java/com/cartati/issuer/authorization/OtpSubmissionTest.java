package com.cartati.issuer.authorization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import com.cartati.issuer.card.CardIssuanceService;
import com.cartati.issuer.card.IssueCardRequest;
import com.cartati.issuer.card.IssuedCardResponse;
import com.cartati.issuer.card.PrepaidTopUpService;
import com.cartati.issuer.card.PrepaidTopUpRequest;
import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardHasher;
import com.cartati.issuer.card.CardRepository;
import com.cartati.issuer.card.CardStatus;
import com.cartati.issuer.card.CardType;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/** CFL-48 : cycle de vie de la soumission OTP (horloge pilotée, base H2). */
@SpringBootTest
@Import(OtpSubmissionTest.FixedClockConfig.class)
class OtpSubmissionTest {

    private static final String PAN = "4000001234567890";
    private static final UUID OWNER = UUID.fromString("aaaaaaaa-aaaa-aaaa-aaaa-aaaaaaaaaaaa");

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(Instant.parse("2026-12-18T10:00:00Z"));
        }
    }

    @Autowired private AuthorizationService authorizationService;
    @Autowired private AuthorizationRecordRepository recordRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private CardRepository cardRepository;
    @Autowired private CardHasher cardHasher;
    @Autowired private OtpService otpService;
    @Autowired private OtpExpirationSweeper sweeper;
    @Autowired private MutableClock clock;
    @Autowired
    private CardIssuanceService issuanceService;

    @Autowired
    private PrepaidTopUpService topUpService;

    private String prepaidToken;

    private Account account;
    private Card card;

    @BeforeEach
    void setUp() {
        recordRepository.deleteAllInBatch();
        cardRepository.deleteAllInBatch();
        accountRepository.deleteAllInBatch();
        clock.setInstant(Instant.parse("2026-12-18T10:00:00Z"));

        account = new Account("ACC-OTP", "OTP Test", new BigDecimal("100.00"), BigDecimal.ZERO, "MAD",
                AccountStatus.ACTIVE);
        account.setOwnerUserId(OWNER);
        account = accountRepository.saveAndFlush(account);

        YearMonth expiry = YearMonth.now(ZoneOffset.UTC).plusYears(2);
        card = new Card(UUID.randomUUID().toString(), "400000******7890", expiry.getMonthValue(), expiry.getYear(),
                CardStatus.ACTIVE, CardType.DEBIT, account);
        card.setPanHash(cardHasher.hashPan(PAN));
        card = cardRepository.saveAndFlush(card);
    }

    private UUID startOtpPending() {
        UUID transactionId = UUID.randomUUID();
        AuthorizationResponse response = authorizationService.authorize(ecommerce(transactionId));
        assertThat(response.status()).isEqualTo("EN_ATTENTE");
        assertThat(response.otpRequired()).isTrue();
        assertThat(response.otpExpiresAt()).isNotNull();
        assertThat(response.authorizationCode()).isNull();
        assertThat(reserved()).isEqualByComparingTo("70.00");
        return transactionId;
    }

    private String currentOtp(UUID transactionId) {
        AuthorizationRecord record = recordRepository.findByTransactionId(transactionId).orElseThrow();
        return otpService.reveal(record.getOtpSecret(), transactionId);
    }

    private static String wrong(String otp) {
        return otp.equals("000000") ? "111111" : "000000";
    }

    private BigDecimal reserved() {
        return accountRepository.findById(account.getId()).orElseThrow().getReservedBalance();
    }

    private AuthorizationRequest ecommerce(UUID transactionId) {
        String cvv = cardHasher.deriveCvv(PAN, card.getExpiryMonth(), card.getExpiryYear());
        return new AuthorizationRequest(transactionId, PAN, card.getExpiryMonth(), card.getExpiryYear(), cvv,
                7_000L, "MAD", AuthorizationChannel.ECOMMERCE, "M-OTP", "MA", clock.instant());
    }

    @Test
    void validOtpConfirmsAuthorizationAndKeepsReservation() {
        UUID transactionId = startOtpPending();
        AuthorizationResponse response = authorizationService.submitOtp(transactionId, currentOtp(transactionId));

        assertThat(response.status()).isEqualTo("AUTORISEE");
        assertThat(response.authorizationCode()).matches("[A-Z0-9]{6}");
        assertThat(response.otpRequired()).isFalse();
        assertThat(response.otpExpiresAt()).isNull();
        assertThat(reserved()).isEqualByComparingTo("70.00");
        assertThat(recordRepository.findByTransactionId(transactionId).orElseThrow().getOtpSecret()).isNull();
    }

    @Test
    void generatedOtpIsSixDigits() {
        UUID transactionId = startOtpPending();
        assertThat(currentOtp(transactionId)).matches("[0-9]{6}");
    }

    @Test
    void firstTwoWrongAttemptsStayPendingThenThirdRefuses() {
        UUID transactionId = startOtpPending();
        String bad = wrong(currentOtp(transactionId));

        AuthorizationResponse first = authorizationService.submitOtp(transactionId, bad);
        assertThat(first.status()).isEqualTo("EN_ATTENTE");
        assertThat(first.declineCode()).isNull();
        assertThat(first.message()).contains("2");
        assertThat(reserved()).isEqualByComparingTo("70.00");

        AuthorizationResponse second = authorizationService.submitOtp(transactionId, bad);
        assertThat(second.status()).isEqualTo("EN_ATTENTE");
        assertThat(second.message()).contains("1");
        assertThat(reserved()).isEqualByComparingTo("70.00");

        AuthorizationResponse third = authorizationService.submitOtp(transactionId, bad);
        assertThat(third.status()).isEqualTo("REFUSEE");
        assertThat(third.declineCode()).isEqualTo("OTP_INVALIDE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }

    @Test
    void successAfterWrongAttemptClearsAttemptMessage() {
        UUID transactionId = startOtpPending();
        String otp = currentOtp(transactionId);
        authorizationService.submitOtp(transactionId, wrong(otp)); // essai incorrect -> message « essais restants »

        AuthorizationResponse confirmed = authorizationService.submitOtp(transactionId, otp);
        assertThat(confirmed.status()).isEqualTo("AUTORISEE");
        assertThat(confirmed.message()).isNull(); // la réponse finale ne reporte pas le message d'échec
    }

    @Test
    void expiredOtpIsRefusedAndReservationReleased() {
        UUID transactionId = startOtpPending();
        String otp = currentOtp(transactionId);
        clock.advance(Duration.ofMinutes(5).plusSeconds(1));

        AuthorizationResponse response = authorizationService.submitOtp(transactionId, otp);
        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("OTP_INVALIDE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }

    @Test
    void otpIsExpiredExactlyAtExpiryInstant() {
        UUID transactionId = startOtpPending();
        String otp = currentOtp(transactionId);
        Instant expiresAt = recordRepository.findByTransactionId(transactionId).orElseThrow().getOtpExpiresAt();
        clock.setInstant(expiresAt); // now == expiresAt => expiré

        AuthorizationResponse response = authorizationService.submitOtp(transactionId, otp);
        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("OTP_INVALIDE");
    }

    @Test
    void repeatedSubmissionAfterSuccessReplaysFinalDecisionWithoutNewEffect() {
        UUID transactionId = startOtpPending();
        String otp = currentOtp(transactionId);
        AuthorizationResponse confirmed = authorizationService.submitOtp(transactionId, otp);

        AuthorizationResponse replay = authorizationService.submitOtp(transactionId, "999999");
        assertThat(replay.status()).isEqualTo("AUTORISEE");
        assertThat(replay.authorizationCode()).isEqualTo(confirmed.authorizationCode());
        assertThat(reserved()).isEqualByComparingTo("70.00");
    }

    @Test
    void submissionForUnknownTransactionIsNotFound() {
        assertThatThrownBy(() -> authorizationService.submitOtp(UUID.randomUUID(), "123456"))
                .isInstanceOf(TransactionNotFoundException.class);
    }

    @Test
    void submissionForNonOtpTransactionIsInvalidState() {
        UUID transactionId = UUID.randomUUID();
        authorizationService.authorize(new AuthorizationRequest(transactionId, PAN, card.getExpiryMonth(),
                card.getExpiryYear(), null, 7_000L, "MAD", AuthorizationChannel.POS, "M-OTP", "MA", clock.instant()));

        assertThatThrownBy(() -> authorizationService.submitOtp(transactionId, "123456"))
                .isInstanceOf(InvalidTransactionStateException.class);
    }

    @Test
    void cardBlockedDuringWaitIsRefusedWithCardBlockedOnCorrectOtp() {
        UUID transactionId = startOtpPending();
        String otp = currentOtp(transactionId);
        card.setStatus(CardStatus.BLOCKED);
        cardRepository.saveAndFlush(card);

        AuthorizationResponse response = authorizationService.submitOtp(transactionId, otp);
        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("CARTE_BLOQUEE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }

    @Test
    void ownerCanRevealOtpButOthersCannot() {
        UUID transactionId = startOtpPending();

        CardholderOtpResponse view = authorizationService.revealOtpForOwner(transactionId, OWNER);
        assertThat(view.otp()).matches("[0-9]{6}");
        assertThat(view.otpExpiresAt()).isNotNull();

        assertThatThrownBy(() -> authorizationService.revealOtpForOwner(transactionId, UUID.randomUUID()))
                .isInstanceOf(TransactionNotFoundException.class);
    }

    @Test
    void ownerSeesPendingOtpsWithoutReference_othersSeeNothing_expiredDisappear() {
        UUID transactionId = startOtpPending();

        java.util.List<CardholderPendingOtpResponse> pending = authorizationService.pendingOtpsForOwner(OWNER);
        assertThat(pending).hasSize(1);
        CardholderPendingOtpResponse item = pending.get(0);
        assertThat(item.transactionId()).isEqualTo(transactionId);
        assertThat(item.amountCents()).isEqualTo(7_000L);
        assertThat(item.currency()).isEqualTo("MAD");
        assertThat(item.maskedPan()).isEqualTo("400000******7890");
        assertThat(item.otp()).isEqualTo(currentOtp(transactionId));

        assertThat(authorizationService.pendingOtpsForOwner(UUID.randomUUID())).isEmpty();

        clock.advance(Duration.ofMinutes(6));
        assertThat(authorizationService.pendingOtpsForOwner(OWNER)).isEmpty();
    }

    @Test
    void sweeperReleasesAbandonedOtpOnceWithoutDoubleRelease() {
        UUID transactionId = startOtpPending();
        clock.advance(Duration.ofMinutes(6));

        sweeper.releaseExpiredOtp();
        assertThat(recordRepository.findByTransactionId(transactionId).orElseThrow().getOutcome())
                .isEqualTo(AuthorizationOutcome.REFUSED);
        assertThat(reserved()).isEqualByComparingTo("0.00");

        // nouvelle soumission après expiration : rejeu de la décision finale, pas de double libération
        AuthorizationResponse replay = authorizationService.submitOtp(transactionId, "123456");
        assertThat(replay.status()).isEqualTo("REFUSEE");
        assertThat(replay.declineCode()).isEqualTo("OTP_INVALIDE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }

    @Test
    void pendingOtpAmountCountsTowardCardLimit() {
        card.setDailyLimit(new BigDecimal("100.00"));
        cardRepository.saveAndFlush(card);
        startOtpPending(); // réserve 70.00 en attente

        // un second paiement de 40.00 dépasserait le plafond journalier de 100.00 (70 déjà en attente)
        String cvv = cardHasher.deriveCvv(PAN, card.getExpiryMonth(), card.getExpiryYear());
        AuthorizationRequest second = new AuthorizationRequest(UUID.randomUUID(), PAN, card.getExpiryMonth(),
                card.getExpiryYear(), cvv, 4_000L, "MAD", AuthorizationChannel.ECOMMERCE, "M-OTP", "MA",
                clock.instant());
        AuthorizationResponse response = authorizationService.authorize(second);
        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("PLAFOND_DEPASSE");
    }

    @Test
    void getStateFinalizesExpiredPendingAndReleasesFundsWithoutConsumingAttempt() {
        UUID transactionId = startOtpPending();
        clock.advance(Duration.ofMinutes(6));

        AuthorizationResponse state = authorizationService.getState(transactionId);
        assertThat(state.status()).isEqualTo("REFUSEE");
        assertThat(state.declineCode()).isEqualTo("OTP_INVALIDE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
        assertThat(recordRepository.findByTransactionId(transactionId).orElseThrow().getOtpAttempts()).isZero();
    }

    @Test
    void getStateReturnsPendingWhenNotExpired() {
        UUID transactionId = startOtpPending();
        AuthorizationResponse state = authorizationService.getState(transactionId);
        assertThat(state.status()).isEqualTo("EN_ATTENTE");
        assertThat(state.otpRequired()).isTrue();
        assertThat(state.otpExpiresAt()).isNotNull();
    }
    private UUID startPrepaidOtp() {

        IssuedCardResponse issued =
                issuanceService.issueCard(
                        new IssueCardRequest(
                                account.getAccountNumber(),
                                CardType.PREPAID,
                                50_000L,
                                300_000L));

        prepaidToken = issued.cardToken();

        // Recharge de 80 MAD
        topUpService.topUp(
                prepaidToken,
                OWNER,
                new PrepaidTopUpRequest(
                        UUID.randomUUID(), 8_000L));

        UUID transactionId = UUID.randomUUID();

        // Paiement en ligne de 50 MAD
        AuthorizationRequest request =
                new AuthorizationRequest(
                        transactionId,
                        issued.pan(),
                        issued.expiryMonth(),
                        issued.expiryYear(),
                        issued.cvv(),
                        5_000L,
                        "MAD",
                        AuthorizationChannel.ECOMMERCE,
                        "M-OTP",
                        "MA",
                        clock.instant());

        AuthorizationResponse response =
                authorizationService.authorize(request);

        assertThat(response.status())
                .isEqualTo("EN_ATTENTE");

        assertThat(response.otpRequired()).isTrue();

        assertThat(reloadPrepaid().getPrepaidReservedBalance())
                .isEqualByComparingTo("50.00");

        assertThat(reserved()).isZero();

        return transactionId;
    }

    private Card reloadPrepaid() {

        return cardRepository.findByCardToken(prepaidToken)
                .orElseThrow();
    }
    @Test
    void prepaidValidOtpShouldKeepReservation() {

        UUID transactionId = startPrepaidOtp();

        AuthorizationResponse response =
                authorizationService.submitOtp(
                        transactionId,
                        currentOtp(transactionId));

        assertThat(response.status())
                .isEqualTo("AUTORISEE");

        Card saved = reloadPrepaid();

        assertThat(saved.getPrepaidBalance())
                .isEqualByComparingTo("80.00");

        assertThat(saved.getPrepaidReservedBalance())
                .isEqualByComparingTo("50.00");

        assertThat(saved.getAvailablePrepaidBalance())
                .isEqualByComparingTo("30.00");

        assertThat(reserved()).isZero();
    }
    @Test
    void prepaidWrongOtpShouldReleaseReservation() {

        UUID transactionId = startPrepaidOtp();

        String badOtp = wrong(currentOtp(transactionId));

        authorizationService.submitOtp(transactionId, badOtp);
        authorizationService.submitOtp(transactionId, badOtp);

        AuthorizationResponse response =
                authorizationService.submitOtp(
                        transactionId, badOtp);

        assertThat(response.status())
                .isEqualTo("REFUSEE");

        assertThat(response.declineCode())
                .isEqualTo("OTP_INVALIDE");

        Card saved = reloadPrepaid();

        assertThat(saved.getPrepaidReservedBalance()).isZero();

        assertThat(saved.getAvailablePrepaidBalance())
                .isEqualByComparingTo("80.00");

        assertThat(reserved()).isZero();
    }
    @Test
    void prepaidExpiredOtpShouldReleaseReservation() {

        UUID transactionId = startPrepaidOtp();

        clock.advance(Duration.ofMinutes(6));

        authorizationService.expireDueOtp(transactionId);

        Card saved = reloadPrepaid();

        assertThat(saved.getPrepaidReservedBalance()).isZero();

        assertThat(saved.getAvailablePrepaidBalance())
                .isEqualByComparingTo("80.00");

        assertThat(reserved()).isZero();

        assertThat(authorizationService
                .getState(transactionId).status())
                .isEqualTo("REFUSEE");
    }
    @Test
    void prepaidTopUpDuringOtpShouldBePreserved() {

        UUID transactionId = startPrepaidOtp();

        // Recharge supplémentaire de 10 MAD
        topUpService.topUp(
                prepaidToken,
                OWNER,
                new PrepaidTopUpRequest(
                        UUID.randomUUID(), 1_000L));

        clock.advance(Duration.ofMinutes(6));

        authorizationService.expireDueOtp(transactionId);

        Card saved = reloadPrepaid();

        assertThat(saved.getPrepaidBalance())
                .isEqualByComparingTo("90.00");

        assertThat(saved.getPrepaidReservedBalance()).isZero();

        assertThat(saved.getAvailablePrepaidBalance())
                .isEqualByComparingTo("90.00");

        Account reloaded = accountRepository
                .findById(account.getId())
                .orElseThrow();

        assertThat(reloaded.getBalance())
                .isEqualByComparingTo("10.00");

        assertThat(reloaded.getReservedBalance()).isZero();
    }
}
