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
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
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
 * CFL-53 (M2) : course entre le contrôle d'expiration initial de la soumission OTP et la confirmation.
 * Entre ces deux points, le temps d'acquérir les verrous carte/compte, les échéances peuvent être
 * franchies. Ce test pilote une horloge dont la <b>première</b> lecture (contrôle initial) renvoie un
 * instant « avant » et les lectures <b>suivantes</b> (dans {@code confirmAfterOtp}) un instant « après ».
 * On vérifie que la décision respecte la première échéance chronologique : OTP expiré avant la carte
 * -> OTP_INVALIDE (et non CARTE_EXPIREE), carte avant OTP -> CARTE_EXPIREE ; réservation libérée une fois.
 */
@SpringBootTest
@Import(VirtualCardConfirmRaceTest.StepClockConfig.class)
class VirtualCardConfirmRaceTest {

    private static final String PAN = "4000001234567890";
    private static final Instant T0 = Instant.parse("2026-12-18T10:00:00Z");

    /** Horloge de test : une fois armée, la 1re lecture renvoie l'instant courant, les suivantes {@code second}. */
    static class ArmableStepClock extends Clock {
        private volatile Instant instant;
        private volatile Instant second;
        private volatile boolean armed;
        private volatile boolean firstConsumed;

        ArmableStepClock(Instant instant) {
            this.instant = instant;
        }

        void setInstant(Instant instant) {
            this.instant = instant;
        }

        void disarm() {
            this.armed = false;
        }

        /** Arme un unique franchissement d'échéance entre la 1re lecture et les suivantes. */
        void armStepAfterFirstRead(Instant second) {
            this.second = second;
            this.firstConsumed = false;
            this.armed = true;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            if (armed) {
                if (!firstConsumed) {
                    firstConsumed = true;
                    return instant;
                }
                return second;
            }
            return instant;
        }

        @Override
        public long millis() {
            return (armed && firstConsumed ? second : instant).toEpochMilli();
        }
    }

    @TestConfiguration
    static class StepClockConfig {
        @Bean
        @Primary
        ArmableStepClock testClock() {
            return new ArmableStepClock(T0);
        }
    }

    @Autowired private AuthorizationService authorizationService;
    @Autowired private AuthorizationRecordRepository recordRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private CardRepository cardRepository;
    @Autowired private CardHasher cardHasher;
    @Autowired private OtpService otpService;
    @Autowired private ArmableStepClock clock;

    private Account account;
    private Card card;

    @BeforeEach
    void setUp() {
        recordRepository.deleteAllInBatch();
        cardRepository.deleteAllInBatch();
        accountRepository.deleteAllInBatch();
        clock.disarm();
        clock.setInstant(T0);

        account = new Account("ACC-VC-RACE", "VC Race", new BigDecimal("1000.00"), BigDecimal.ZERO, "MAD",
                AccountStatus.ACTIVE);
        account.setOwnerUserId(UUID.randomUUID());
        account = accountRepository.saveAndFlush(account);

        YearMonth expiry = YearMonth.now(ZoneOffset.UTC).plusYears(2);
        card = new Card(UUID.randomUUID().toString(), "400000******7890", expiry.getMonthValue(), expiry.getYear(),
                CardStatus.ACTIVE, CardType.DEBIT, account);
        card.setPanHash(cardHasher.hashPan(PAN));
        card.setVirtualExpiresAt(T0.plusSeconds(7_200)); // lointaine ; ajustée par test
        card = cardRepository.saveAndFlush(card);
    }

    private BigDecimal reserved() {
        return accountRepository.findById(account.getId()).orElseThrow().getReservedBalance();
    }

    /** Démarre une attente OTP (horloge non armée, instant T0) et renvoie (txnId, otp en clair). */
    private UUID startOtpPending() {
        String cvv = cardHasher.deriveCvv(PAN, card.getExpiryMonth(), card.getExpiryYear());
        UUID transactionId = UUID.randomUUID();
        AuthorizationResponse response = authorizationService.authorize(new AuthorizationRequest(
                transactionId, PAN, card.getExpiryMonth(), card.getExpiryYear(), cvv, 7_000L, "MAD",
                AuthorizationChannel.ECOMMERCE, "M-VC", "MA", clock.instant()));
        assertThat(response.status()).isEqualTo("EN_ATTENTE");
        assertThat(reserved()).isEqualByComparingTo("70.00");
        return transactionId;
    }

    private String currentOtp(UUID transactionId) {
        return otpService.reveal(recordRepository.findByTransactionId(transactionId).orElseThrow().getOtpSecret(),
                transactionId);
    }

    private Instant otpExpiry(UUID transactionId) {
        return recordRepository.findByTransactionId(transactionId).orElseThrow().getOtpExpiresAt();
    }

    @Test
    void otpExpiresBeforeCard_crossingReadsDuringConfirm_yieldsOtpInvalide() {
        UUID transactionId = startOtpPending();
        String otp = currentOtp(transactionId);

        // Carte légèrement APRÈS l'OTP : l'OTP est la première échéance.
        card.setVirtualExpiresAt(otpExpiry(transactionId).plusSeconds(1));
        cardRepository.saveAndFlush(card);

        // Contrôle initial à T0 (rien d'expiré) ; dans confirmAfterOtp, l'horloge a franchi les deux échéances.
        Instant afterBoth = card.getVirtualExpiresAt().plusSeconds(1);
        clock.setInstant(T0);
        clock.armStepAfterFirstRead(afterBoth);

        AuthorizationResponse response = authorizationService.submitOtp(transactionId, otp);

        // Première échéance = OTP -> OTP_INVALIDE (régression M2 : l'ancien code renvoyait CARTE_EXPIREE).
        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("OTP_INVALIDE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }

    @Test
    void cardExpiresBeforeOtp_crossingReadsDuringConfirm_yieldsCarteExpiree() {
        UUID transactionId = startOtpPending();
        String otp = currentOtp(transactionId);

        // Carte légèrement AVANT l'OTP (mais après T0) : la carte est la première échéance.
        card.setVirtualExpiresAt(otpExpiry(transactionId).minusSeconds(1));
        cardRepository.saveAndFlush(card);

        Instant afterBoth = otpExpiry(transactionId).plusSeconds(1);
        clock.setInstant(T0);
        clock.armStepAfterFirstRead(afterBoth);

        AuthorizationResponse response = authorizationService.submitOtp(transactionId, otp);

        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("CARTE_EXPIREE");
        assertThat(reserved()).isEqualByComparingTo("0.00");
    }
}
