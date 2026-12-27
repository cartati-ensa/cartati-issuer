package com.cartati.issuer.account;

import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardRepository;
import com.cartati.issuer.cardholder.CardholderCardResponse;
import com.cartati.issuer.exception.AccountAlreadyExistsException;
import com.cartati.issuer.exception.AccountNotFoundException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import com.cartati.issuer.card.CardStatus;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** CFL-46 : gestion minimale des comptes par le personnel de la banque. */
@Service
public class AccountService {

    private static final Logger log = LoggerFactory.getLogger(AccountService.class);

    private static final SecureRandom RANDOM = new SecureRandom();

    private final AccountRepository accountRepository;
    private final CardRepository cardRepository;

    public AccountService(AccountRepository accountRepository, CardRepository cardRepository) {
        this.accountRepository = accountRepository;
        this.cardRepository = cardRepository;
    }

    @Transactional
    public AccountResponse create(CreateAccountRequest request) {
        String accountNumber = request.accountNumber() == null ? generateAccountNumber() : request.accountNumber();
        if (accountRepository.findByAccountNumber(accountNumber).isPresent()) {
            throw new AccountAlreadyExistsException(accountNumber);
        }
        Account account = new Account(
                accountNumber,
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
            throw new AccountAlreadyExistsException(accountNumber);
        }
        log.info("Compte ouvert : accountId={} owner={}", account.getId(), account.getOwnerUserId() != null);
        return AccountResponse.from(account);
    }

    @Transactional(readOnly = true)
    public List<ClientAccountResponse> findByOwner(UUID ownerUserId) {
        return accountRepository.findAllByOwnerUserId(ownerUserId).stream()
                .sorted(Comparator.comparing(Account::getId))
                .map(account -> new ClientAccountResponse(
                        AccountResponse.from(account),
                        cardRepository.findAllByAccount_Id(account.getId()).stream()
                                .sorted(Comparator.comparing(Card::getId))
                                .map(AccountService::toCardResponse)
                                .toList()))
                .toList();
    }

    @Transactional(readOnly = true)
    public AccountResponse find(String accountNumber) {
        return AccountResponse.from(load(accountNumber));
    }

    @Transactional
    public AccountResponse linkOwner(
            String accountNumber,
            LinkOwnerRequest request) {

        Account account = accountRepository
                .findByAccountNumberForUpdate(accountNumber)
                .orElseThrow(() ->
                        new AccountNotFoundException(accountNumber));

        UUID currentOwner = account.getOwnerUserId();
        UUID newOwner = request.ownerUserId();

        // CFL-52 : protection des cartes prépayées
        if (currentOwner != null
                && !currentOwner.equals(newOwner)) {

            boolean hasPrepaidCard = cardRepository
                    .findAllByAccount_Id(account.getId())
                    .stream()
                    .anyMatch(card ->
                            card.isPrepaid()
                                    && card.getStatus() != CardStatus.CANCELLED);

            if (hasPrepaidCard) {
                throw new ResponseStatusException(
                        HttpStatus.CONFLICT,
                        "Impossible de changer le propriétaire "
                                + "tant qu'une carte prépayée "
                                + "n'est pas clôturée");
            }
        }

        account.setOwnerUserId(newOwner);

        log.info("Compte rattaché à un porteur accountId={}",
                account.getId());

        return AccountResponse.from(account);
    }

    /** 12 chiffres aléatoires : un numéro ne révèle ni l'ordre ni le nombre des comptes. */
    private static String generateAccountNumber() {
        return "ATLAS-%012d".formatted(RANDOM.nextLong(1_000_000_000_000L));
    }

    private static CardholderCardResponse toCardResponse(Card card) {
        return new CardholderCardResponse(card.getCardToken(), card.getMaskedPan(), card.getExpiryMonth(),
                card.getExpiryYear(), card.getStatus(), card.getCardType(),
                toCents(card.getDailyLimit()), toCents(card.getMonthlyLimit()));
    }

    private static Long toCents(BigDecimal amount) {
        return amount == null ? null : amount.movePointRight(2).longValueExact();
    }

    private Account load(String accountNumber) {
        return accountRepository.findByAccountNumber(accountNumber)
                .orElseThrow(() -> new AccountNotFoundException(accountNumber));
    }
}
