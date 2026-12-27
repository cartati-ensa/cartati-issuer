package com.cartati.issuer.authorization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import com.cartati.issuer.card.CardIssuanceService;
import com.cartati.issuer.card.IssueCardRequest;
import com.cartati.issuer.card.IssuedCardResponse;
import com.cartati.issuer.card.PrepaidTopUpRequest;
import com.cartati.issuer.card.PrepaidTopUpService;
import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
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
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import com.cartati.issuer.card.CardBlockingService;
import com.cartati.issuer.card.CardBlockingEventRepository;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

@SpringBootTest
@AutoConfigureMockMvc
class AuthorizationServiceTest {

    private static final String PAN = "4000001234567890";
    private static final String CVV = "123";
    private static final String ACCOUNT_NUMBER = "ACC-AUTH-TEST";

    @Autowired
    private CardIssuanceService issuanceService;

    @Autowired
    private PrepaidTopUpService topUpService;

    @Autowired
    private CardBlockingService cardBlockingService;

    @Autowired
    private CardBlockingEventRepository cardBlockingEventRepository;

    @Autowired
    private AuthorizationService authorizationService;

    @Autowired
    private AuthorizationRecordRepository authorizationRecordRepository;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private CardHasher cardHasher;

    @Autowired
    private AuthorizationRequestFingerprinter fingerprinter;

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
        cardBlockingEventRepository.deleteAllInBatch();
        authorizationRecordRepository.deleteAllInBatch();
        cardRepository.deleteAllInBatch();
        accountRepository.deleteAllInBatch();

        account = accountRepository.saveAndFlush(new Account(
                ACCOUNT_NUMBER,
                "Authorization Test",
                new BigDecimal("100.00"),
                BigDecimal.ZERO,
                "MAD",
                AccountStatus.ACTIVE));

        String cardToken = UUID.randomUUID().toString();
        YearMonth expiry = YearMonth.now(ZoneOffset.UTC).plusYears(2);
        card = new Card(
                cardToken,
                "400000******7890",
                expiry.getMonthValue(),
                expiry.getYear(),
                CardStatus.ACTIVE,
                CardType.DEBIT,
                account);
        card.setPanHash(cardHasher.hashPan(PAN));
        card.setDailyLimit(new BigDecimal("500.00"));
        card.setMonthlyLimit(new BigDecimal("3000.00"));
        card = cardRepository.saveAndFlush(card);
    }

    @Test
    void authorizesAndReservesFundsWithoutReducingBalance() {
        UUID transactionId = UUID.randomUUID();
        AuthorizationResponse response = authorizationService.authorize(request(transactionId, 7_000L));

        assertThat(response.status()).isEqualTo("AUTORISEE");
        assertThat(response.authorizationCode()).matches("[A-Z0-9]{6}");
        assertThat(response.authorizedAmountCents()).isEqualTo(7_000L);
        assertThat(response.maskedPan()).isEqualTo(card.getMaskedPan());

        Account reloaded = accountRepository.findById(account.getId()).orElseThrow();
        assertThat(reloaded.getBalance()).isEqualByComparingTo("100.00");
        assertThat(reloaded.getReservedBalance()).isEqualByComparingTo("70.00");
        assertThat(reloaded.getBalance().subtract(reloaded.getReservedBalance())).isEqualByComparingTo("30.00");
        assertThat(authorizationRecordRepository.findByTransactionId(transactionId).orElseThrow()
                        .getRequestFingerprint())
                .doesNotContain(PAN, CVV);
    }

    @Test
    void returnsOriginalResultForRepeatedTransactionIdWithoutReservingAgain() {
        UUID transactionId = UUID.randomUUID();
        AuthorizationRequest request = request(transactionId, 7_000L);
        double counterBefore = authorizationOutcomeCounter();
        long durationsBefore = authorizationDurationCount();

        AuthorizationResponse first = authorizationService.authorize(request);
        assertThat(authorizationOutcomeCounter()).isEqualTo(counterBefore + 1);
        assertThat(authorizationDurationCount()).isEqualTo(durationsBefore + 1);

        AuthorizationResponse retry = authorizationService.authorize(request);

        assertThat(retry).isEqualTo(first);
        assertThat(authorizationOutcomeCounter()).isEqualTo(counterBefore + 1);
        assertThat(authorizationDurationCount()).isEqualTo(durationsBefore + 2);
        assertThat(authorizationRecordRepository.count()).isEqualTo(1);
        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("70.00");
    }

    private double authorizationOutcomeCounter() {
        return meterRegistry.get("cartati_payment_operation_total")
                .tag("operation", "authorization")
                .tag("outcome", "approved")
                .counter()
                .count();
    }

    private long authorizationDurationCount() {
        return meterRegistry.get("cartati_payment_operation_duration_seconds")
                .tag("operation", "authorization")
                .timer()
                .count();
    }

    @Test
    void rejectsTransactionIdReusedWithDifferentPayload() throws Exception {
        UUID transactionId = UUID.randomUUID();
        AuthorizationRequest original = request(transactionId, 7_000L);
        authorizationService.authorize(original);

        mockMvc.perform(post("/api/v1/authorizations")
                        .header("X-Transaction-Id", transactionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request(transactionId, 6_000L))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"))
                .andExpect(jsonPath("$.transactionId").value(transactionId.toString()));

        assertThat(authorizationRecordRepository.count()).isEqualTo(1);
        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("70.00");
    }

    @Test
    void doesNotReplayLegacyRecordWhoseSensitiveFingerprintWasPurged() throws Exception {
        UUID transactionId = UUID.randomUUID();
        account.setReservedBalance(new BigDecimal("70.00"));
        accountRepository.saveAndFlush(account);
        AuthorizationRecord legacyRecord = new AuthorizationRecord(
                transactionId,
                null,
                new BigDecimal("70.00"),
                "MAD",
                Instant.now(),
                Instant.now(),
                card.getMaskedPan());
        legacyRecord.completeApproval("A1B2C3", card);
        authorizationRecordRepository.saveAndFlush(legacyRecord);

        mockMvc.perform(post("/api/v1/authorizations")
                        .header("X-Transaction-Id", transactionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request(transactionId, 7_000L))))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));

        assertThat(authorizationRecordRepository.count()).isEqualTo(1);
        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("70.00");
    }

    @Test
    void ecommerceRequestWithValidCvvEntersOtpPendingWithoutPersistingCvv() throws Exception {
        // CFL-48 : un paiement en ligne (ECOMMERCE) valide passe EN_ATTENTE (OTP requis),
        // les fonds sont réservés dès ce stade, et le CVV n'est toujours pas persisté.
        String validCvv = cardHasher.deriveCvv(PAN, card.getExpiryMonth(), card.getExpiryYear());
        AuthorizationRequest request = cvvRequest(AuthorizationChannel.ECOMMERCE, validCvv);

        mockMvc.perform(post("/api/v1/authorizations")
                        .header("X-Transaction-Id", request.transactionId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("EN_ATTENTE"))
                .andExpect(jsonPath("$.otpRequired").value(true))
                .andExpect(jsonPath("$.otpExpiresAt").isNotEmpty())
                .andExpect(jsonPath("$.authorizationCode").doesNotExist())
                .andExpect(jsonPath("$.otp").doesNotExist());

        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("70.00");
        assertThat(request.toString()).doesNotContain(PAN, validCvv);
        assertThat(fingerprinter.fingerprint(request))
                .isEqualTo(fingerprinter.fingerprint(cvvRequest(request.transactionId(), AuthorizationChannel.ECOMMERCE,
                        null, request.requestedAt())));
    }

    @Test
    void refusesWrongCvvAsSuspectedFraudWithoutReservingFunds() throws Exception {
        String validCvv = cardHasher.deriveCvv(PAN, card.getExpiryMonth(), card.getExpiryYear());
        String wrongCvv = String.format("%03d", (Integer.parseInt(validCvv) + 1) % 1000);
        AuthorizationRequest request = cvvRequest(AuthorizationChannel.ECOMMERCE, wrongCvv);

        mockMvc.perform(post("/api/v1/authorizations")
                        .header("X-Transaction-Id", request.transactionId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.declineCode").value("SUSPICION_FRAUDE"));

        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void verifiesCvvWhenProvidedOnPos() {
        String validCvv = cardHasher.deriveCvv(PAN, card.getExpiryMonth(), card.getExpiryYear());

        AuthorizationResponse response = authorizationService.authorize(
                cvvRequest(AuthorizationChannel.POS, validCvv));

        assertThat(response.status()).isEqualTo("AUTORISEE");
    }

    @Test
    void rejectsEcommerceRequestWithoutCvv() throws Exception {
        AuthorizationRequest request = cvvRequest(AuthorizationChannel.ECOMMERCE, null);

        mockMvc.perform(post("/api/v1/authorizations")
                        .header("X-Transaction-Id", request.transactionId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request)))
                .andExpect(status().is4xxClientError());

        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("0.00");
    }

    private AuthorizationRequest cvvRequest(AuthorizationChannel channel, String cvv) {
        return cvvRequest(UUID.randomUUID(), channel, cvv, Instant.now());
    }

    private AuthorizationRequest cvvRequest(UUID transactionId, AuthorizationChannel channel, String cvv,
                                            Instant requestedAt) {
        return new AuthorizationRequest(
                transactionId,
                PAN,
                card.getExpiryMonth(),
                card.getExpiryYear(),
                cvv,
                7_000L,
                "MAD",
                channel,
                "M-TEST",
                "MA",
                requestedAt);
    }

    @Test
    void dailyLimitCountsCumulativeAuthorizedAmountsWithinUtcDay() {
        card.setDailyLimit(new BigDecimal("100.00"));
        cardRepository.saveAndFlush(card);
        saveAuthorizedRecord(new BigDecimal("40.00"), Instant.now());

        AuthorizationResponse response = authorizationService.authorize(request(UUID.randomUUID(), 7_000L));

        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("PLAFOND_DEPASSE");
        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void refusedAuthorizationsDoNotCountTowardDailyLimit() {
        card.setDailyLimit(new BigDecimal("50.00"));
        cardRepository.saveAndFlush(card);
        saveRefusedRecord(new BigDecimal("40.00"), Instant.now());

        AuthorizationResponse response = authorizationService.authorize(request(UUID.randomUUID(), 5_000L));

        assertThat(response.status()).isEqualTo("AUTORISEE");
        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("50.00");
    }

    @Test
    void dailyLimitExcludesAuthorizationImmediatelyBeforeUtcDayBoundary() {
        card.setDailyLimit(new BigDecimal("50.00"));
        cardRepository.saveAndFlush(card);
        Instant startOfToday = java.time.LocalDate.now(ZoneOffset.UTC)
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant();
        saveAuthorizedRecord(new BigDecimal("40.00"), startOfToday.minus(1, ChronoUnit.MICROS));

        AuthorizationResponse response = authorizationService.authorize(request(UUID.randomUUID(), 5_000L));

        assertThat(response.status()).isEqualTo("AUTORISEE");
        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("50.00");
    }

    @Test
    void monthlyLimitExcludesAuthorizationImmediatelyBeforeUtcMonthBoundary() {
        card.setMonthlyLimit(new BigDecimal("50.00"));
        cardRepository.saveAndFlush(card);
        Instant startOfMonth = YearMonth.now(ZoneOffset.UTC)
                .atDay(1)
                .atStartOfDay(ZoneOffset.UTC)
                .toInstant();
        saveAuthorizedRecord(new BigDecimal("40.00"), startOfMonth.minus(1, ChronoUnit.MICROS));

        AuthorizationResponse response = authorizationService.authorize(request(UUID.randomUUID(), 5_000L));

        assertThat(response.status()).isEqualTo("AUTORISEE");
        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("50.00");
    }

    @Test
    void monthlyLimitCountsCumulativeAuthorizedAmountsAndNullLimitsAreUnlimited() {
        card.setMonthlyLimit(new BigDecimal("100.00"));
        cardRepository.saveAndFlush(card);
        saveAuthorizedRecord(new BigDecimal("40.00"), Instant.now());

        AuthorizationResponse limited = authorizationService.authorize(request(UUID.randomUUID(), 7_000L));
        assertThat(limited.declineCode()).isEqualTo("PLAFOND_DEPASSE");

        card.setDailyLimit(null);
        card.setMonthlyLimit(null);
        cardRepository.saveAndFlush(card);
        AuthorizationResponse unlimited = authorizationService.authorize(request(UUID.randomUUID(), 7_000L));

        assertThat(unlimited.status()).isEqualTo("AUTORISEE");
        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("70.00");
    }

    @Test
    void refusesUnknownCardAsBlockedWithoutReservingFunds() throws Exception {
        cardRepository.delete(card);
        AuthorizationRequest request = request(UUID.randomUUID(), 7_000L);

        mockMvc.perform(post("/api/v1/authorizations")
                        .header("X-Transaction-Id", request.transactionId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.declineCode").value("CARTE_BLOQUEE"));

        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void refusesCancelledCardAsBlockedWithoutReservingFunds() throws Exception {
        card.setStatus(CardStatus.CANCELLED);
        cardRepository.saveAndFlush(card);
        AuthorizationRequest request = request(UUID.randomUUID(), 7_000L);

        mockMvc.perform(post("/api/v1/authorizations")
                        .header("X-Transaction-Id", request.transactionId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.declineCode").value("CARTE_BLOQUEE"));

        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void refusesInactiveAccountAsBlockedWithoutReservingFunds() throws Exception {
        account.setStatus(AccountStatus.BLOCKED);
        accountRepository.saveAndFlush(account);
        AuthorizationRequest request = request(UUID.randomUUID(), 7_000L);

        mockMvc.perform(post("/api/v1/authorizations")
                        .header("X-Transaction-Id", request.transactionId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUSEE"))
                .andExpect(jsonPath("$.declineCode").value("CARTE_BLOQUEE"));

        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void returnsExplicitTechnicalErrorForCurrencyMismatchWithoutReservingFunds() throws Exception {
        account.setCurrency("USD");
        accountRepository.saveAndFlush(account);
        AuthorizationRequest request = request(UUID.randomUUID(), 7_000L);

        mockMvc.perform(post("/api/v1/authorizations")
                        .header("X-Transaction-Id", request.transactionId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void doesNotUseDebitAccountBalanceForCreditCards()
            throws Exception {

        card.setCardType(CardType.CREDIT);
        cardRepository.saveAndFlush(card);

        assertFundingModelUnavailable();
    }

    private void assertFundingModelUnavailable() throws Exception {
        AuthorizationRequest request = request(UUID.randomUUID(), 7_000L);
        mockMvc.perform(post("/api/v1/authorizations")
                        .header("X-Transaction-Id", request.transactionId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request)))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("SERVICE_UNAVAILABLE"));

        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void refusesBlockedCardWithoutReservingFunds() {
        card.setStatus(CardStatus.BLOCKED);
        cardRepository.saveAndFlush(card);

        AuthorizationResponse response = authorizationService.authorize(request(UUID.randomUUID(), 7_000L));

        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("CARTE_BLOQUEE");
        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void refusesExpiredCardWithoutReservingFunds() {
        card.setExpiryMonth(1);
        card.setExpiryYear(2020);
        cardRepository.saveAndFlush(card);

        AuthorizationResponse response = authorizationService.authorize(request(
                UUID.randomUUID(),
                7_000L,
                1,
                2020));

        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("CARTE_EXPIREE");
        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void refusesInsufficientAvailableFundsWithoutReserving() {
        account.setReservedBalance(new BigDecimal("40.00"));
        accountRepository.saveAndFlush(account);

        AuthorizationResponse response = authorizationService.authorize(request(UUID.randomUUID(), 7_000L));

        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("SOLDE_INSUFFISANT");
        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("40.00");
    }

    @Test
    void refusesWhenDailyLimitWouldBeExceeded() {
        card.setDailyLimit(new BigDecimal("50.00"));
        cardRepository.saveAndFlush(card);

        AuthorizationResponse response = authorizationService.authorize(request(UUID.randomUUID(), 7_000L));

        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("PLAFOND_DEPASSE");
        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void refusesWhenMonthlyLimitWouldBeExceeded() {
        card.setMonthlyLimit(new BigDecimal("50.00"));
        cardRepository.saveAndFlush(card);

        AuthorizationResponse response = authorizationService.authorize(request(UUID.randomUUID(), 7_000L));

        assertThat(response.status()).isEqualTo("REFUSEE");
        assertThat(response.declineCode()).isEqualTo("PLAFOND_DEPASSE");
        assertThat(accountRepository.findById(account.getId()).orElseThrow().getReservedBalance())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void rejectsBodyAndHeaderTransactionIdMismatch() throws Exception {
        AuthorizationRequest request = request(UUID.randomUUID(), 7_000L);

        mockMvc.perform(post("/api/v1/authorizations")
                        .header("X-Transaction-Id", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json(request)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void rejectsInvalidAmountAtRequestValidation() throws Exception {
        UUID transactionId = UUID.randomUUID();
        String body = """
                {"transactionId":"%s","pan":"%s","expiryMonth":9,"expiryYear":2028,
                 "amountCents":0,"currency":"MAD","channel":"POS","merchantId":"M-1",
                 "requestedAt":"%s"}
                """.formatted(transactionId, PAN, Instant.now());

        mockMvc.perform(post("/api/v1/authorizations")
                        .header("X-Transaction-Id", transactionId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));

        assertThat(authorizationRecordRepository.count()).isZero();
    }

    private AuthorizationRequest request(UUID transactionId, long amountCents) {
        return request(transactionId, amountCents, card.getExpiryMonth(), card.getExpiryYear());
    }

    private AuthorizationRequest request(UUID transactionId, long amountCents, int month, int year) {
        return new AuthorizationRequest(
                transactionId,
                PAN,
                month,
                year,
                null,
                amountCents,
                "MAD",
                AuthorizationChannel.POS,
                "M-TEST",
                "MA",
                Instant.now());
    }

    private void saveAuthorizedRecord(BigDecimal amount, Instant respondedAt) {
        AuthorizationRecord record = new AuthorizationRecord(
                UUID.randomUUID(),
                "safe-test-fingerprint",
                amount,
                "MAD",
                respondedAt,
                respondedAt,
                card.getMaskedPan());
        record.completeApproval("A1B2C3", card);
        authorizationRecordRepository.saveAndFlush(record);
    }

    private void saveRefusedRecord(BigDecimal amount, Instant respondedAt) {
        AuthorizationRecord record = new AuthorizationRecord(
                UUID.randomUUID(),
                "safe-test-fingerprint",
                amount,
                "MAD",
                respondedAt,
                respondedAt,
                card.getMaskedPan());
        record.completeRefusal("CARTE_BLOQUEE", "Card is blocked", card);
        authorizationRecordRepository.saveAndFlush(record);
    }

    private String json(AuthorizationRequest request) throws Exception {
        return objectMapper.writeValueAsString(request);
    }

    @Test
    void refusesPaymentAfterCardBlockingAndPersistsAudit() {

        UUID ownerId = UUID.randomUUID();

        account.setOwnerUserId(ownerId);
        accountRepository.saveAndFlush(account);

        // 1. Bloquer la carte
        CardStatus result = cardBlockingService.blockForLoss(
                card.getCardToken(), ownerId);

        assertThat(result).isEqualTo(CardStatus.BLOCKED);

        // 2. Vérifier le statut en base
        Card reloadedCard = cardRepository.findById(card.getId())
                .orElseThrow();

        assertThat(reloadedCard.getStatus())
                .isEqualTo(CardStatus.BLOCKED);

        // 3. Effectuer une demande d'autorisation
        AuthorizationResponse response =
                authorizationService.authorize(
                        request(UUID.randomUUID(), 7_000L));

        // 4. Vérifier le refus du paiement
        assertThat(response.status())
                .isEqualTo("REFUSEE");

        assertThat(response.declineCode())
                .isEqualTo("CARTE_BLOQUEE");

        // 5. Vérifier qu'aucun montant n'est réservé
        assertThat(accountRepository.findById(account.getId())
                .orElseThrow().getReservedBalance())
                .isEqualByComparingTo("0.00");

        // 6. Vérifier la persistance de l'audit
        var events = cardBlockingEventRepository
                .findAllByCardId(card.getId());

        assertThat(events).hasSize(1);
        assertThat(events.get(0).getActorId())
                .isEqualTo(ownerId);
        assertThat(events.get(0).getPreviousStatus())
                .isEqualTo(CardStatus.ACTIVE);
        assertThat(events.get(0).getNewStatus())
                .isEqualTo(CardStatus.BLOCKED);
    }


    @Test
    void shouldPreventDuplicateConcurrentBlocking() throws Exception {

        UUID ownerId = UUID.randomUUID();

        account.setOwnerUserId(ownerId);
        accountRepository.saveAndFlush(account);

        String token = card.getCardToken();

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch start = new CountDownLatch(1);

        try {
            Future<CardStatus> first = executor.submit(() -> {
                start.await();
                return cardBlockingService.blockForLoss(token, ownerId);
            });

            Future<CardStatus> second = executor.submit(() -> {
                start.await();
                return cardBlockingService.blockForLoss(token, ownerId);
            });

            start.countDown();

            assertThat(first.get(10, TimeUnit.SECONDS))
                    .isEqualTo(CardStatus.BLOCKED);

            assertThat(second.get(10, TimeUnit.SECONDS))
                    .isEqualTo(CardStatus.BLOCKED);

            assertThat(cardRepository.findById(card.getId())
                    .orElseThrow().getStatus())
                    .isEqualTo(CardStatus.BLOCKED);

            assertThat(cardBlockingEventRepository
                    .findAllByCardId(card.getId()))
                    .hasSize(1);

        } finally {
            executor.shutdownNow();
        }
    }
    private IssuedCardResponse issuePrepaidCard(UUID ownerId) {

        account.setOwnerUserId(ownerId);
        accountRepository.saveAndFlush(account);

        return issuanceService.issueCard(
                new IssueCardRequest(
                        account.getAccountNumber(),
                        CardType.PREPAID,
                        50_000L,
                        300_000L));
    }

    private AuthorizationRequest prepaidRequest(
            IssuedCardResponse issued,
            UUID transactionId,
            long amountCents) {

        return new AuthorizationRequest(
                transactionId,
                issued.pan(),
                issued.expiryMonth(),
                issued.expiryYear(),
                null,
                amountCents,
                "MAD",
                AuthorizationChannel.POS,
                "M-TEST",
                "MA",
                Instant.now());
    }
    @Test
    void shouldAuthorizePrepaidUsingCardBalance() {

        UUID ownerId = UUID.randomUUID();

        IssuedCardResponse issued = issuePrepaidCard(ownerId);

        // Compte initial : 100 MAD
        // Recharge : 80 MAD
        topUpService.topUp(
                issued.cardToken(),
                ownerId,
                new PrepaidTopUpRequest(
                        UUID.randomUUID(), 8_000L));

        // Paiement : 50 MAD
        AuthorizationResponse response =
                authorizationService.authorize(
                        prepaidRequest(
                                issued,
                                UUID.randomUUID(),
                                5_000L));

        assertThat(response.status())
                .isEqualTo("AUTORISEE");

        Card saved = cardRepository
                .findByCardToken(issued.cardToken())
                .orElseThrow();

        assertThat(saved.getPrepaidBalance())
                .isEqualByComparingTo("80.00");

        assertThat(saved.getPrepaidReservedBalance())
                .isEqualByComparingTo("50.00");

        assertThat(saved.getAvailablePrepaidBalance())
                .isEqualByComparingTo("30.00");

        Account reloaded = accountRepository
                .findById(account.getId())
                .orElseThrow();

        assertThat(reloaded.getBalance())
                .isEqualByComparingTo("20.00");

        assertThat(reloaded.getReservedBalance()).isZero();
    }
    @Test
    void shouldRefusePrepaidWithoutUsingAccountBalance() {

        UUID ownerId = UUID.randomUUID();

        IssuedCardResponse issued = issuePrepaidCard(ownerId);

        // Carte vide, compte bancaire de 100 MAD
        AuthorizationResponse response =
                authorizationService.authorize(
                        prepaidRequest(
                                issued,
                                UUID.randomUUID(),
                                5_000L));

        assertThat(response.status())
                .isEqualTo("REFUSEE");

        assertThat(response.declineCode())
                .isEqualTo("SOLDE_INSUFFISANT");

        Card saved = cardRepository
                .findByCardToken(issued.cardToken())
                .orElseThrow();

        assertThat(saved.getPrepaidBalance()).isZero();
        assertThat(saved.getPrepaidReservedBalance()).isZero();

        Account reloaded = accountRepository
                .findById(account.getId())
                .orElseThrow();

        assertThat(reloaded.getBalance())
                .isEqualByComparingTo("100.00");

        assertThat(reloaded.getReservedBalance()).isZero();
    }
    @Test
    void shouldNotReservePrepaidBalanceTwice() {

        UUID ownerId = UUID.randomUUID();

        IssuedCardResponse issued = issuePrepaidCard(ownerId);

        topUpService.topUp(
                issued.cardToken(),
                ownerId,
                new PrepaidTopUpRequest(
                        UUID.randomUUID(), 8_000L));

        AuthorizationRequest request =
                prepaidRequest(
                        issued,
                        UUID.randomUUID(),
                        3_000L);

        AuthorizationResponse first =
                authorizationService.authorize(request);

        AuthorizationResponse second =
                authorizationService.authorize(request);

        assertThat(first.status()).isEqualTo("AUTORISEE");

        assertThat(second).isEqualTo(first);

        Card saved = cardRepository
                .findByCardToken(issued.cardToken())
                .orElseThrow();

        assertThat(saved.getPrepaidReservedBalance())
                .isEqualByComparingTo("30.00");

        assertThat(saved.getAvailablePrepaidBalance())
                .isEqualByComparingTo("50.00");
    }



}
