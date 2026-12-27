package com.cartati.issuer.settlement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.authorization.AuthorizationChannel;
import com.cartati.issuer.authorization.AuthorizationRequest;
import com.cartati.issuer.authorization.AuthorizationService;
import com.cartati.issuer.authorization.InvalidTransactionStateException;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardIssuanceService;
import com.cartati.issuer.card.CardRepository;
import com.cartati.issuer.card.CardStatus;
import com.cartati.issuer.card.CardType;
import com.cartati.issuer.card.IssueCardRequest;
import com.cartati.issuer.card.IssuedCardResponse;
import com.cartati.issuer.card.PrepaidTopUpRequest;
import com.cartati.issuer.card.PrepaidTopUpService;
import com.cartati.issuer.card.PrepaidClosureService;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import com.cartati.issuer.security.TestJwt;
import com.cartati.issuer.account.AccountService;
import com.cartati.issuer.account.LinkOwnerRequest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.http.HttpHeaders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

/**
 * CFL-52 : capture et remboursement des cartes prépayées.
 */
@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:cfl52_settlement;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "cartati.issuer.prepaid.anonymous-max-balance-cents=30000",
        "cartati.issuer.prepaid.verified-max-balance-cents=2000000"
})
@AutoConfigureMockMvc
@TestPropertySource(properties = "bankati.jwt.secret=" + TestJwt.SECRET)
class PrepaidSettlementTest {

    @Autowired
    private AccountRepository accounts;

    @Autowired
    private CardRepository cards;

    @Autowired
    private CardIssuanceService issuance;

    @Autowired
    private AccountService accountService;

    @Autowired
    private PrepaidTopUpService topUps;

    @Autowired
    private AuthorizationService authorizations;
    @Autowired
    private PrepaidClosureService closureService;
    @Autowired
    private SettlementService settlement;

    @Autowired
    private MockMvc mockMvc;

    private static final String CLOSE_URL =
            "/api/v1/cardholder/cards/{cardToken}/close";

    private UUID ownerId;
    private Long accountId;
    private IssuedCardResponse issued;

    @BeforeEach
    void setUp() {
        ownerId = UUID.randomUUID();
        String number = "ACC-" + UUID.randomUUID();

        Account account = new Account(
                number,
                "Test CFL-52",
                new BigDecimal("1000.00"),
                new BigDecimal("100.00"),
                "MAD",
                AccountStatus.ACTIVE
        );

        account.setOwnerUserId(ownerId);
        accountId = accounts.saveAndFlush(account).getId();

        issued = issuance.issueCard(
                new IssueCardRequest(
                        number,
                        CardType.PREPAID,
                        50_000L,
                        300_000L
                )
        );

        topUp(30_000L);

        assertBalances("300.00", "0.00", "700.00");
    }

    // 1. Capture sans double débit
    @Test
    void captureDebitsOnlyTheCardAndReplayDoesNotDebitAgain() {

        UUID id = authorize100();

        assertBalances("300.00", "100.00", "700.00");

        CaptureRequest request = new CaptureRequest(id, 10_000L);

        var first = settlement.capture(request);

        assertThat(first.result()).isEqualTo("SUCCESS");
        assertThat(first.transactionStatus()).isEqualTo("CAPTUREE");

        assertBalances("200.00", "0.00", "700.00");

        // Rejeu de la même capture
        assertThat(settlement.capture(request)).isEqualTo(first);

        assertBalances("200.00", "0.00", "700.00");
    }

    // 2. Capture partielle avec plusieurs réservations
    @Test
    void partialCaptureReleasesOnlyTheTargetReservation() {

        UUID first = authorize100();
        UUID second = authorize100();

        assertBalances("300.00", "200.00", "700.00");

        var captured = settlement.capture(
                new CaptureRequest(first, 6_000L)
        );

        assertThat(captured.capturedAmountCents()).isEqualTo(6_000L);

        // Les 40 MAD non capturés sont libérés.
        // Les 100 MAD du deuxième paiement restent réservés.
        assertBalances("240.00", "100.00", "700.00");

        settlement.capture(new CaptureRequest(second, 10_000L));

        assertBalances("140.00", "0.00", "700.00");
    }

    // 3. Remboursement partiel puis intégral
    @Test
    void partialAndFullRefundsCreditOnlyTheCardAndReplayIsSafe() {

        UUID id = capture100();

        RefundRequest request = new RefundRequest(
                UUID.randomUUID(), id, 4_000L, null
        );

        var first = settlement.refund(request);

        assertThat(first.transactionStatus()).isEqualTo("CAPTUREE");
        assertThat(first.refundedAmountCents()).isEqualTo(4_000L);

        assertBalances("240.00", "0.00", "700.00");

        var last = settlement.refund(
                new RefundRequest(
                        UUID.randomUUID(), id, 6_000L, null
                )
        );

        assertThat(last.transactionStatus()).isEqualTo("REMBOURSEE");
        assertThat(last.refundedAmountCents()).isEqualTo(10_000L);

        assertBalances("300.00", "0.00", "700.00");

        // Aucun double crédit en cas de rejeu.
        assertThat(settlement.refund(request)).isEqualTo(first);

        assertBalances("300.00", "0.00", "700.00");
    }

    // 4. Remboursement supérieur au montant capturé
    @Test
    void cumulativeRefundCannotExceedCapturedAmount() {

        UUID id = capture100();

        settlement.refund(
                new RefundRequest(
                        UUID.randomUUID(), id, 4_000L, null
                )
        );

        RefundRequest excess = new RefundRequest(
                UUID.randomUUID(), id, 6_001L, null
        );

        assertThatThrownBy(() -> settlement.refund(excess))
                .isInstanceOf(AmountExceededException.class);

        assertBalances("240.00", "0.00", "700.00");

        var remaining = settlement.refund(
                new RefundRequest(
                        UUID.randomUUID(), id, 6_000L, null
                )
        );

        assertThat(remaining.transactionStatus())
                .isEqualTo("REMBOURSEE");

        assertBalances("300.00", "0.00", "700.00");
    }

    // 5. CFL-73 : remboursement au-delà du plafond, après une recharge
    @Test
    void refundAbovePrepaidCeilingIsAcceptedButTopUpsStayLimited() {

        UUID id = capture100();

        topUp(10_000L);

        assertBalances("300.00", "0.00", "600.00");

        var refund = settlement.refund(
                new RefundRequest(
                        UUID.randomUUID(), id, 10_000L, null
                )
        );

        assertThat(refund.transactionStatus())
                .isEqualTo("REMBOURSEE");

        assertBalances("400.00", "0.00", "600.00");

        // Le plafond protège toujours les recharges.
        assertThatThrownBy(() -> topUp(1L))
                .isInstanceOf(ResponseStatusException.class);

        assertBalances("400.00", "0.00", "600.00");
    }

    // 6. Remboursement d'une carte bloquée
    @Test
    void refundOnBlockedCardDoesNotReactivateIt() {

        UUID id = capture100();

        Card card = reloadCard();

        card.blockForLoss();
        cards.saveAndFlush(card);

        var refund = settlement.refund(
                new RefundRequest(
                        UUID.randomUUID(), id, 10_000L, null
                )
        );

        assertThat(refund.transactionStatus())
                .isEqualTo("REMBOURSEE");

        assertThat(reloadCard().getStatus())
                .isEqualTo(CardStatus.BLOCKED);

        assertBalances("300.00", "0.00", "700.00");
    }

    // Méthodes utilitaires

    private void topUp(long cents) {

        topUps.topUp(
                issued.cardToken(),
                ownerId,
                new PrepaidTopUpRequest(UUID.randomUUID(), cents)
        );
    }

    private UUID authorize100() {

        UUID id = UUID.randomUUID();

        var response = authorizations.authorize(
                new AuthorizationRequest(
                        id,
                        issued.pan(),
                        issued.expiryMonth(),
                        issued.expiryYear(),
                        null,
                        10_000L,
                        "MAD",
                        AuthorizationChannel.POS,
                        "M-CFL52",
                        "MA",
                        Instant.now()
                )
        );

        assertThat(response.status()).isEqualTo("AUTORISEE");

        return id;
    }

    private UUID capture100() {

        UUID id = authorize100();

        var capture = settlement.capture(
                new CaptureRequest(id, 10_000L)
        );

        assertThat(capture.transactionStatus())
                .isEqualTo("CAPTUREE");

        assertBalances("200.00", "0.00", "700.00");

        return id;
    }

    private Card reloadCard() {

        return cards.findByCardToken(issued.cardToken())
                .orElseThrow();
    }

    private void assertBalances(
            String total,
            String reserved,
            String bankBalance) {

        Card card = reloadCard();

        Account account = accounts.findById(accountId)
                .orElseThrow();

        assertThat(card.getPrepaidBalance())
                .as("Solde carte")
                .isEqualByComparingTo(total);

        assertThat(card.getPrepaidReservedBalance())
                .as("Réservé carte")
                .isEqualByComparingTo(reserved);

        assertThat(card.getAvailablePrepaidBalance())
                .as("Disponible carte")
                .isEqualByComparingTo(
                        new BigDecimal(total)
                                .subtract(new BigDecimal(reserved))
                );

        assertThat(account.getBalance())
                .as("Solde compte")
                .isEqualByComparingTo(bankBalance);

        assertThat(account.getReservedBalance())
                .as("Réservé compte")
                .isEqualByComparingTo("100.00");



    }
    // CFL-52 : clôture avec restitution intégrale du solde
    @Test
    void closePrepaidRefundsEntireBalance() {

        CardStatus status = closureService.close(
                issued.cardToken(), ownerId
        );

        assertThat(status).isEqualTo(CardStatus.CANCELLED);

        assertThat(reloadCard().getStatus())
                .isEqualTo(CardStatus.CANCELLED);

        assertBalances("0.00", "0.00", "1000.00");
    }

    // Une deuxième clôture ne rembourse pas deux fois
    @Test
    void closePrepaidTwiceDoesNotRefundTwice() {

        closureService.close(issued.cardToken(), ownerId);

        closureService.close(issued.cardToken(), ownerId);

        assertBalances("0.00", "0.00", "1000.00");

        assertThat(reloadCard().getStatus())
                .isEqualTo(CardStatus.CANCELLED);
    }

    // Clôture après un paiement de 100 MAD
    @Test
    void closePrepaidRefundsOnlyRemainingBalance() {

        capture100();

        assertBalances("200.00", "0.00", "700.00");

        closureService.close(issued.cardToken(), ownerId);

        assertBalances("0.00", "0.00", "900.00");

        assertThat(reloadCard().getStatus())
                .isEqualTo(CardStatus.CANCELLED);
    }

    // CFL-74 : remboursement après la clôture, l'argent va sur le compte lié
    @Test
    void refundAfterClosureGoesToTheLinkedAccountOnce() {

        UUID id = capture100();

        closureService.close(issued.cardToken(), ownerId);

        assertBalances("0.00", "0.00", "900.00");

        RefundRequest request = new RefundRequest(
                UUID.randomUUID(), id, 10_000L, null
        );

        var refund = settlement.refund(request);

        assertThat(refund.transactionStatus())
                .isEqualTo("REMBOURSEE");

        assertBalances("0.00", "0.00", "1000.00");

        assertThat(settlement.refund(request)).isEqualTo(refund);

        assertBalances("0.00", "0.00", "1000.00");

        assertThat(reloadCard().getStatus())
                .isEqualTo(CardStatus.CANCELLED);
    }

    // Refus si une autorisation est encore en cours
    @Test
    void cannotClosePrepaidWithPendingReservation() {

        authorize100();

        assertBalances("300.00", "100.00", "700.00");

        assertThatThrownBy(() ->
                closureService.close(issued.cardToken(), ownerId))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode())
                                .isEqualTo(HttpStatus.CONFLICT)
                );

        assertBalances("300.00", "100.00", "700.00");

        assertThat(reloadCard().getStatus())
                .isEqualTo(CardStatus.ACTIVE);
    }

    // Refus si le demandeur n'est pas le propriétaire
    @Test
    void cannotCloseAnotherUsersPrepaidCard() {

        UUID otherUserId = UUID.randomUUID();

        assertThatThrownBy(() ->
                closureService.close(issued.cardToken(), otherUserId))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode())
                                .isEqualTo(HttpStatus.NOT_FOUND)
                );

        assertBalances("300.00", "0.00", "700.00");

        assertThat(reloadCard().getStatus())
                .isEqualTo(CardStatus.ACTIVE);
    }

    // Refus sans authentification
    @Test
    void cannotClosePrepaidWithoutAuthentication() {

        assertThatThrownBy(() ->
                closureService.close(issued.cardToken(), null))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode())
                                .isEqualTo(HttpStatus.UNAUTHORIZED)
                );

        assertBalances("300.00", "0.00", "700.00");
    }

    // Clôture d'une carte bloquée
    @Test
    void canCloseBlockedPrepaidCard() {

        Card card = reloadCard();

        card.blockForLoss();

        cards.saveAndFlush(card);

        closureService.close(issued.cardToken(), ownerId);

        assertThat(reloadCard().getStatus())
                .isEqualTo(CardStatus.CANCELLED);

        assertBalances("0.00", "0.00", "1000.00");
    }

    // Clôture d'une carte expirée
    @Test
    void canCloseExpiredPrepaidCard() {

        Card card = reloadCard();

        card.setStatus(CardStatus.EXPIRED);

        cards.saveAndFlush(card);

        closureService.close(issued.cardToken(), ownerId);

        assertThat(reloadCard().getStatus())
                .isEqualTo(CardStatus.CANCELLED);

        assertBalances("0.00", "0.00", "1000.00");
    }

    // Refus si le compte bancaire est bloqué
    @Test
    void cannotClosePrepaidWhenAccountIsBlocked() {

        Account account = accounts.findById(accountId)
                .orElseThrow();

        account.setStatus(AccountStatus.BLOCKED);

        accounts.saveAndFlush(account);

        assertThatThrownBy(() ->
                closureService.close(issued.cardToken(), ownerId))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode())
                                .isEqualTo(HttpStatus.CONFLICT)
                );

        assertBalances("300.00", "0.00", "700.00");

        assertThat(reloadCard().getStatus())
                .isEqualTo(CardStatus.ACTIVE);
    }
    // 1. Clôture réussie avec un JWT valide
    @Test
    void closeEndpointSuccessfully() throws Exception {

        mockMvc.perform(post(CLOSE_URL, issued.cardToken())
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("CLIENT", ownerId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.cardToken")
                        .value(issued.cardToken()))
                .andExpect(header().string(
                        HttpHeaders.CACHE_CONTROL, "no-store"));

        assertBalances("0.00", "0.00", "1000.00");
    }

    // 2. JWT absent
    @Test
    void closeEndpointRejectsMissingJwt() throws Exception {

        mockMvc.perform(post(CLOSE_URL, issued.cardToken()))
                .andExpect(status().isUnauthorized());

        assertBalances("300.00", "0.00", "700.00");
    }

    // 3. JWT invalide
    @Test
    void closeEndpointRejectsInvalidJwt() throws Exception {

        mockMvc.perform(post(CLOSE_URL, issued.cardToken())
                        .header(HttpHeaders.AUTHORIZATION,
                                "Bearer invalid-token"))
                .andExpect(status().isUnauthorized());

        assertBalances("300.00", "0.00", "700.00");
    }

    // 4. Rôle AGENT interdit
    @Test
    void closeEndpointRejectsAgent() throws Exception {

        mockMvc.perform(post(CLOSE_URL, issued.cardToken())
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("AGENT", ownerId)))
                .andExpect(status().isForbidden());

        assertBalances("300.00", "0.00", "700.00");
    }

    // 5. Rôle ADMIN interdit
    @Test
    void closeEndpointRejectsAdmin() throws Exception {

        mockMvc.perform(post(CLOSE_URL, issued.cardToken())
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("ADMIN", ownerId)))
                .andExpect(status().isForbidden());

        assertBalances("300.00", "0.00", "700.00");
    }

    // 6. Carte appartenant à un autre client
    @Test
    void closeEndpointRejectsAnotherOwner() throws Exception {

        UUID otherUser = UUID.randomUUID();

        mockMvc.perform(post(CLOSE_URL, issued.cardToken())
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("CLIENT", otherUser)))
                .andExpect(status().isNotFound());

        assertBalances("300.00", "0.00", "700.00");

        assertThat(reloadCard().getStatus())
                .isEqualTo(CardStatus.ACTIVE);
    }

    // 7. Carte inconnue
    @Test
    void closeEndpointRejectsUnknownCard() throws Exception {

        mockMvc.perform(post(CLOSE_URL, UUID.randomUUID().toString())
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("CLIENT", ownerId)))
                .andExpect(status().isNotFound());

        assertBalances("300.00", "0.00", "700.00");
    }

    // 8. Paiement en attente
    @Test
    void closeEndpointRejectsPendingPayment() throws Exception {

        authorize100();

        mockMvc.perform(post(CLOSE_URL, issued.cardToken())
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("CLIENT", ownerId)))
                .andExpect(status().isConflict());

        assertBalances("300.00", "100.00", "700.00");

        assertThat(reloadCard().getStatus())
                .isEqualTo(CardStatus.ACTIVE);
    }

    // 9. Double demande de clôture
    @Test
    void closeEndpointIsIdempotent() throws Exception {

        String jwt = TestJwt.bearer("CLIENT", ownerId);

        mockMvc.perform(post(CLOSE_URL, issued.cardToken())
                        .header(HttpHeaders.AUTHORIZATION, jwt))
                .andExpect(status().isOk());

        mockMvc.perform(post(CLOSE_URL, issued.cardToken())
                        .header(HttpHeaders.AUTHORIZATION, jwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"));

        // Le compte bancaire est remboursé une seule fois
        assertBalances("0.00", "0.00", "1000.00");
    }

    // 1. Interdire le changement de propriétaire
// lorsqu'une carte prépayée est active
    @Test
    void cannotChangeOwnerWithActivePrepaidCard() {

        UUID newOwner = UUID.randomUUID();

        assertThatThrownBy(() ->
                accountService.linkOwner(
                        issued.accountNumber(),
                        new LinkOwnerRequest(newOwner)))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode())
                                .isEqualTo(HttpStatus.CONFLICT)
                );

        Account account = accounts.findById(accountId)
                .orElseThrow();

        assertThat(account.getOwnerUserId()).isEqualTo(ownerId);

        assertBalances("300.00", "0.00", "700.00");
    }

    // 2. Interdire le changement même si la carte est bloquée
    @Test
    void cannotChangeOwnerWithBlockedPrepaidCard() {

        Card card = reloadCard();

        card.blockForLoss();
        cards.saveAndFlush(card);

        assertThatThrownBy(() ->
                accountService.linkOwner(
                        issued.accountNumber(),
                        new LinkOwnerRequest(UUID.randomUUID())))
                .isInstanceOfSatisfying(
                        ResponseStatusException.class,
                        ex -> assertThat(ex.getStatusCode())
                                .isEqualTo(HttpStatus.CONFLICT)
                );

        Account account = accounts.findById(accountId)
                .orElseThrow();

        assertThat(account.getOwnerUserId()).isEqualTo(ownerId);

        assertBalances("300.00", "0.00", "700.00");
    }

    // 3. Autoriser le rattachement au même propriétaire
    @Test
    void canLinkSameOwnerWithActivePrepaidCard() {

        accountService.linkOwner(
                issued.accountNumber(),
                new LinkOwnerRequest(ownerId)
        );

        Account account = accounts.findById(accountId)
                .orElseThrow();

        assertThat(account.getOwnerUserId()).isEqualTo(ownerId);

        assertBalances("300.00", "0.00", "700.00");
    }

    // 4. Autoriser le changement après clôture
    @Test
    void canChangeOwnerAfterPrepaidCardClosure() {

        closureService.close(issued.cardToken(), ownerId);

        UUID newOwner = UUID.randomUUID();

        accountService.linkOwner(
                issued.accountNumber(),
                new LinkOwnerRequest(newOwner)
        );

        Account account = accounts.findById(accountId)
                .orElseThrow();

        assertThat(account.getOwnerUserId()).isEqualTo(newOwner);

        assertThat(reloadCard().getStatus())
                .isEqualTo(CardStatus.CANCELLED);

        assertBalances("0.00", "0.00", "1000.00");
    }
}