package com.cartati.issuer.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.authorization.AuthorizationChannel;
import com.cartati.issuer.authorization.AuthorizationRecordRepository;
import com.cartati.issuer.authorization.AuthorizationRequest;
import com.cartati.issuer.authorization.AuthorizationService;
import com.cartati.issuer.authorization.IdempotencyConflictException;
import com.cartati.issuer.authorization.InvalidTransactionStateException;
import com.cartati.issuer.authorization.TransactionNotFoundException;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardHasher;
import com.cartati.issuer.card.CardRepository;
import com.cartati.issuer.card.CardStatus;
import com.cartati.issuer.card.CardType;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.micrometer.core.instrument.MeterRegistry;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

/**
 * CFL-50 : capture et remboursement (tests métier, base H2 PostgreSQL-mode). Montants fictifs.
 * Scénario de référence : solde 1 000 MAD, réservations 200 dont 100 pour le paiement cible.
 */
@SpringBootTest
@AutoConfigureMockMvc
class SettlementServiceTest {

    private static final String PAN = "4000001234567890";
    private static final String ACCOUNT_NUMBER = "ACC-SETTLE-TEST";

    @Autowired
    private SettlementService settlementService;

    @Autowired
    private AuthorizationService authorizationService;

    @Autowired
    private AuthorizationRecordRepository recordRepository;

    @Autowired
    private PaymentOperationRepository operationRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private CardHasher cardHasher;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private MeterRegistry meterRegistry;

    private Account account;
    private Card card;

    @BeforeEach
    void setUp() {
        operationRepository.deleteAllInBatch();
        recordRepository.deleteAllInBatch();
        cardRepository.deleteAllInBatch();
        accountRepository.deleteAllInBatch();

        // Solde 1 000 MAD, 100 MAD déjà réservés pour un AUTRE paiement.
        account = accountRepository.saveAndFlush(new Account(
                ACCOUNT_NUMBER,
                "Settlement Test",
                new BigDecimal("1000.00"),
                new BigDecimal("100.00"),
                "MAD",
                AccountStatus.ACTIVE));

        YearMonth expiry = YearMonth.now(ZoneOffset.UTC).plusYears(2);
        card = new Card(
                UUID.randomUUID().toString(),
                "400000******7890",
                expiry.getMonthValue(),
                expiry.getYear(),
                CardStatus.ACTIVE,
                CardType.DEBIT,
                account);
        card.setPanHash(cardHasher.hashPan(PAN));
        card = cardRepository.saveAndFlush(card);
    }

    /** Autorise 100 MAD (POS, sans OTP) : réservations passent à 200 MAD. */
    private UUID authorizeTarget() {
        UUID transactionId = UUID.randomUUID();
        var response = authorizationService.authorize(new AuthorizationRequest(
                transactionId, PAN, card.getExpiryMonth(), card.getExpiryYear(), null,
                10_000L, "MAD", AuthorizationChannel.POS, "M-SETTLE", "MA", Instant.now()));
        assertThat(response.status()).isEqualTo("AUTORISEE");
        assertThat(reservedBalance()).isEqualByComparingTo("200.00");
        return transactionId;
    }

    private BigDecimal balance() {
        return accountRepository.findById(account.getId()).orElseThrow().getBalance();
    }

    private BigDecimal reservedBalance() {
        return accountRepository.findById(account.getId()).orElseThrow().getReservedBalance();
    }

    @Test
    void partialCaptureDebitsAndReleasesRemainderKeepingOtherReservations() {
        UUID transactionId = authorizeTarget();

        OperationResponse response = settlementService.capture(new CaptureRequest(transactionId, 8_000L));

        assertThat(response.result()).isEqualTo("SUCCESS");
        assertThat(response.transactionStatus()).isEqualTo("CAPTUREE");
        assertThat(response.capturedAmountCents()).isEqualTo(8_000L);
        assertThat(response.operationId()).isNull();
        // Solde 920, réservations 100 (le paiement AUTRE est conservé, le reliquat de 20 est libéré).
        assertThat(balance()).isEqualByComparingTo("920.00");
        assertThat(reservedBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void fullCaptureDebitsExactlyAndReleasesReservation() {
        UUID transactionId = authorizeTarget();

        OperationResponse response = settlementService.capture(new CaptureRequest(transactionId, 10_000L));

        assertThat(response.transactionStatus()).isEqualTo("CAPTUREE");
        assertThat(response.capturedAmountCents()).isEqualTo(10_000L);
        assertThat(balance()).isEqualByComparingTo("900.00");
        assertThat(reservedBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void captureAboveAuthorizedAmountIsRejectedWithoutMovement() {
        UUID transactionId = authorizeTarget();

        assertThatThrownBy(() -> settlementService.capture(new CaptureRequest(transactionId, 10_001L)))
                .isInstanceOf(AmountExceededException.class);

        assertThat(balance()).isEqualByComparingTo("1000.00");
        assertThat(reservedBalance()).isEqualByComparingTo("200.00");
        assertThat(operationRepository.count()).isZero();
    }

    @Test
    void captureRejectsInvalidAmountAtValidation() throws Exception {
        UUID transactionId = authorizeTarget();

        mockMvc.perform(post("/api/v1/captures")
                        .header("X-Transaction-Id", transactionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + transactionId + "\",\"amountCents\":0}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        assertThat(operationRepository.count()).isZero();
        assertThat(reservedBalance()).isEqualByComparingTo("200.00");
    }

    @Test
    void captureOnUnknownTransactionReturnsNotFound() {
        assertThatThrownBy(() -> settlementService.capture(new CaptureRequest(UUID.randomUUID(), 1_000L)))
                .isInstanceOf(TransactionNotFoundException.class);
    }

    @Test
    void captureWhileOtpPendingIsRejectedWithoutTouchingReservationOrChallenge() {
        UUID transactionId = UUID.randomUUID();
        String cvv = cardHasher.deriveCvv(PAN, card.getExpiryMonth(), card.getExpiryYear());
        var pending = authorizationService.authorize(new AuthorizationRequest(
                transactionId, PAN, card.getExpiryMonth(), card.getExpiryYear(), cvv,
                10_000L, "MAD", AuthorizationChannel.ECOMMERCE, "M-SETTLE", "MA", Instant.now()));
        assertThat(pending.status()).isEqualTo("EN_ATTENTE");
        BigDecimal reservedBefore = reservedBalance();

        assertThatThrownBy(() -> settlementService.capture(new CaptureRequest(transactionId, 10_000L)))
                .isInstanceOf(InvalidTransactionStateException.class);

        var record = recordRepository.findByTransactionId(transactionId).orElseThrow();
        assertThat(record.isPendingOtp()).isTrue();
        assertThat(record.getOtpAttempts()).isZero();
        assertThat(reservedBalance()).isEqualByComparingTo(reservedBefore);
        assertThat(balance()).isEqualByComparingTo("1000.00");
    }

    @Test
    void identicalCaptureReplayReturnsStoredResponseWithoutDoubleDebit() {
        UUID transactionId = authorizeTarget();
        double counterBefore = operationOutcomeCounter("capture");
        long durationsBefore = operationDurationCount("capture");

        OperationResponse first = settlementService.capture(new CaptureRequest(transactionId, 8_000L));
        assertThat(operationOutcomeCounter("capture")).isEqualTo(counterBefore + 1);
        assertThat(operationDurationCount("capture")).isEqualTo(durationsBefore + 1);

        OperationResponse replay = settlementService.capture(new CaptureRequest(transactionId, 8_000L));

        assertThat(replay).isEqualTo(first);
        assertThat(operationOutcomeCounter("capture")).isEqualTo(counterBefore + 1);
        assertThat(operationDurationCount("capture")).isEqualTo(durationsBefore + 2);
        assertThat(operationRepository.count()).isEqualTo(1);
        assertThat(balance()).isEqualByComparingTo("920.00");
        assertThat(reservedBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void captureWithSameTransactionIdButDifferentAmountConflicts() {
        UUID transactionId = authorizeTarget();
        settlementService.capture(new CaptureRequest(transactionId, 8_000L));

        assertThatThrownBy(() -> settlementService.capture(new CaptureRequest(transactionId, 5_000L)))
                .isInstanceOf(IdempotencyConflictException.class);

        assertThat(operationRepository.count()).isEqualTo(1);
        assertThat(balance()).isEqualByComparingTo("920.00");
    }

    @Test
    void successiveRefundsReachFullyRefundedStatus() {
        UUID transactionId = authorizeTarget();
        settlementService.capture(new CaptureRequest(transactionId, 8_000L));

        OperationResponse first = settlementService.refund(new RefundRequest(UUID.randomUUID(), transactionId, 3_000L, null));
        assertThat(first.transactionStatus()).isEqualTo("CAPTUREE");
        assertThat(first.refundedAmountCents()).isEqualTo(3_000L);
        assertThat(first.operationId()).isNotNull();
        assertThat(balance()).isEqualByComparingTo("950.00");

        OperationResponse second = settlementService.refund(new RefundRequest(UUID.randomUUID(), transactionId, 5_000L, "demande client"));
        assertThat(second.transactionStatus()).isEqualTo("REMBOURSEE");
        assertThat(second.refundedAmountCents()).isEqualTo(8_000L);
        assertThat(balance()).isEqualByComparingTo("1000.00");
        assertThat(reservedBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void refundBeyondCapturedCumulativeIsRejected() {
        UUID transactionId = authorizeTarget();
        settlementService.capture(new CaptureRequest(transactionId, 8_000L));
        settlementService.refund(new RefundRequest(UUID.randomUUID(), transactionId, 3_000L, null));

        assertThatThrownBy(() -> settlementService.refund(
                new RefundRequest(UUID.randomUUID(), transactionId, 5_001L, null)))
                .isInstanceOf(AmountExceededException.class);

        assertThat(balance()).isEqualByComparingTo("950.00");
    }

    @Test
    void refundOnNonCapturedTransactionIsRejected() {
        UUID transactionId = authorizeTarget();

        assertThatThrownBy(() -> settlementService.refund(
                new RefundRequest(UUID.randomUUID(), transactionId, 1_000L, null)))
                .isInstanceOf(InvalidTransactionStateException.class);

        assertThat(balance()).isEqualByComparingTo("1000.00");
    }

    @Test
    void replayingEarlierRefundKeepsItsOwnSnapshotAfterLaterRefund() {
        UUID transactionId = authorizeTarget();
        settlementService.capture(new CaptureRequest(transactionId, 8_000L));
        UUID firstOperationId = UUID.randomUUID();
        double counterBefore = operationOutcomeCounter("refund");
        long durationsBefore = operationDurationCount("refund");

        OperationResponse first = settlementService.refund(new RefundRequest(firstOperationId, transactionId, 3_000L, null));
        assertThat(operationOutcomeCounter("refund")).isEqualTo(counterBefore + 1);
        assertThat(operationDurationCount("refund")).isEqualTo(durationsBefore + 1);
        settlementService.refund(new RefundRequest(UUID.randomUUID(), transactionId, 5_000L, null)); // -> REMBOURSEE

        double counterBeforeReplay = operationOutcomeCounter("refund");
        long durationsBeforeReplay = operationDurationCount("refund");
        OperationResponse replay = settlementService.refund(new RefundRequest(firstOperationId, transactionId, 3_000L, null));

        // Le rejeu du premier remboursement garde SON cumul (3 000 / CAPTUREE), pas 8 000 / REMBOURSEE.
        assertThat(replay).isEqualTo(first);
        assertThat(operationOutcomeCounter("refund")).isEqualTo(counterBeforeReplay);
        assertThat(operationDurationCount("refund")).isEqualTo(durationsBeforeReplay + 1);
        assertThat(replay.refundedAmountCents()).isEqualTo(3_000L);
        assertThat(replay.transactionStatus()).isEqualTo("CAPTUREE");
        assertThat(balance()).isEqualByComparingTo("1000.00");
    }

    private double operationOutcomeCounter(String operation) {
        return meterRegistry.get("cartati_payment_operation_total")
                .tag("operation", operation)
                .tag("outcome", "approved")
                .counter()
                .count();
    }

    private long operationDurationCount(String operation) {
        return meterRegistry.get("cartati_payment_operation_duration_seconds")
                .tag("operation", operation)
                .timer()
                .count();
    }

    @Test
    void newRefundAfterFullyRefundedIsRejectedAsInvalidState() {
        UUID transactionId = authorizeTarget();
        settlementService.capture(new CaptureRequest(transactionId, 8_000L));
        settlementService.refund(new RefundRequest(UUID.randomUUID(), transactionId, 8_000L, null));

        assertThatThrownBy(() -> settlementService.refund(
                new RefundRequest(UUID.randomUUID(), transactionId, 1_000L, null)))
                .isInstanceOf(InvalidTransactionStateException.class);

        assertThat(balance()).isEqualByComparingTo("1000.00");
    }

    @Test
    void sameRefundOperationIdWithDifferentPayloadConflicts() {
        UUID transactionId = authorizeTarget();
        settlementService.capture(new CaptureRequest(transactionId, 8_000L));
        UUID operationId = UUID.randomUUID();
        settlementService.refund(new RefundRequest(operationId, transactionId, 3_000L, null));

        assertThatThrownBy(() -> settlementService.refund(
                new RefundRequest(operationId, transactionId, 4_000L, null)))
                .isInstanceOf(IdempotencyConflictException.class);

        assertThat(balance()).isEqualByComparingTo("950.00");
    }

    @Test
    void sameRefundOperationIdReusedForAnotherTransactionConflicts() {
        UUID firstTransaction = authorizeTarget();
        settlementService.capture(new CaptureRequest(firstTransaction, 8_000L));
        UUID operationId = UUID.randomUUID();
        settlementService.refund(new RefundRequest(operationId, firstTransaction, 3_000L, null));

        // Deuxième transaction capturée indépendante.
        UUID secondTransaction = UUID.randomUUID();
        authorizationService.authorize(new AuthorizationRequest(
                secondTransaction, PAN, card.getExpiryMonth(), card.getExpiryYear(), null,
                10_000L, "MAD", AuthorizationChannel.POS, "M-SETTLE", "MA", Instant.now()));
        settlementService.capture(new CaptureRequest(secondTransaction, 8_000L));

        assertThatThrownBy(() -> settlementService.refund(
                new RefundRequest(operationId, secondTransaction, 1_000L, null)))
                .isInstanceOf(IdempotencyConflictException.class);
    }

    @Test
    void getStateReflectsCurrentSettlementStatus() throws Exception {
        UUID transactionId = authorizeTarget();
        settlementService.capture(new CaptureRequest(transactionId, 8_000L));

        mockMvc.perform(get("/api/v1/authorizations/" + transactionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CAPTUREE"))
                .andExpect(jsonPath("$.authorizationCode").doesNotExist());

        settlementService.refund(new RefundRequest(UUID.randomUUID(), transactionId, 8_000L, null));

        mockMvc.perform(get("/api/v1/authorizations/" + transactionId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REMBOURSEE"))
                .andExpect(jsonPath("$.authorizationCode").doesNotExist());
    }

    @Test
    void authorizationDecisionAndCaptureReplayArePreservedAfterCaptureAndRefund() throws Exception {
        // Même requête (même requestedAt) pour que le rejeu soit idempotent et non un conflit d'empreinte.
        UUID transactionId = UUID.randomUUID();
        AuthorizationRequest request = new AuthorizationRequest(
                transactionId, PAN, card.getExpiryMonth(), card.getExpiryYear(), null,
                10_000L, "MAD", AuthorizationChannel.POS, "M-SETTLE", "MA",
                Instant.parse("2026-12-14T10:15:30Z"));
        var originalDecision = authorizationService.authorize(request);
        assertThat(originalDecision.status()).isEqualTo("AUTORISEE");
        assertThat(originalDecision.authorizationCode()).isNotNull();
        var originalCapture = settlementService.capture(new CaptureRequest(transactionId, 8_000L));
        assertThat(authorizationService.authorize(request)).isEqualTo(originalDecision);

        // Le rejeu de la décision d'autorisation renvoie toujours AUTORISEE (pas CAPTUREE).
        mockMvc.perform(post("/api/v1/authorizations")
                        .header("X-Transaction-Id", transactionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("AUTORISEE"))
                .andExpect(jsonPath("$.authorizedAmountCents").value(10_000));

        assertThat(balance()).isEqualByComparingTo("920.00");
        assertThat(operationRepository.count()).isEqualTo(1);

        settlementService.refund(new RefundRequest(UUID.randomUUID(), transactionId, 8_000L, null));

        // Le GET expose l'etat courant sans code ; les POST rejouent leurs reponses d'origine.
        assertThat(authorizationService.getState(transactionId).status()).isEqualTo("REMBOURSEE");
        assertThat(authorizationService.getState(transactionId).authorizationCode()).isNull();
        assertThat(authorizationService.authorize(request)).isEqualTo(originalDecision);
        assertThat(settlementService.capture(new CaptureRequest(transactionId, 8_000L)))
                .isEqualTo(originalCapture);
        assertThat(balance()).isEqualByComparingTo("1000.00");
        assertThat(reservedBalance()).isEqualByComparingTo("100.00");
        assertThat(operationRepository.count()).isEqualTo(2);
    }

    @Test
    void otpDecisionReplayIsPreservedAfterCaptureAndRefund() {
        UUID ownerUserId = UUID.randomUUID();
        account.setOwnerUserId(ownerUserId);
        accountRepository.saveAndFlush(account);
        UUID transactionId = UUID.randomUUID();
        String cvv = cardHasher.deriveCvv(PAN, card.getExpiryMonth(), card.getExpiryYear());
        AuthorizationRequest request = new AuthorizationRequest(
                transactionId, PAN, card.getExpiryMonth(), card.getExpiryYear(), cvv,
                10_000L, "MAD", AuthorizationChannel.ECOMMERCE, "M-SETTLE", "MA", Instant.now());
        assertThat(authorizationService.authorize(request).status()).isEqualTo("EN_ATTENTE");
        String otp = authorizationService.revealOtpForOwner(transactionId, ownerUserId).otp();
        var originalDecision = authorizationService.submitOtp(transactionId, otp);
        assertThat(originalDecision.status()).isEqualTo("AUTORISEE");
        assertThat(originalDecision.authorizationCode()).isNotNull();

        settlementService.capture(new CaptureRequest(transactionId, 8_000L));
        assertThat(authorizationService.getState(transactionId).status()).isEqualTo("CAPTUREE");
        assertThat(authorizationService.getState(transactionId).authorizationCode()).isNull();
        assertThat(authorizationService.authorize(request)).isEqualTo(originalDecision);
        assertThat(authorizationService.submitOtp(transactionId, otp)).isEqualTo(originalDecision);

        settlementService.refund(new RefundRequest(UUID.randomUUID(), transactionId, 8_000L, null));
        assertThat(authorizationService.getState(transactionId).status()).isEqualTo("REMBOURSEE");
        assertThat(authorizationService.getState(transactionId).authorizationCode()).isNull();
        assertThat(authorizationService.authorize(request)).isEqualTo(originalDecision);
        assertThat(authorizationService.submitOtp(transactionId, otp)).isEqualTo(originalDecision);
        assertThat(balance()).isEqualByComparingTo("1000.00");
        assertThat(reservedBalance()).isEqualByComparingTo("100.00");
        assertThat(operationRepository.count()).isEqualTo(2);
    }

    @Test
    void amountExceededIsReportedAsConflictOverHttp() throws Exception {
        UUID transactionId = authorizeTarget();

        mockMvc.perform(post("/api/v1/captures")
                        .header("X-Transaction-Id", transactionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + transactionId + "\",\"amountCents\":20000}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("AMOUNT_EXCEEDED"))
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()));
    }

    @Test
    void capturedPaymentStillCountsTowardCardLimit() {
        // Non-régression plafond : la capture ne restitue pas la consommation du plafond.
        card.setDailyLimit(new BigDecimal("150.00"));
        cardRepository.saveAndFlush(card);
        UUID transactionId = authorizeTarget(); // consomme 100 du plafond journalier
        settlementService.capture(new CaptureRequest(transactionId, 8_000L));

        // Un nouveau paiement de 60 ferait 160 > 150 : refusé malgré la capture.
        var response = authorizationService.authorize(new AuthorizationRequest(
                UUID.randomUUID(), PAN, card.getExpiryMonth(), card.getExpiryYear(), null,
                6_000L, "MAD", AuthorizationChannel.POS, "M-SETTLE", "MA", Instant.now()));

        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("PLAFOND_DEPASSE");
    }
}
