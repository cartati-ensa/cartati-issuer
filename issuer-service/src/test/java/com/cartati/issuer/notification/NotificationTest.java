package com.cartati.issuer.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.authorization.AuthorizationRecord;
import com.cartati.issuer.authorization.AuthorizationRecordRepository;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardRepository;
import com.cartati.issuer.card.CardStatus;
import com.cartati.issuer.card.CardType;
import com.cartati.issuer.security.TestJwt;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/** CFL-30 : du message Kafka du switch à l'application du porteur. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "bankati.jwt.secret=" + TestJwt.SECRET)
class NotificationTest {

    private static final UUID OWNER = UUID.randomUUID();
    private static final UUID PAYMENT = UUID.randomUUID();

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private CardRepository cardRepository;
    @Autowired
    private AuthorizationRecordRepository authorizations;
    @Autowired
    private CardholderNotificationRepository notifications;
    @Autowired
    private NotificationService service;

    private PaymentEventListener listener;

    @BeforeEach
    void setUp() {
        listener = new PaymentEventListener(service, objectMapper);
        Account account = new Account(
                "ACC-NEWS", "Holder", new BigDecimal("1000.00"), BigDecimal.ZERO, "MAD", AccountStatus.ACTIVE);
        account.setOwnerUserId(OWNER);
        account = accountRepository.saveAndFlush(account);
        Card card = new Card("carte-news", "400000******7899", 9, 2030, CardStatus.ACTIVE, CardType.DEBIT, account);
        card.setPanHash("empreinte-news");
        card = cardRepository.saveAndFlush(card);
        Instant now = Instant.parse("2026-12-30T10:15:30Z");
        AuthorizationRecord payment = new AuthorizationRecord(
                PAYMENT, "f".repeat(64), new BigDecimal("125.50"), "MAD", now, now, "400000******7899");
        payment.completeApproval("A1B2C3", card);
        authorizations.saveAndFlush(payment);
    }

    @Test
    void theOwnerReadsTheNewsAndNobodyElse() throws Exception {
        listener.consume(message(PAYMENT + ":AUTORISEE", "AUTORISEE", PAYMENT, 12550, "2026-12-30T10:15:31Z"));
        listener.consume(message("r1:REMBOURSEMENT", "REMBOURSEMENT", PAYMENT, 5000, "2026-12-30T11:00:00Z"));

        news(OWNER).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].type").value("REMBOURSEMENT"))
                .andExpect(jsonPath("$[0].amountCents").value(5000))
                .andExpect(jsonPath("$[1].type").value("AUTORISEE"))
                .andExpect(jsonPath("$[1].amountCents").value(12550))
                .andExpect(jsonPath("$[1].maskedPan").value("400000******7899"));
        news(UUID.randomUUID()).andExpect(status().isOk()).andExpect(jsonPath("$", hasSize(0)));
    }

    /** Kafka peut livrer deux fois le même message. */
    @Test
    void theSameMessageReceivedTwiceGivesOneNotification() {
        String message = message(PAYMENT + ":AUTORISEE", "AUTORISEE", PAYMENT, 12550, "2026-12-30T10:15:31Z");
        listener.consume(message);
        listener.consume(message);

        assertThat(notifications.count()).isEqualTo(1);
    }

    /** Un message inutilisable est ignoré : il ne doit pas bloquer les suivants. */
    @Test
    void unusableMessagesAreSkipped() {
        listener.consume("pas du JSON");
        listener.consume("{\"type\":\"AUTORISEE\"}");
        listener.consume(message("x:REFUSEE", "REFUSEE", UUID.randomUUID(), 100, "2026-12-30T10:15:31Z"));

        assertThat(notifications.count()).isZero();
    }

    private static String message(String eventId, String type, UUID transactionId, long amount, String at) {
        return """
                {"eventId":"%s","type":"%s","transactionId":"%s","declineCode":null,"amount":%d,"currency":"MAD",
                 "occurredAt":"%s"}""".formatted(eventId, type, transactionId, amount, at);
    }

    private ResultActions news(UUID user) throws Exception {
        return mockMvc.perform(get("/api/v1/cardholder/notifications")
                .header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT", user)));
    }
}
