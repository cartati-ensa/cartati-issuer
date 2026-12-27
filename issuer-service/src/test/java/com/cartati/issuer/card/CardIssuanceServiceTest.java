package com.cartati.issuer.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.exception.AccountNotActiveException;
import com.cartati.issuer.exception.AccountNotFoundException;
import com.cartati.issuer.exception.InvalidLimitsException;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.ZoneOffset;
import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.slf4j.LoggerFactory;

@SpringBootTest
@Transactional // chaque test est annulé à la fin : la base reste propre
class CardIssuanceServiceTest {

    @Autowired
    private CardIssuanceService service;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private CardRepository cardRepository;
    @Autowired
    private CardHasher cardHasher;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private Account activeAccount;

    @BeforeEach
    void setUp() {
        activeAccount = accountRepository.save(new Account(
                "ACC-TEST-001", "Test Holder", new BigDecimal("1000.00"), BigDecimal.ZERO, "MAD", AccountStatus.ACTIVE));
    }

    private IssueCardRequest debitRequest() {
        return new IssueCardRequest("ACC-TEST-001", CardType.DEBIT, 50_000L, 300_000L);
    }

    @Test
    void issueCard_creeUneCarteActive_avecPanLuhnValideEtBin() {
        IssuedCardResponse response = service.issueCard(debitRequest());

        assertTrue(response.pan().startsWith("400000"));
        assertTrue(CardNumberGenerator.isValid(response.pan()));
        assertEquals(3, response.cvv().length());
        assertEquals(CardStatus.ACTIVE, response.status());
        assertTrue(YearMonth.of(response.expiryYear(), response.expiryMonth())
                .isAfter(YearMonth.now(ZoneOffset.UTC)));

        Card saved = cardRepository.findByCardToken(response.cardToken()).orElseThrow();
        assertEquals(activeAccount.getId(), saved.getAccount().getId());
        assertEquals(0, new BigDecimal("500.00").compareTo(saved.getDailyLimit()));
        assertEquals(0, new BigDecimal("3000.00").compareTo(saved.getMonthlyLimit()));
    }

    @Test
    void issueCard_neStockePasLeCvvEtNeStockePasLePanEnClair() {
        IssuedCardResponse response = service.issueCard(debitRequest());
        Card saved = cardRepository.findByCardToken(response.cardToken()).orElseThrow();

        assertNotEquals(response.pan(), saved.getPanHash());
        assertEquals(
                0,
                jdbcTemplate.queryForObject(
                        """
                        SELECT COUNT(*)
                        FROM INFORMATION_SCHEMA.COLUMNS
                        WHERE TABLE_NAME = 'CARDS' AND COLUMN_NAME = 'CVV_HASH'
                        """,
                        Integer.class));
        assertFalse(saved.getMaskedPan().contains(response.pan()));
        assertTrue(saved.getMaskedPan().endsWith(response.pan().substring(12)));
        assertEquals(response.pan().substring(0, 6) + "******" + response.pan().substring(12),
                saved.getMaskedPan());
    }

    @Test
    void issueCard_cvvRecalculableALAutorisation() {
        IssuedCardResponse response = service.issueCard(debitRequest());

        assertEquals(cardHasher.deriveCvv(response.pan(), response.expiryMonth(), response.expiryYear()),
                response.cvv());
        assertTrue(cardHasher.cvvMatches(response.pan(), response.expiryMonth(), response.expiryYear(),
                response.cvv()));
    }

    @Test
    void issueCard_neJournaliseNiPanNiCvv() {
        Logger logger = (Logger) LoggerFactory.getLogger(CardIssuanceService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            service.issueCard(debitRequest());
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }

        assertThat(appender.list).hasSize(1);
        assertThat(appender.list.getFirst().getFormattedMessage())
                .matches("Carte émise : cardToken=[0-9a-f-]+ maskedPan=[0-9]{6}\\*{6}[0-9]{4} accountId=[0-9]+");
    }

    @Test
    void issueCard_laCartePeutEtreRetrouveeParEmpreinteDuPan() {
        IssuedCardResponse response = service.issueCard(debitRequest());

        Card found = cardRepository.findByPanHash(cardHasher.hashPan(response.pan())).orElseThrow();
        assertEquals(response.cardToken(), found.getCardToken());
    }

    @Test
    void issueCard_deuxCartes_ontDesNumerosEtTokensDifferents() {
        IssuedCardResponse first = service.issueCard(debitRequest());
        IssuedCardResponse second = service.issueCard(debitRequest());

        assertNotEquals(first.pan(), second.pan());
        assertNotEquals(first.cardToken(), second.cardToken());
    }

    @Test
    void issueCard_compteInconnu_leveAccountNotFound() {
        IssueCardRequest request = new IssueCardRequest("INCONNU", CardType.DEBIT, 50_000L, 300_000L);
        assertThrows(AccountNotFoundException.class, () -> service.issueCard(request));
    }

    @Test
    void issueCard_compteBloque_leveAccountNotActive() {
        activeAccount.setStatus(AccountStatus.BLOCKED);
        accountRepository.save(activeAccount);

        assertThrows(AccountNotActiveException.class, () -> service.issueCard(debitRequest()));
    }

    @Test
    void issueCard_plafondJournalierSuperieurAuMensuel_leveInvalidLimits() {
        IssueCardRequest request = new IssueCardRequest("ACC-TEST-001", CardType.DEBIT, 400_000L, 300_000L);
        assertThrows(InvalidLimitsException.class, () -> service.issueCard(request));
    }

    @Test
    void issueCard_cartePrepayee_estEmiseAvecSoldeNul() {

        IssueCardRequest request = new IssueCardRequest(
                "ACC-TEST-001",
                CardType.PREPAID,
                50_000L,
                300_000L);

        IssuedCardResponse response = service.issueCard(request);

        cardRepository.flush();

        Card saved = cardRepository
                .findByCardToken(response.cardToken())
                .orElseThrow();

        // Vérification du type et du statut
        assertEquals(CardType.PREPAID, response.cardType());
        assertEquals(CardStatus.ACTIVE, response.status());
        assertTrue(saved.isPrepaid());

        // Vérification des soldes
        assertThat(saved.getPrepaidBalance()).isZero();
        assertThat(saved.getPrepaidReservedBalance()).isZero();
        assertThat(saved.getAvailablePrepaidBalance()).isZero();

        // Niveau initial
        assertEquals(PrepaidLevel.ANONYMOUS,
                saved.getPrepaidLevel());

        // Vérification du PAN
        assertTrue(CardNumberGenerator.isValid(response.pan()));

        // L'émission ne débite pas le compte bancaire
        assertThat(activeAccount.getBalance())
                .isEqualByComparingTo("1000.00");
        assertThat(activeAccount.getReservedBalance()).isZero();
    }
    @Test
    void issueCard_carteDebit_nePossedePasDeSoldePrepaye() {

        IssuedCardResponse response =
                service.issueCard(debitRequest());

        Card saved = cardRepository
                .findByCardToken(response.cardToken())
                .orElseThrow();

        assertFalse(saved.isPrepaid());
        assertThat(saved.getPrepaidBalance()).isNull();
        assertThat(saved.getPrepaidReservedBalance()).isNull();
        assertThat(saved.getPrepaidLevel()).isNull();
    }
}