package com.cartati.issuer.account;

import com.cartati.issuer.exception.AccountAlreadyExistsException;
import com.cartati.issuer.exception.AccountNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/** CFL-46 : gestion minimale des comptes par le personnel de la banque. */
@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    private final AccountRepository accountRepository;

    public AccountService(AccountRepository accountRepository) {
        this.accountRepository = accountRepository;
    }

    @Transactional
    public AccountResponse create(CreateAccountRequest request) {
        if (accountRepository.findByAccountNumber(request.accountNumber()).isPresent()) {
            throw new AccountAlreadyExistsException(request.accountNumber());
        }
        Account account = new Account(
                request.accountNumber(),
                request.accountHolderName(),
                BigDecimal.valueOf(request.initialBalanceCents(), 2),
                BigDecimal.ZERO,
                request.currency() == null ? "MAD" : request.currency(),
                AccountStatus.ACTIVE);
        account.setOwnerUserId(request.ownerUserId());
        try {
            accountRepository.saveAndFlush(account);
        } catch (DataIntegrityViolationException concurrent) {
            // création simultanée du même numéro : la contrainte unique tranche
            throw new AccountAlreadyExistsException(request.accountNumber());
        }
        log.info("Compte ouvert : accountId={} owner={}", account.getId(), account.getOwnerUserId() != null);
        return AccountResponse.from(account);
    }

    @Transactional(readOnly = true)
    public AccountResponse find(String accountNumber) {
        return AccountResponse.from(load(accountNumber));
    }

    @Transactional
    public AccountResponse linkOwner(String accountNumber, LinkOwnerRequest request) {
        Account account = load(accountNumber);
        account.setOwnerUserId(request.ownerUserId());
        log.info("Compte rattaché à un porteur : accountId={}", account.getId());
        return AccountResponse.from(account);
    }

    private Account load(String accountNumber) {
        return accountRepository.findByAccountNumber(accountNumber)
                .orElseThrow(() -> new AccountNotFoundException(accountNumber));
    }
}
