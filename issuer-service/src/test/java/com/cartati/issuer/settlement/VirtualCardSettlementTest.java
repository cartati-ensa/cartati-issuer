package com.cartati.issuer.settlement;

import static org.assertj.core.api.Assertions.assertThat;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.authorization.AuthorizationChannel;
import com.cartati.issuer.authorization.AuthorizationRecordRepository;
import com.cartati.issuer.authorization.AuthorizationRequest;
import com.cartati.issuer.authorization.AuthorizationResponse;
import com.cartati.issuer.authorization.AuthorizationService;
import com.cartati.issuer.authorization.MutableClock;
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
 * CFL-53 : règlement d'une carte virtuelle expirée. Une autorisation accordée <b>avant</b> l'expiration
 * garde son cycle normal (capture), et un remboursement <b>après</b> l'expiration recrédite le compte lié,
 * idempotent, sans recréer ni réactiver la carte.
 */
@SpringBootTest
@Import(VirtualCardSettlementTest.FixedClockConfig.class)
class VirtualCardSettlementTest {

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

    @Autowired private SettlementService settlementService;
    @Autowired private AuthorizationService authorizationService;
    @Autowired private AuthorizationRecordRepository recordRepository;
    @Autowired private PaymentOperationRepository operationRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private CardRepository cardRepository;
    @Autowired private CardHasher cardHasher;
    @Autowired private MutableClock clock;

    private Account account;
    private Card card;

    @BeforeEach
    void setUp() {
        operationRepository.deleteAllInBatch();
        recordRepository.deleteAllInBatch();
        cardRepository.deleteAllInBatch();
        accountRepository.deleteAllInBatch();
        clock.setInstant(T0);

        account = accountRepository.saveAndFlush(new Account(
                "ACC-VC-SETTLE", "VC Settlement", new BigDecimal("1000.00"), BigDecimal.ZERO, "MAD",
                AccountStatus.ACTIVE));

        YearMonth expiry = YearMonth.now(ZoneOffset.UTC).plusYears(2);
        card = new Card(UUID.randomUUID().toString(), "400000******7890", expiry.getMonthValue(), expiry.getYear(),
                CardStatus.ACTIVE, CardType.DEBIT, account);
        card.setPanHash(cardHasher.hashPan(PAN));
        card.setMaxAmount(new BigDecimal("500.00"));
        card.setVirtualExpiresAt(T0.plus(Duration.ofHours(2)));
        card = cardRepository.saveAndFlush(card);
    }

    private BigDecimal balance() {
        return accountRepository.findById(account.getId()).orElseThrow().getBalance();
    }

    private BigDecimal reserved() {
        return accountRepository.findById(account.getId()).orElseThrow().getReservedBalance();
    }

    @Test
    void captureOfAuthorizationGrantedBeforeExpiry_thenRefundAfterExpiry_creditsOnce() {
        // Autorisation accordée avant expiration (POS, 100 MAD).
        UUID transactionId = UUID.randomUUID();
        AuthorizationResponse authorized = authorizationService.authorize(new AuthorizationRequest(
                transactionId, PAN, card.getExpiryMonth(), card.getExpiryYear(), null, 10_000L, "MAD",
                AuthorizationChannel.POS, "M-VC", "MA", clock.instant()));
        assertThat(authorized.status()).isEqualTo("AUTORISEE");
        assertThat(reserved()).isEqualByComparingTo("100.00");

        // La carte virtuelle expire ensuite.
        clock.advance(Duration.ofHours(2).plusSeconds(1));
        assertThat(cardRepository.findById(card.getId()).orElseThrow().isVirtualExpired(clock.instant())).isTrue();

        // Capture : suit son cycle normal malgré l'expiration (débit 100, réservation libérée).
        OperationResponse capture = settlementService.capture(new CaptureRequest(transactionId, 10_000L));
        assertThat(capture.result()).isEqualTo("SUCCESS");
        assertThat(capture.transactionStatus()).isEqualTo("CAPTUREE");
        assertThat(balance()).isEqualByComparingTo("900.00");
        assertThat(reserved()).isEqualByComparingTo("0.00");

        // Remboursement après expiration : recrédite le compte lié.
        UUID refundOperationId = UUID.randomUUID();
        OperationResponse refund = settlementService.refund(
                new RefundRequest(refundOperationId, transactionId, 4_000L, null));
        assertThat(refund.result()).isEqualTo("SUCCESS");
        assertThat(refund.refundedAmountCents()).isEqualTo(4_000L);
        assertThat(balance()).isEqualByComparingTo("940.00");

        // Rejeu du même remboursement : idempotent, pas de double crédit.
        OperationResponse replay = settlementService.refund(
                new RefundRequest(refundOperationId, transactionId, 4_000L, null));
        assertThat(replay).isEqualTo(refund);
        assertThat(balance()).isEqualByComparingTo("940.00");

        // La carte n'est ni recréée ni réactivée : toujours expirée, statut inchangé.
        Card reloaded = cardRepository.findById(card.getId()).orElseThrow();
        assertThat(reloaded.isVirtualExpired(clock.instant())).isTrue();
        assertThat(reloaded.getStatus()).isEqualTo(CardStatus.ACTIVE);
    }
}
