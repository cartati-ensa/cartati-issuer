package com.cartati.issuer.authorization;

import static org.assertj.core.api.Assertions.assertThat;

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
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

/**
 * CFL-53 : autorisation sur carte virtuelle (horloge pilotée, base H2). Couvre l'expiration (borne
 * exacte, sans réservation), la restriction commerçant, l'enveloppe cumulée, le rejeu, et l'expiration
 * pendant l'attente OTP sur les trois chemins (soumission, lecture d'état, balayage) avec la règle de
 * priorité « première échéance dépassée » (égalité -> CARTE_EXPIREE).
 */
@SpringBootTest
@Import(VirtualCardAuthorizationTest.FixedClockConfig.class)
class VirtualCardAuthorizationTest {

    private static final String PAN = "4000001234567890";
    private static final Instant T0 = Instant.parse("2026-12-18T10:00:00Z");

    @TestConfiguration
    static class FixedClockConfig {
        @Bean
        @Primary
        MutableClock testClock() {
            return new MutableClock(T0);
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

    private Account account;
    private Card card;

    @BeforeEach
    void setUp() {
        recordRepository.deleteAllInBatch();
        cardRepository.deleteAllInBatch();
        accountRepository.deleteAllInBatch();
        clock.setInstant(T0);

        account = new Account("ACC-VC", "VC Test", new BigDecimal("1000.00"), BigDecimal.ZERO, "MAD",
                AccountStatus.ACTIVE);
        account.setOwnerUserId(UUID.randomUUID());
        account = accountRepository.saveAndFlush(account);

        YearMonth expiry = YearMonth.now(ZoneOffset.UTC).plusYears(2);
        card = new Card(UUID.randomUUID().toString(), "400000******7890", expiry.getMonthValue(), expiry.getYear(),
                CardStatus.ACTIVE, CardType.DEBIT, account);
        card.setPanHash(cardHasher.hashPan(PAN));
        // Carte virtuelle : expiration lointaine par défaut (2 h), ajustée par test ; pas de plafond par défaut.
        card.setVirtualExpiresAt(T0.plus(Duration.ofHours(2)));
        card = cardRepository.saveAndFlush(card);
    }

    // ---- outils ----

    private BigDecimal reserved() {
        return accountRepository.findById(account.getId()).orElseThrow().getReservedBalance();
    }

    private void saveCard() {
        card = cardRepository.saveAndFlush(card);
    }

    private AuthorizationRequest pos(long amountCents, String merchantId) {
        return new AuthorizationRequest(UUID.randomUUID(), PAN, card.getExpiryMonth(), card.getExpiryYear(), null,
                amountCents, "MAD", AuthorizationChannel.POS, merchantId, "MA", clock.instant());
    }

    private AuthorizationRequest ecommerce(long amountCents) {
        String cvv = cardHasher.deriveCvv(PAN, card.getExpiryMonth(), card.getExpiryYear());
        return new AuthorizationRequest(UUID.randomUUID(), PAN, card.getExpiryMonth(), card.getExpiryYear(), cvv,
                amountCents, "MAD", AuthorizationChannel.ECOMMERCE, "M-VC", "MA", clock.instant());
    }

    private UUID startOtpPending(long amountCents) {
        AuthorizationRequest request = ecommerce(amountCents);
        AuthorizationResponse response = authorizationService.authorize(request);
        assertThat(response.status()).isEqualTo("EN_ATTENTE");
        return request.transactionId();
    }

    private String currentOtp(UUID transactionId) {
        return otpService.reveal(recordRepository.findByTransactionId(transactionId).orElseThrow().getOtpSecret(),
                transactionId);
    }

    private Instant otpExpiry(UUID transactionId) {
        return recordRepository.findByTransactionId(transactionId).orElseThrow().getOtpExpiresAt();
    }

    // ---- expiration avant une nouvelle autorisation ----

    @Test
    void authorizesWhenNotExpired() {
        AuthorizationResponse response = authorizationService.authorize(pos(7_000L, "M-VC"));
        assertThat(response.status()).isEqualTo("AUTORISEE");
        assertThat(reserved()).isEqualByComparingTo("70.00");
    }

    @Test
    void refusedExactlyAtExpiryInstantWithoutReservation() {
        clock.setInstant(card.getVirtualExpiresAt()); // now == expiration => expirée (borne incluse)
        AuthorizationResponse response = authorizationService.authorize(pos(7_000L, "M-VC"));
        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("CARTE_EXPIREE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }

    @Test
    void refusedAfterExpiryWithoutReservation() {
        clock.advance(Duration.ofHours(2).plusSeconds(1));
        AuthorizationResponse response = authorizationService.authorize(pos(7_000L, "M-VC"));
        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("CARTE_EXPIREE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }

    // ---- restriction commerçant ----

    @Test
    void allowedMerchantIsAuthorized() {
        card.setMerchantRestriction("M-OK");
        saveCard();
        AuthorizationResponse response = authorizationService.authorize(pos(7_000L, "M-OK"));
        assertThat(response.status()).isEqualTo("AUTORISEE");
        assertThat(reserved()).isEqualByComparingTo("70.00");
    }

    @Test
    void forbiddenMerchantIsRefusedAsFraudWithoutReservation() {
        card.setMerchantRestriction("M-OK");
        saveCard();
        AuthorizationResponse response = authorizationService.authorize(pos(7_000L, "M-BAD"));
        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("SUSPICION_FRAUDE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }

    // ---- enveloppe cumulée ----

    @Test
    void envelopeExceededIsRefused() {
        card.setMaxAmount(new BigDecimal("100.00"));
        saveCard();
        assertThat(authorizationService.authorize(pos(7_000L, "M-VC")).status()).isEqualTo("AUTORISEE");

        AuthorizationResponse second = authorizationService.authorize(pos(4_000L, "M-VC")); // 70 + 40 > 100
        assertThat(second.status()).isEqualTo("REFUSEE");
        assertThat(second.declineCode()).isEqualTo("PLAFOND_DEPASSE");
        assertThat(reserved()).isEqualByComparingTo("70.00");
    }

    @Test
    void pendingOtpCountsTowardEnvelope() {
        card.setMaxAmount(new BigDecimal("100.00"));
        saveCard();
        startOtpPending(7_000L); // 70 réservé en attente OTP

        AuthorizationResponse second = authorizationService.authorize(pos(4_000L, "M-VC"));
        assertThat(second.status()).isEqualTo("REFUSEE");
        assertThat(second.declineCode()).isEqualTo("PLAFOND_DEPASSE");
    }

    @Test
    void replayDoesNotDoubleConsumeEnvelope() {
        card.setMaxAmount(new BigDecimal("100.00"));
        saveCard();
        AuthorizationRequest first = pos(7_000L, "M-VC");
        assertThat(authorizationService.authorize(first).status()).isEqualTo("AUTORISEE");

        // Rejeu de la même transaction : ne consomme rien de plus.
        assertThat(authorizationService.authorize(first).status()).isEqualTo("AUTORISEE");

        // 70 (une seule fois) + 30 = 100, dans l'enveloppe. Si le rejeu avait doublé, ce serait refusé.
        assertThat(authorizationService.authorize(pos(3_000L, "M-VC")).status()).isEqualTo("AUTORISEE");
    }

    // ---- expiration pendant l'attente OTP : soumission ----

    @Test
    void submit_onlyCardExpired_cardExpiredReleasedOnce() {
        UUID transactionId = startOtpPending(7_000L);
        String otp = currentOtp(transactionId);
        // Carte expire 1 s avant l'OTP ; on avance juste après la carte, avant l'OTP.
        card.setVirtualExpiresAt(otpExpiry(transactionId).minusSeconds(1));
        saveCard();
        clock.setInstant(card.getVirtualExpiresAt());

        AuthorizationResponse response = authorizationService.submitOtp(transactionId, otp);
        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("CARTE_EXPIREE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }

    @Test
    void submit_bothExpired_cardEarlier_cardExpired() {
        UUID transactionId = startOtpPending(7_000L);
        String otp = currentOtp(transactionId);
        card.setVirtualExpiresAt(otpExpiry(transactionId).minusSeconds(1));
        saveCard();
        clock.setInstant(otpExpiry(transactionId).plusSeconds(1)); // les deux dépassées

        AuthorizationResponse response = authorizationService.submitOtp(transactionId, otp);
        assertThat(response.declineCode()).isEqualTo("CARTE_EXPIREE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }

    @Test
    void submit_bothExpired_otpEarlier_otpInvalid() {
        UUID transactionId = startOtpPending(7_000L);
        String otp = currentOtp(transactionId);
        card.setVirtualExpiresAt(otpExpiry(transactionId).plusSeconds(1));
        saveCard();
        clock.setInstant(card.getVirtualExpiresAt().plusSeconds(1)); // les deux dépassées

        AuthorizationResponse response = authorizationService.submitOtp(transactionId, otp);
        assertThat(response.declineCode()).isEqualTo("OTP_INVALIDE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }

    @Test
    void submit_equalDeadlines_cardExpiredWins() {
        UUID transactionId = startOtpPending(7_000L);
        String otp = currentOtp(transactionId);
        card.setVirtualExpiresAt(otpExpiry(transactionId)); // égalité
        saveCard();
        clock.setInstant(otpExpiry(transactionId).plusSeconds(1));

        AuthorizationResponse response = authorizationService.submitOtp(transactionId, otp);
        assertThat(response.declineCode()).isEqualTo("CARTE_EXPIREE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }

    @Test
    void submit_otpExpiresFirst_stillOtpInvalid() {
        // Carte lointaine (2 h) et OTP (5 min) : l'OTP expire d'abord -> comportement CFL-48 préservé.
        UUID transactionId = startOtpPending(7_000L);
        String otp = currentOtp(transactionId);
        clock.advance(Duration.ofMinutes(5).plusSeconds(1));

        AuthorizationResponse response = authorizationService.submitOtp(transactionId, otp);
        assertThat(response.declineCode()).isEqualTo("OTP_INVALIDE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }

    // ---- expiration pendant l'attente OTP : lecture d'état ----

    @Test
    void getState_cardExpired_cardExpiredReleasedOnce() {
        UUID transactionId = startOtpPending(7_000L);
        card.setVirtualExpiresAt(otpExpiry(transactionId).minusSeconds(1));
        saveCard();
        clock.setInstant(otpExpiry(transactionId).plusSeconds(1));

        AuthorizationResponse state = authorizationService.getState(transactionId);
        assertThat(state.status()).isEqualTo("REFUSEE");
        assertThat(state.declineCode()).isEqualTo("CARTE_EXPIREE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }

    // ---- expiration pendant l'attente OTP : balayage ----

    @Test
    void sweep_cardExpiredWhileOtpStillValid_releasesAsCardExpiredOnce() {
        UUID transactionId = startOtpPending(7_000L);
        // Carte expire 2 min avant l'OTP ; on avance au-delà de la carte mais avant l'OTP.
        card.setVirtualExpiresAt(otpExpiry(transactionId).minusSeconds(120));
        saveCard();
        clock.setInstant(card.getVirtualExpiresAt().plusSeconds(1));

        sweeper.releaseExpiredOtp();

        AuthorizationRecord record = recordRepository.findByTransactionId(transactionId).orElseThrow();
        assertThat(record.getOutcome()).isEqualTo(AuthorizationOutcome.REFUSED);
        assertThat(record.toResponse().declineCode()).isEqualTo("CARTE_EXPIREE");
        assertThat(reserved()).isEqualByComparingTo("0.00");

        // Rejeu après expiration : pas de double libération, décision finale conservée.
        AuthorizationResponse replay = authorizationService.submitOtp(transactionId, "123456");
        assertThat(replay.status()).isEqualTo("REFUSEE");
        assertThat(replay.declineCode()).isEqualTo("CARTE_EXPIREE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }

    @Test
    void lateEvaluation_bothLongExpired_cardEarlier_cardExpired() {
        UUID transactionId = startOtpPending(7_000L);
        String otp = currentOtp(transactionId);
        card.setVirtualExpiresAt(otpExpiry(transactionId).minusSeconds(60));
        saveCard();
        clock.advance(Duration.ofDays(1)); // évaluation très tardive

        AuthorizationResponse response = authorizationService.submitOtp(transactionId, otp);
        assertThat(response.declineCode()).isEqualTo("CARTE_EXPIREE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }
}
