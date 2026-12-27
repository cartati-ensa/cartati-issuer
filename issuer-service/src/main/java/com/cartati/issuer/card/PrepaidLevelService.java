package com.cartati.issuer.card;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;

import java.time.Clock;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PrepaidLevelService {

    private static final Logger log =
            LoggerFactory.getLogger(PrepaidLevelService.class);

    private final CardRepository cardRepository;
    private final AccountRepository accountRepository;
    private final Clock clock;

    public PrepaidLevelService(
            CardRepository cardRepository,
            AccountRepository accountRepository,
            Clock clock) {

        this.cardRepository = cardRepository;
        this.accountRepository = accountRepository;
        this.clock = clock;
    }

    @Transactional
    public PrepaidLevel verify(
            String cardToken,
            UUID staffId,
            UUID expectedOwnerId) {

        if (staffId == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Utilisateur non authentifié");
        }

        Card card = cardRepository
                .findByCardTokenForUpdate(cardToken)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Carte introuvable"));

        Account account = accountRepository
                .findByIdForUpdate(card.getAccount().getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Compte introuvable"));

        if (expectedOwnerId == null
                || !expectedOwnerId.equals(account.getOwnerUserId())) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Le porteur ne correspond pas au compte");
        }

        if (!card.isPrepaid()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cette carte n'est pas prépayée");
        }

        if (card.getStatus() != CardStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Carte inactive");
        }

        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Compte inactif");
        }

        YearMonth expiry = YearMonth.of(
                card.getExpiryYear(),
                card.getExpiryMonth());

        if (expiry.isBefore(
                YearMonth.now(clock.withZone(ZoneOffset.UTC)))) {

            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Carte expirée");
        }

        boolean changed = card.upgradePrepaidLevel();

        if (changed) {

            log.info(
                    "Niveau prépayé vérifié : cardId={} staffId={}",
                    card.getId(),
                    staffId);
        }

        return card.getPrepaidLevel();
    }
}