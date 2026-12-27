package com.cartati.issuer.card;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.authorization.IdempotencyConflictException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import org.hibernate.exception.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class PrepaidTopUpService {

    private static final Logger log =
            LoggerFactory.getLogger(PrepaidTopUpService.class);

    private final CardRepository cardRepository;
    private final AccountRepository accountRepository;
    private final PrepaidTopUpRepository topUpRepository;
    private final PrepaidProperties properties;
    private final Clock clock;

    public PrepaidTopUpService(
            CardRepository cardRepository,
            AccountRepository accountRepository,
            PrepaidTopUpRepository topUpRepository,
            PrepaidProperties properties,
            Clock clock) {

        this.cardRepository = cardRepository;
        this.accountRepository = accountRepository;
        this.topUpRepository = topUpRepository;
        this.properties = properties;
        this.clock = clock;
    }

    @Transactional
    public PrepaidTopUpResponse topUp(
            String cardToken,
            UUID authenticatedUserId,
            PrepaidTopUpRequest request) {

        // 1. Vérification de l'identité
        if (authenticatedUserId == null) {
            throw new ResponseStatusException(
                    HttpStatus.UNAUTHORIZED,
                    "Utilisateur non authentifié");
        }

        // 2. Validation de la demande
        if (request == null
                || request.transactionId() == null
                || request.amountCents() == null
                || request.amountCents() <= 0) {

            throw new ResponseStatusException(
                    HttpStatus.BAD_REQUEST,
                    "Demande de recharge invalide");
        }

        BigDecimal amount =
                BigDecimal.valueOf(request.amountCents(), 2);

        // 3. Verrouillage de la carte
        Card card = cardRepository
                .findByCardTokenForUpdate(cardToken)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Carte introuvable"));

        // 4. Verrouillage du compte associé
        Account account = accountRepository
                .findByIdForUpdate(card.getAccount().getId())
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND,
                        "Compte introuvable"));

        // 5. Vérification du propriétaire
        if (!authenticatedUserId.equals(account.getOwnerUserId())) {
            throw new ResponseStatusException(
                    HttpStatus.NOT_FOUND,
                    "Carte introuvable");
        }

        // 6. Vérification de l'idempotence
        Optional<PrepaidTopUp> existing =
                topUpRepository.findByTransactionId(
                        request.transactionId());

        if (existing.isPresent()) {

            PrepaidTopUp previous = existing.get();

            if (!previous.getCardId().equals(card.getId())
                    || !previous.getAccountId().equals(account.getId())
                    || !previous.getActorId().equals(authenticatedUserId)
                    || previous.getAmount().compareTo(amount) != 0) {

                throw new IdempotencyConflictException(
                        request.transactionId());
            }

            return toResponse(previous, cardToken);
        }

        // 7. Vérification du type de carte
        if (!card.isPrepaid()) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "La carte n'est pas prépayée");
        }

        // 8. Vérification du statut de la carte
        if (card.getStatus() != CardStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Carte inactive ou bloquée");
        }

        // 9. Vérification de l'expiration
        YearMonth expiry = YearMonth.of(
                card.getExpiryYear(),
                card.getExpiryMonth());

        YearMonth currentMonth =
                YearMonth.now(clock.withZone(ZoneOffset.UTC));

        if (expiry.isBefore(currentMonth)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Carte expirée");
        }

        // 10. Vérification du compte
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Compte inactif");
        }

        if (!"MAD".equals(account.getCurrency())) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Devise non prise en charge");
        }

        // 11. Vérification du solde disponible du compte
        BigDecimal availableBalance = account.getBalance()
                .subtract(account.getReservedBalance());

        if (availableBalance.compareTo(amount) < 0) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Solde du compte insuffisant");
        }

        // 12. Vérification du plafond et crédit de la carte
        BigDecimal maxBalance =
                properties.maxBalanceFor(card.getPrepaidLevel());

        if (!card.tryTopUp(amount, maxBalance)) {
            throw new ResponseStatusException(
                    HttpStatus.CONFLICT,
                    "Plafond de la carte prépayée dépassé");
        }

        // 13. Débit du compte bancaire
        account.setBalance(
                account.getBalance().subtract(amount));

        // 14. Enregistrement de la recharge
        Instant processedAt =
                clock.instant().truncatedTo(ChronoUnit.MICROS);

        PrepaidTopUp operation = new PrepaidTopUp(
                request.transactionId(),
                card.getId(),
                account.getId(),
                authenticatedUserId,
                amount,
                card.getPrepaidBalance(),
                card.getAvailablePrepaidBalance(),
                processedAt);

        try {
            topUpRepository.saveAndFlush(operation);

        } catch (DataIntegrityViolationException ex) {

            if (ex.getCause() instanceof ConstraintViolationException cause
                    && "uk_prepaid_top_up_transaction".equalsIgnoreCase(
                    cause.getConstraintName())) {

                throw new IdempotencyConflictException(
                        request.transactionId());
            }

            throw ex;
        }

        // 15. Traçabilité sans PAN ni CVV
        log.info(
                "Recharge prépayée enregistrée : transactionId={} cardId={} accountId={}",
                request.transactionId(),
                card.getId(),
                account.getId());

        return toResponse(operation, cardToken);
    }

    private PrepaidTopUpResponse toResponse(
            PrepaidTopUp operation,
            String cardToken) {

        return new PrepaidTopUpResponse(
                operation.getTransactionId(),
                cardToken,
                operation.getAmount()
                        .movePointRight(2).longValueExact(),
                operation.getBalanceAfter()
                        .movePointRight(2).longValueExact(),
                operation.getAvailableBalanceAfter()
                        .movePointRight(2).longValueExact(),
                operation.getProcessedAt());
    }
}