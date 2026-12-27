package com.cartati.issuer.authorization;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardRepository;
import com.cartati.issuer.card.CardStatus;
import com.cartati.issuer.metrics.PaymentMetrics;
import com.cartati.issuer.settlement.OperationType;
import com.cartati.issuer.settlement.PaymentOperationRepository;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.LockModeType;
@Service
public class AuthorizationService {

    private final AuthorizationProcessor processor;
    private final AuthorizationRecordRepository recordRepository;
    private final AuthorizationRequestFingerprinter fingerprinter;
    private final OtpService otpService;
    private final AccountRepository accountRepository;
    private final CardRepository cardRepository;
    private final DeclineCodeMapper declineCodeMapper;
    private final AuthorizationCodeGenerator authorizationCodeGenerator;
    private final Clock clock;
    private final PaymentOperationRepository operationRepository;
    private final TransactionIdLock transactionIdLock;
    private final TransactionTemplate transactionTemplate;
    private final PaymentMetrics metrics;

    @PersistenceContext
    private EntityManager entityManager;

    public AuthorizationService(
            AuthorizationProcessor processor,
            AuthorizationRecordRepository recordRepository,
            AuthorizationRequestFingerprinter fingerprinter,
            OtpService otpService,
            AccountRepository accountRepository,
            CardRepository cardRepository,
            DeclineCodeMapper declineCodeMapper,
            AuthorizationCodeGenerator authorizationCodeGenerator,
            Clock clock,
            PaymentOperationRepository operationRepository,
            TransactionIdLock transactionIdLock,
            PlatformTransactionManager transactionManager,
            PaymentMetrics metrics) {
        this.processor = processor;
        this.recordRepository = recordRepository;
        this.fingerprinter = fingerprinter;
        this.otpService = otpService;
        this.accountRepository = accountRepository;
        this.cardRepository = cardRepository;
        this.declineCodeMapper = declineCodeMapper;
        this.authorizationCodeGenerator = authorizationCodeGenerator;
        this.clock = clock;
        this.operationRepository = operationRepository;
        this.transactionIdLock = transactionIdLock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.metrics = metrics;
    }

    public AuthorizationResponse authorize(AuthorizationRequest request) {
        if (request.channel() == AuthorizationChannel.ECOMMERCE && request.cvv() == null) {
            throw new MissingAuthorizationCvvException();
        }

        String fingerprint = fingerprinter.fingerprint(request);
        long startNanos = System.nanoTime();
        try {
            AuthorizationResponse response;
            try {
                response = transactionTemplate.execute(status -> {
                    transactionIdLock.lock(request.transactionId());
                    if (operationRepository.findByOperationTypeAndIdempotencyKey(
                                    OperationType.REVERSAL, request.transactionId())
                            .isPresent()) {
                        return processor.refuseAfterReversal(request, fingerprint);
                    }
                    return processor.process(request, fingerprint);
                });
            } catch (DataIntegrityViolationException exception) {
                Optional<AuthorizationRecord> existing = transactionTemplate.execute(
                        status -> recordRepository.findByTransactionId(request.transactionId()));
                if (existing.isEmpty()) {
                    throw exception;
                }
                AuthorizationRecord original = existing.orElseThrow();
                if (original.getRequestFingerprint() == null
                        || !MessageDigest.isEqual(
                        original.getRequestFingerprint().getBytes(java.nio.charset.StandardCharsets.US_ASCII),
                        fingerprint.getBytes(java.nio.charset.StandardCharsets.US_ASCII))) {
                    throw new IdempotencyConflictException(request.transactionId());
                }
                // Idempotent replay: the original processing already counted once.
                // Replays contribute to the duration histogram but do not add a new outcome count.
                // Rejeu idempotent de la demande initiale : ni nouvel OTP, ni reset des essais/du délai,
                // ni seconde réservation ; on renvoie l'état courant (y compris EN_ATTENTE).
                AuthorizationResponse replay = original.toResponse();
                metrics.recordAuthorizationReplay(startNanos);
                return replay;
            }
            // Transaction committed: record the outcome after commit.
            metrics.recordAuthorization(startNanos, response.status());
            return response;
        } catch (RuntimeException ex) {
            metrics.recordAuthorizationError(startNanos, ex);
            throw ex;
        }
    }

    /**
     * CFL-48 : soumission d'un OTP. Transaction dédiée + verrou pessimiste sur la ligne, pour que
     * confirmation, échec, expiration et balayage ne se télescopent jamais.
     */
    public AuthorizationResponse submitOtp(UUID transactionId, String otp) {
        return transactionTemplate.execute(status -> handleOtpSubmission(transactionId, otp));
    }

    private AuthorizationResponse handleOtpSubmission(UUID transactionId, String otp) {
        AuthorizationRecord record = recordRepository.findByTransactionIdForUpdate(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException(transactionId));

        if (record.isCancelled()) {
            throw new InvalidTransactionStateException(transactionId);
        }
        if (!record.isPendingOtp()) {
            // Décision déjà prise : rejeu de la réponse finale si la transaction a suivi le flux OTP ;
            // sinon la soumission n'était pas applicable.
            if (record.isOtpRequired()) {
                return record.toResponse();
            }
            throw new InvalidTransactionStateException(transactionId);
        }

        AuthorizationRefusalReason expiry = pendingExpiryReason(record, clock.instant());
        if (expiry != null) {
            return refusePending(record, expiry, expiryMessage(expiry));
        }

        if (otpService.matches(record.getOtpSecret(), otp, transactionId)) {
            return confirmAfterOtp(record);
        }

        // OTP incorrect : chaque soumission reçue pendant l'attente consomme un essai
        // (le contrat n'a pas de clé d'idempotence par essai : un rejeu réseau consomme aussi un essai).
        int remaining = otpService.maxAttempts() - (record.getOtpAttempts() + 1);
        if (remaining <= 0) {
            record.registerFailedOtpAttempt("OTP invalide");
            return refusePending(record, AuthorizationRefusalReason.OTP_INVALID, "OTP invalide");
        }
        record.registerFailedOtpAttempt("OTP incorrect, " + remaining + " essai(s) restant(s)");
        recordRepository.saveAndFlush(record);
        return record.toResponse();
    }

    /** OTP correct : on re-vérifie carte/compte sous verrou avant de confirmer la réservation. */
    private AuthorizationResponse confirmAfterOtp(AuthorizationRecord record) {
        Card card = record.getCard();
        Card lockedCard = card == null ? null : cardRepository.findByIdForUpdate(card.getId()).orElse(null);
        // CFL-52 : actualiser les données après acquisition du verrou
        if (lockedCard != null) {
            entityManager.refresh(lockedCard);
        }
        Account account = lockedCard == null
                ? null
                : accountRepository.findByIdForUpdate(lockedCard.getAccount().getId()).orElse(null);

        // CFL-53 : carte virtuelle expirée entre-temps (échéance franchie entre le contrôle initial et
        // ce point, le temps d'acquérir les verrous). On refuse en respectant la MÊME règle que la
        // soumission/le GET/le balayage : première échéance chronologique (OTP vs carte) ; égalité ->
        // CARTE_EXPIREE. Réservation libérée une seule fois.
        Instant now = clock.instant();
        if (lockedCard != null && lockedCard.isVirtualExpired(now)) {
            AuthorizationRefusalReason expiry = pendingExpiryReason(record, now);
            return refusePending(record, expiry, expiryMessage(expiry));
        }
        AuthorizationRefusalReason refusal = businessRefusalReason(lockedCard, account);
        if (refusal != null) {
            return refusePending(record, refusal, businessRefusalMessage(refusal));
        }
        record.confirmAfterOtp(authorizationCodeGenerator.generate());
        recordRepository.saveAndFlush(record);
        return record.toResponse();
    }

    /**
     * CFL-48 : lecture d'état inter-services (GET, utilisée par B après timeout/abandon). Finalise
     * paresseusement une attente OTP expirée (libération unique, REFUSEE+OTP_INVALIDE) <b>sans</b>
     * consommer d'essai ; ne révèle jamais le secret.
     */
    public AuthorizationResponse getState(UUID transactionId) {
        return transactionTemplate.execute(status -> {
            AuthorizationRecord record = recordRepository.findByTransactionIdForUpdate(transactionId)
                    .orElseThrow(() -> new TransactionNotFoundException(transactionId));
            if (record.isPendingOtp()) {
                AuthorizationRefusalReason expiry = pendingExpiryReason(record, clock.instant());
                if (expiry != null) {
                    return refusePending(record, expiry, expiryMessage(expiry));
                }
            }
            // CFL-50 : lecture de l'état courant (reflète CAPTUREE/REMBOURSEE), distincte du rejeu
            // de la décision finale d'autorisation/OTP assuré par toResponse().
            return record.toStateResponse();
        });
    }

    /**
     * CFL-48 : expiration d'une transaction abandonnée (appelée par le balayage planifié). Idempotente :
     * ne fait rien si la transaction n'est plus EN_ATTENTE ou n'est pas encore expirée.
     */
    public void expireDueOtp(UUID transactionId) {
        transactionTemplate.executeWithoutResult(status -> {
            AuthorizationRecord record = recordRepository.findByTransactionIdForUpdate(transactionId).orElse(null);
            if (record == null || !record.isPendingOtp()) {
                return;
            }
            // CFL-53 : traite aussi l'expiration de la carte virtuelle ; la première échéance dépassée prime.
            AuthorizationRefusalReason expiry = pendingExpiryReason(record, clock.instant());
            if (expiry == null) {
                return;
            }
            refusePending(record, expiry, expiryMessage(expiry));
        });
    }

    /**
     * CFL-48 : consultation de l'OTP par le porteur authentifié (réutilise {@code ownerUserId}).
     * Toute situation non autorisée (transaction absente, propriétaire différent, non EN_ATTENTE,
     * expirée, secret effacé) renvoie la même erreur 404 : on ne révèle pas l'existence d'une
     * transaction d'autrui (cohérent CFL-51).
     */
    public CardholderOtpResponse revealOtpForOwner(UUID transactionId, UUID userId) {
        return transactionTemplate.execute(status -> {
            AuthorizationRecord record = recordRepository.findByTransactionId(transactionId).orElse(null);
            if (record == null
                    || !record.isPendingOtp()
                    || record.isOtpExpired(clock.instant())
                    || record.getOtpSecret() == null
                    || record.getCard() == null
                    || !userId.equals(record.getCard().getAccount().getOwnerUserId())) {
                throw new TransactionNotFoundException(transactionId);
            }
            String otp = otpService.reveal(record.getOtpSecret(), transactionId);
            return new CardholderOtpResponse(otp, record.getOtpExpiresAt());
        });
    }

    /**
     * CFL-48 : codes en attente pour le porteur authentifié (application de la banque). Uniquement ses
     * propres paiements non expirés ; le code n'est jamais journalisé.
     */
    public List<CardholderPendingOtpResponse> pendingOtpsForOwner(UUID userId) {
        return transactionTemplate.execute(status -> recordRepository
                .findPendingOtpForOwner(userId, clock.instant())
                .stream()
                .filter(record -> record.getOtpSecret() != null)
                .map(record -> new CardholderPendingOtpResponse(
                        record.getTransactionId(),
                        record.getAmount().movePointRight(2).longValueExact(),
                        record.getCard().getAccount().getCurrency(),
                        record.getCard().getMaskedPan(),
                        otpService.reveal(record.getOtpSecret(), record.getTransactionId()),
                        record.getOtpExpiresAt()))
                .toList());
    }

    /**
     * CFL-53 : refus applicable à une transaction EN_ATTENTE d'OTP selon ses deux échéances (OTP et
     * carte virtuelle), ou {@code null} si aucune n'est atteinte à {@code now}. La <b>première échéance
     * dépassée</b> (instant le plus tôt) détermine le refus ; à égalité, CARTE_EXPIREE prime. Quand une
     * seule échéance est atteinte, c'est nécessairement la plus tôt, donc la même règle s'applique.
     * Règle identique pour la soumission, la lecture d'état et le balayage.
     */
    private AuthorizationRefusalReason pendingExpiryReason(AuthorizationRecord record, Instant now) {
        boolean otpExpired = record.isOtpExpired(now);
        Card card = record.getCard();
        boolean cardExpired = card != null && card.isVirtualExpired(now);
        if (!otpExpired && !cardExpired) {
            return null;
        }
        if (otpExpired && cardExpired) {
            // virtualExpiresAt <= otpExpiresAt -> CARTE_EXPIREE ; sinon OTP_INVALIDE.
            return card.getVirtualExpiresAt().isAfter(record.getOtpExpiresAt())
                    ? AuthorizationRefusalReason.OTP_INVALID
                    : AuthorizationRefusalReason.CARD_EXPIRED;
        }
        return cardExpired ? AuthorizationRefusalReason.CARD_EXPIRED : AuthorizationRefusalReason.OTP_INVALID;
    }

    private static String expiryMessage(AuthorizationRefusalReason reason) {
        return reason == AuthorizationRefusalReason.CARD_EXPIRED ? "Carte virtuelle expirée" : "OTP expiré";
    }

    private AuthorizationResponse refusePending(
            AuthorizationRecord record, AuthorizationRefusalReason reason, String message) {
        releaseReservation(record);
        String code = declineCodeMapper.codeFor(reason)
                .orElseThrow(() -> new UnmappedAuthorizationOutcomeException(record.getTransactionId(), reason));
        record.refuseAfterOtp(code, message);
        recordRepository.saveAndFlush(record);
        return record.toResponse();
    }

    /**
     * CFL-48 / CFL-52 : libération de la réservation
     * selon le modèle de financement.
     */
    private void releaseReservation(AuthorizationRecord record) {

        Card card = record.getCard();

        if (card == null) {
            return;
        }

        // CFL-52 : carte prépayée
        if (card.isPrepaid()) {

            // Relire les données actuelles sous verrou
            entityManager.refresh(
                    card,
                    LockModeType.PESSIMISTIC_WRITE);

            card.releasePrepaidReservation(
                    record.getAmount());

            cardRepository.save(card);

            return;
        }

        // CFL-48 : cartes classiques et virtuelles
        accountRepository.findByIdForUpdate(
                card.getAccount().getId()).ifPresent(account -> {

            account.setReservedBalance(
                    account.getReservedBalance()
                            .subtract(record.getAmount()));

            accountRepository.save(account);
        });
    }

    private static AuthorizationRefusalReason businessRefusalReason(Card card, Account account) {
        if (card == null) {
            return AuthorizationRefusalReason.CARD_NOT_FOUND;
        }
        if (card.getStatus() == CardStatus.BLOCKED) {
            return AuthorizationRefusalReason.CARD_BLOCKED;
        }
        if (card.getStatus() == CardStatus.CANCELLED) {
            return AuthorizationRefusalReason.CARD_CANCELLED;
        }
        if (card.getStatus() == CardStatus.EXPIRED) {
            return AuthorizationRefusalReason.CARD_EXPIRED;
        }
        if (account == null || account.getStatus() != AccountStatus.ACTIVE) {
            return AuthorizationRefusalReason.ACCOUNT_INACTIVE;
        }
        return null;
    }

    private static String businessRefusalMessage(AuthorizationRefusalReason reason) {
        return switch (reason) {
            case CARD_BLOCKED -> "Card is blocked";
            case CARD_CANCELLED -> "Card is cancelled";
            case CARD_EXPIRED -> "Card is expired";
            case CARD_NOT_FOUND -> "Unknown card";
            case ACCOUNT_INACTIVE -> "Account is not active";
            default -> "Authorization refused";
        };
    }
}
