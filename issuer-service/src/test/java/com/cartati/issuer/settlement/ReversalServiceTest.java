package com.cartati.issuer.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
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
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
class ReversalServiceTest {

    private static final String PAN = "4000001234567890";

    @Autowired
    private ReversalService reversalService;

    @Autowired
    private AuthorizationService authorizationService;

    @Autowired
    private SettlementService settlementService;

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

    private Account account;
    private Card card;

    @BeforeEach
    void setUp() {
        operationRepository.deleteAllInBatch();
        recordRepository.deleteAllInBatch();
        cardRepository.deleteAllInBatch();
        accountRepository.deleteAllInBatch();

        account = accountRepository.saveAndFlush(new Account(
                "ACC-REVERSAL-TEST",
                "Reversal Test",
                new BigDecimal("1000.00"),
                BigDecimal.ZERO,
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

    @Test
    void authorizedReversalReleasesOnlyReservationAndSetsCancelledState() {
        UUID transactionId = authorize(AuthorizationChannel.POS);

        OperationResponse response = reversalService.reverse(request(transactionId, ReversalReason.TIMEOUT));

        assertThat(response.result()).isEqualTo("SUCCESS");
        assertThat(response.transactionId()).isEqualTo(transactionId);
        assertThat(response.transactionStatus()).isEqualTo("ANNULEE");
        assertThat(response.operationId()).isNull();
        assertThat(account().getBalance()).isEqualByComparingTo("1000.00");
        assertThat(account().getReservedBalance()).isEqualByComparingTo("0.00");
        assertThat(authorizationService.getState(transactionId).status()).isEqualTo("ANNULEE");
    }

    @Test
    void pendingOtpReversalCancelsChallengeAndReleasesReservation() {
        UUID transactionId = authorize(AuthorizationChannel.ECOMMERCE);
        var pending = recordRepository.findByTransactionId(transactionId).orElseThrow();
        assertThat(pending.isPendingOtp()).isTrue();
        assertThat(pending.getOtpSecret()).isNotNull();
        assertThat(account().getReservedBalance()).isEqualByComparingTo("100.00");

        reversalService.reverse(request(transactionId, ReversalReason.CANCELLATION));

        var cancelled = recordRepository.findByTransactionId(transactionId).orElseThrow();
        assertThat(cancelled.isCancelled()).isTrue();
        assertThat(cancelled.getCancelledAt()).isNotNull();
        assertThat(cancelled.isPendingOtp()).isFalse();
        assertThat(cancelled.getOtpSecret()).isNull();
        assertThat(authorizationService.getState(transactionId).status()).isEqualTo("ANNULEE");
        assertThat(account().getReservedBalance()).isEqualByComparingTo("0.00");
        assertThatThrownBy(() -> authorizationService.submitOtp(transactionId, "123456"))
                .isInstanceOf(InvalidTransactionStateException.class);
    }

    @Test
    void identicalReversalReplayIsExactAndDifferentPayloadConflicts() {
        UUID transactionId = authorize(AuthorizationChannel.POS);
        ReversalRequest request = request(transactionId, ReversalReason.TECHNICAL_ERROR);

        OperationResponse first = reversalService.reverse(request);
        OperationResponse replay = reversalService.reverse(request);

        assertThat(replay).isEqualTo(first);
        assertThat(operationRepository.count()).isEqualTo(1);
        assertThat(account().getReservedBalance()).isEqualByComparingTo("0.00");
        assertThatThrownBy(() -> reversalService.reverse(request(transactionId, ReversalReason.TIMEOUT)))
                .isInstanceOf(IdempotencyConflictException.class);
        assertThat(operationRepository.count()).isEqualTo(1);
        assertThat(account().getReservedBalance()).isEqualByComparingTo("0.00");
    }

    @Test
    void reversalReleasesDailyLimitConsumption() {
        card.setDailyLimit(new BigDecimal("100.00"));
        cardRepository.saveAndFlush(card);
        UUID firstTransaction = authorize(AuthorizationChannel.POS);

        reversalService.reverse(request(firstTransaction, ReversalReason.TIMEOUT));

        var nextAuthorization = authorizationService.authorize(
                authorizationRequest(UUID.randomUUID(), AuthorizationChannel.POS));
        assertThat(nextAuthorization.status()).isEqualTo("AUTORISEE");
        assertThat(account().getReservedBalance()).isEqualByComparingTo("100.00");
    }

    @Test
    void unknownReversalIsAcceptedAndBlocksLateAuthorizationWithoutFinancialEffect() {
        UUID transactionId = UUID.randomUUID();

        OperationResponse response = reversalService.reverse(request(transactionId, ReversalReason.TIMEOUT));

        assertThat(response.result()).isEqualTo("NOTHING_TO_REVERSE");
        assertThat(response.transactionStatus()).isEqualTo("ANNULEE");
        assertThat(recordRepository.findByTransactionId(transactionId)).isEmpty();
        assertThat(account().getBalance()).isEqualByComparingTo("1000.00");
        assertThat(account().getReservedBalance()).isEqualByComparingTo("0.00");

        var lateAuthorization = authorizationService.authorize(authorizationRequest(transactionId, AuthorizationChannel.POS));

        assertThat(lateAuthorization.status()).isEqualTo("REFUSEE");
        assertThat(lateAuthorization.declineCode()).isEqualTo("BANQUE_INDISPONIBLE");
        assertThat(account().getReservedBalance()).isEqualByComparingTo("0.00");
        assertThat(authorizationService.getState(transactionId).status()).isEqualTo("REFUSEE");
    }

    @Test
    void reversalOfCapturedTransactionDoesNotReleaseOrDebitAnything() {
        UUID transactionId = authorize(AuthorizationChannel.POS);
        settlementService.capture(new CaptureRequest(transactionId, 6_000L));
        BigDecimal balanceBefore = account().getBalance();
        BigDecimal reservedBefore = account().getReservedBalance();

        assertThatThrownBy(() -> reversalService.reverse(request(transactionId, ReversalReason.TIMEOUT)))
                .isInstanceOf(InvalidTransactionStateException.class);

        assertThat(account().getBalance()).isEqualByComparingTo(balanceBefore);
        assertThat(account().getReservedBalance()).isEqualByComparingTo(reservedBefore);
        assertThat(authorizationService.getState(transactionId).status()).isEqualTo("CAPTUREE");
        assertThat(operationRepository.findByOperationTypeAndIdempotencyKey(OperationType.REVERSAL, transactionId))
                .isEmpty();
    }

    @Test
    void endpointEnforcesContractFieldsHeaderAndResponseShape() throws Exception {
        UUID transactionId = UUID.randomUUID();

        mockMvc.perform(post("/api/v1/reversals")
                        .header("X-Transaction-Id", transactionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + transactionId + "\",\"reason\":\"TIMEOUT\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.result").value("NOTHING_TO_REVERSE"))
                .andExpect(jsonPath("$.transactionStatus").value("ANNULEE"))
                .andExpect(jsonPath("$.respondedAt").exists());

        UUID mismatch = UUID.randomUUID();
        mockMvc.perform(post("/api/v1/reversals")
                        .header("X-Transaction-Id", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + mismatch + "\",\"reason\":\"TIMEOUT\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        mockMvc.perform(post("/api/v1/reversals")
                        .header("X-Transaction-Id", transactionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"transactionId\":\"" + transactionId + "\",\"reason\":\"UNKNOWN\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    private UUID authorize(AuthorizationChannel channel) {
        UUID transactionId = UUID.randomUUID();
        var response = authorizationService.authorize(authorizationRequest(transactionId, channel));
        assertThat(response.status()).isEqualTo(channel == AuthorizationChannel.POS ? "AUTORISEE" : "EN_ATTENTE");
        return transactionId;
    }

    private AuthorizationRequest authorizationRequest(UUID transactionId, AuthorizationChannel channel) {
        String cvv = channel == AuthorizationChannel.ECOMMERCE
                ? cardHasher.deriveCvv(PAN, card.getExpiryMonth(), card.getExpiryYear())
                : null;
        return new AuthorizationRequest(
                transactionId,
                PAN,
                card.getExpiryMonth(),
                card.getExpiryYear(),
                cvv,
                10_000L,
                "MAD",
                channel,
                "M-REVERSAL",
                "MA",
                Instant.now());
    }

    private ReversalRequest request(UUID transactionId, ReversalReason reason) {
        return new ReversalRequest(transactionId, reason);
    }

    private Account account() {
        return accountRepository.findById(account.getId()).orElseThrow();
    }
}
