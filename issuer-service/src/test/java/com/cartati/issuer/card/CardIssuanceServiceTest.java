package com.cartati.issuer.card;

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
import com.cartati.issuer.exception.UnsupportedCardTypeException;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.time.ZoneOffset;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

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
    void issueCard_neStockeJamaisPanNiCvvEnClair() {
        IssuedCardResponse response = service.issueCard(debitRequest());
        Card saved = cardRepository.findByCardToken(response.cardToken()).orElseThrow();

        assertNotEquals(response.cvv(), saved.getCvvHash());
        assertEquals(64, saved.getCvvHash().length());
        assertNotEquals(response.pan(), saved.getPanHash());
        assertFalse(saved.getMaskedPan().contains(response.pan()));
        assertTrue(saved.getMaskedPan().endsWith(response.pan().substring(12)));
        assertTrue(saved.getMaskedPan().startsWith("****"));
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
    void issueCard_cartePrepayee_estRefuseePourLinstant() {
        IssueCardRequest request = new IssueCardRequest("ACC-TEST-001", CardType.PREPAID, 50_000L, 300_000L);
        assertThrows(UnsupportedCardTypeException.class, () -> service.issueCard(request));
    }
}