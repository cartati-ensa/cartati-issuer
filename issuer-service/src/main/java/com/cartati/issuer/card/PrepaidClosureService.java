package com.cartati.issuer.card;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;

import java.math.BigDecimal;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PrepaidClosureService {

    private static final Logger log =
            LoggerFactory.getLogger(PrepaidClosureService.class);

    private final CardRepository cardRepository;
    private final AccountRepository accountRepository;

    public PrepaidClosureService(
            CardRepository cardRepository,
            AccountRepository accountRepository) {

        this.cardRepository = cardRepository;
        this.accountRepository = accountRepository;
    }

    @Transactional
    public CardStatus close(
            String cardToken,
            UUID authenticatedUserId) {

        // 1. Vérification de l'authentification
        if (authenticatedUserId == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Utilisateur non authentifié");
        }

        // 2. Verrouillage de la carte
        Card card = cardRepository
                .findByCardTokenForUpdate(cardToken)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Carte introuvable"));

        // 3. Verrouillage du compte bancaire
        Account account = accountRepository
                .findByIdForUpdate(card.getAccount().getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Compte introuvable"));

        // 4. Vérification du propriétaire
        if (!authenticatedUserId.equals(account.getOwnerUserId())) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Carte introuvable");
        }

        // 5. Vérification du type de carte
        if (!card.isPrepaid()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Cette carte n'est pas prépayée");
        }

        // 6. Idempotence
        if (card.getStatus() == CardStatus.CANCELLED) {
            return CardStatus.CANCELLED;
        }

        // 7. Vérification du compte destinataire
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Le compte bancaire doit être actif");
        }

        if (!"MAD".equals(account.getCurrency())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Devise incompatible");
        }

        // 8. Clôture et récupération du solde
        BigDecimal amountToRefund;

        try {
            amountToRefund = card.closePrepaid();
        } catch (IllegalStateException exception) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    exception.getMessage());
        }

        // 9. Restitution du solde au compte bancaire
        account.setBalance(
                account.getBalance().add(amountToRefund)
        );

        cardRepository.save(card);
        accountRepository.save(account);

        // 10. Traçabilité sans données sensibles
        log.info(
                "CFL-52 Clôture carte prépayée cardId={} accountId={} userId={}",
                card.getId(),
                account.getId(),
                authenticatedUserId
        );

        return card.getStatus();
    }
}