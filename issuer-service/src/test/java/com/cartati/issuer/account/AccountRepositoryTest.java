package com.cartati.issuer.account;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import jakarta.validation.ConstraintViolationException;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.dao.DataIntegrityViolationException;

@DataJpaTest
class AccountRepositoryTest {

    @Autowired
    private AccountRepository accountRepository;

    @Test
    void savesAndRetrievesAccountByIdWithExactMonetaryValuesAndStatus() {
        Account account = new Account(
                "ACC-1001",
                "Test Holder",
                new BigDecimal("1234.56"),
                new BigDecimal("12.34"),
                "MAD",
                AccountStatus.ACTIVE);

        Account saved = accountRepository.saveAndFlush(account);
        Account retrieved = accountRepository.findById(saved.getId()).orElseThrow();

        assertThat(retrieved.getAccountNumber()).isEqualTo("ACC-1001");
        assertThat(retrieved.getBalance()).isEqualByComparingTo("1234.56");
        assertThat(retrieved.getReservedBalance()).isEqualByComparingTo("12.34");
        assertThat(retrieved.getStatus()).isEqualTo(AccountStatus.ACTIVE);
        assertThat(retrieved.getCreatedAt()).isNotNull();
        assertThat(retrieved.getUpdatedAt()).isNotNull();
    }

    @Test
    void findsAccountByBusinessIdentifier() {
        accountRepository.saveAndFlush(account("ACC-1002"));

        assertThat(accountRepository.findByAccountNumber("ACC-1002"))
                .isPresent()
                .get()
                .extracting(Account::getAccountNumber)
                .isEqualTo("ACC-1002");
    }

    @Test
    void enforcesUniqueBusinessIdentifier() {
        accountRepository.saveAndFlush(account("ACC-DUPLICATE"));

        assertThrows(
                DataIntegrityViolationException.class,
                () -> accountRepository.saveAndFlush(account("ACC-DUPLICATE")));
    }

    @Test
    void validatesRequiredBusinessIdentifier() {
        Account account = new Account(null, null, BigDecimal.ZERO, BigDecimal.ZERO, "MAD", AccountStatus.ACTIVE);

        assertThrows(ConstraintViolationException.class, () -> accountRepository.saveAndFlush(account));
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
}
