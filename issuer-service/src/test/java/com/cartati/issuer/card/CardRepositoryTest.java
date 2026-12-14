package com.cartati.issuer.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

@DataJpaTest
class CardRepositoryTest {

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private EntityManager entityManager;

    @Test
    void savesAndRetrievesCardWithAccountAndEnums() {
        Account account = accountRepository.saveAndFlush(account("ACC-CARD-1"));
        Card card = card("token-1001", account);

        Card saved = cardRepository.saveAndFlush(card);
        entityManager.clear();
        Card retrieved = cardRepository.findById(saved.getId()).orElseThrow();

        assertThat(retrieved.getCardToken()).isEqualTo("token-1001");
        assertThat(retrieved.getStatus()).isEqualTo(CardStatus.ACTIVE);
        assertThat(retrieved.getCardType()).isEqualTo(CardType.DEBIT);
        assertThat(retrieved.getAccount().getId()).isEqualTo(account.getId());
        assertThat(cardRepository.findByCardToken("token-1001")).contains(retrieved);
        assertThat(cardRepository.findAllByAccount_Id(account.getId())).containsExactly(retrieved);
    }

    @Test
    void enforcesUniqueCardToken() {
        Account account = accountRepository.saveAndFlush(account("ACC-CARD-2"));
        cardRepository.saveAndFlush(card("token-duplicate", account));

        assertThrows(
                DataIntegrityViolationException.class,
                () -> cardRepository.saveAndFlush(card("token-duplicate", account)));
    }

    @Test
    void rejectsCardForNonexistentAccount() {
        Account nonexistentAccount = entityManager.getReference(Account.class, 999L);

        assertThrows(
                DataIntegrityViolationException.class,
                () -> cardRepository.saveAndFlush(card("token-orphan", nonexistentAccount)));
    }

    private Account account(String accountNumber) {
        return new Account(
                accountNumber,
                "Test Holder",
                new BigDecimal("100.00"),
                BigDecimal.ZERO,
                "MAD",
                AccountStatus.ACTIVE);
    }

    private Card card(String token, Account account) {
        return new Card(token, "497010******7890", 9, 2028, CardStatus.ACTIVE, CardType.DEBIT, account);
    }
}
