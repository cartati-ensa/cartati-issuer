package com.cartati.issuer.settlement;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.authorization.AuthorizationOutcome;
import com.cartati.issuer.authorization.AuthorizationRecord;
import com.cartati.issuer.authorization.AuthorizationRecordRepository;
import com.cartati.issuer.authorization.IdempotencyConflictException;
import com.cartati.issuer.authorization.InvalidTransactionStateException;
import com.cartati.issuer.authorization.TransactionNotFoundException;
import com.cartati.issuer.metrics.PaymentMetrics;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.PrepaidProperties;
import jakarta.persistence.LockModeType;
/**
 * CFL-50 : capture et remboursement côté émetteur.
 *
 * <p><b>Transactions et verrous.</b> Chaque opération s'exécute dans une transaction dédiée
 * ({@code REQUIRES_NEW}). On verrouille d'abord la transaction d'autorisation puis le compte — même
 * ordre que la confirmation OTP et l'autorisation (jamais l'inverse), ce qui évite tout interblocage
 * avec ces chemins. Le compte est le point de sérialisation fiable (démontré par le test
 * d'autorisation sur la sur-réservation) : toutes les opérations de règlement d'une transaction
 * portent sur le même compte. On relit donc l'état de la transaction ({@link EntityManager#refresh})
 * <b>après</b> avoir acquis le verrou du compte, puis on contrôle le rejeu, l'état et les montants sur
 * cet état à jour, avant tout mouvement financier. Ainsi deux remboursements concurrents qui
 * dépasseraient ensemble le capturé ne sont jamais tous deux admis.
 *
 * <p><b>Idempotence.</b> Rejeu recherché une première fois avant les verrous (chemin rapide), puis à
 * nouveau sous verrou. La contrainte d'unicité {@code (operation_type, idempotency_key)} garantit un
 * seul effet ; en cas de perte de course sur cette unicité (même {@code operationId} pour deux
 * transactions différentes, non sérialisées par le compte), la transaction perdante est entièrement
 * annulée puis l'opération gagnante est relue dans une <b>nouvelle</b> transaction et comparée :
 * rejeu si identique, {@code IDEMPOTENCY_CONFLICT} sinon. Aucune autre erreur d'intégrité n'est
 * masquée en conflit d'idempotence.
 */
@Service
public class SettlementService {

    private final AuthorizationRecordRepository recordRepository;
    private final PaymentOperationRepository operationRepository;
    private final AccountRepository accountRepository;
    private final OperationFingerprinter fingerprinter;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;
    private final PaymentMetrics metrics;
    private final PrepaidProperties prepaidProperties;

    @PersistenceContext
    private EntityManager entityManager;

    public SettlementService(
            AuthorizationRecordRepository recordRepository,
            PaymentOperationRepository operationRepository,
            AccountRepository accountRepository,
            OperationFingerprinter fingerprinter,
            Clock clock,
            PlatformTransactionManager transactionManager,
            PaymentMetrics metrics,
            PrepaidProperties prepaidProperties) {

        this.recordRepository = recordRepository;
        this.operationRepository = operationRepository;
        this.accountRepository = accountRepository;
        this.fingerprinter = fingerprinter;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.metrics = metrics;
        this.prepaidProperties = prepaidProperties;
    }

    public OperationResponse capture(CaptureRequest request) {
        String fingerprint = fingerprinter.capture(request);
        long startNanos = System.nanoTime();
        try {
            Optional<PaymentOperation> preLock = findOperation(OperationType.CAPTURE, request.transactionId());
            if (preLock.isPresent()) {
                OperationResponse response = replayOrConflict(preLock.get(), fingerprint, request.transactionId());
                metrics.recordCaptureReplay(startNanos);
                return response;
            }
            OperationResponse response;
            try {
                response = transactionTemplate.execute(status -> doCapture(request, fingerprint));
            } catch (DataIntegrityViolationException exception) {
                response = resolveAfterIntegrityViolation(
                        OperationType.CAPTURE, request.transactionId(), fingerprint, request.transactionId(), exception);
                metrics.recordCaptureReplay(startNanos);
                return response;
            }
            // Transaction committed: record the new operation after commit.
            metrics.recordCapture(startNanos);
            return response;
        } catch (RuntimeException ex) {
            metrics.recordCaptureError(startNanos, ex);
            throw ex;
        }
    }

    public OperationResponse refund(RefundRequest request) {
        String fingerprint = fingerprinter.refund(request);
        long startNanos = System.nanoTime();
        try {
            Optional<PaymentOperation> preLock = findOperation(OperationType.REFUND, request.operationId());
            if (preLock.isPresent()) {
                OperationResponse response = replayOrConflict(preLock.get(), fingerprint, request.transactionId());
                metrics.recordRefundReplay(startNanos);
                return response;
            }
            OperationResponse response;
            try {
                response = transactionTemplate.execute(status -> doRefund(request, fingerprint));
            } catch (DataIntegrityViolationException exception) {
                response = resolveAfterIntegrityViolation(
                        OperationType.REFUND, request.operationId(), fingerprint, request.transactionId(), exception);
                metrics.recordRefundReplay(startNanos);
                return response;
            }
            // Transaction committed: record the new operation after commit.
            metrics.recordRefund(startNanos);
            return response;
        } catch (RuntimeException ex) {
            metrics.recordRefundError(startNanos, ex);
            throw ex;
        }
    }

    private OperationResponse doCapture(CaptureRequest request, String fingerprint) {
        UUID transactionId = request.transactionId();
        AuthorizationRecord record = recordRepository.findByTransactionIdForUpdate(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException(transactionId));
        // Garde d'état précoce (avant de verrouiller le compte, car un refus peut n'avoir aucune carte).
        if (record.getOutcome() != AuthorizationOutcome.AUTHORIZED || record.isCancelled()) {
            throw new InvalidTransactionStateException(transactionId);
        }

        Account account = lockAccount(record);
        // État à jour sous le verrou du compte (point de sérialisation fiable).
        entityManager.refresh(record);

        // Rejeu vérifié sous verrou, avant toute garde terminale et tout mouvement financier.
        Optional<PaymentOperation> existing = findOperation(OperationType.CAPTURE, transactionId);
        if (existing.isPresent()) {
            return replayOrConflict(existing.get(), fingerprint, transactionId);
        }
        if (record.getOutcome() != AuthorizationOutcome.AUTHORIZED || record.isCancelled() || record.isCaptured()) {
            throw new InvalidTransactionStateException(transactionId);
        }
        BigDecimal amount = BigDecimal.valueOf(request.amountCents(), 2);
        if (amount.compareTo(record.getAmount()) > 0) {
            throw new AmountExceededException(transactionId);
        }

        // Débit définitif du capturé ; libération de TOUTE la réservation de ce paiement (reliquat inclus).
        // CFL-52 : capture selon le modèle de financement
        Card card = record.getCard();

        if (card.isPrepaid()) {

            card.capturePrepaid(
                    record.getAmount(),
                    amount);

            entityManager.flush();

        } else {

            // CFL-50 : cartes classiques et virtuelles
            account.setBalance(
                    account.getBalance().subtract(amount));

            account.setReservedBalance(
                    account.getReservedBalance()
                            .subtract(record.getAmount()));

            accountRepository.save(account);
        }

        record.capture(amount);
        recordRepository.saveAndFlush(record);

        return persist(PaymentOperation.capture(
                transactionId, fingerprint, amount, record.currentStatus(), record.capturedAmountCents(), now()));
    }

    private OperationResponse doRefund(RefundRequest request, String fingerprint) {
        UUID transactionId = request.transactionId();
        AuthorizationRecord record = recordRepository.findByTransactionIdForUpdate(transactionId)
                .orElseThrow(() -> new TransactionNotFoundException(transactionId));
        // Garde précoce : ne verrouille pas le compte pour une transaction jamais capturée (refus sans carte).
        if (!record.isCaptured()) {
            throw new InvalidTransactionStateException(transactionId);
        }

        Account account = lockAccount(record);
        entityManager.refresh(record);

        // Rejeu AVANT les gardes terminales : un remboursement connu reste rejouable même après
        // REMBOURSEE. Même operationId pour une autre transaction/montant : empreinte différente → conflit.
        Optional<PaymentOperation> existing = findOperation(OperationType.REFUND, request.operationId());
        if (existing.isPresent()) {
            return replayOrConflict(existing.get(), fingerprint, transactionId);
        }
        if (!record.isCaptured()) {
            throw new InvalidTransactionStateException(transactionId);
        }
        // REMBOURSEE est terminal : une NOUVELLE opération de remboursement y est refusée (INVALID_STATE).
        if (record.isFullyRefunded()) {
            throw new InvalidTransactionStateException(transactionId);
        }
        BigDecimal amount = BigDecimal.valueOf(request.amountCents(), 2);
        if (record.getRefundedAmount().add(amount).compareTo(record.getCapturedAmount()) > 0) {
            throw new AmountExceededException(transactionId);
        }

        // CFL-52 : remboursement selon le modèle de financement
        Card card = record.getCard();

        if (card.isPrepaid()) {

            BigDecimal maxBalance =
                    prepaidProperties.maxBalanceFor(
                            card.getPrepaidLevel());

            boolean refunded = card.tryRefundPrepaid(
                    amount, maxBalance);

            if (!refunded) {
                throw new InvalidTransactionStateException(
                        transactionId,
                        "Remboursement impossible : carte clôturée "  + "ou plafond dépassé");
            }

            entityManager.flush();

        } else {

            // CFL-50 : cartes classiques et virtuelles
            account.setBalance(
                    account.getBalance().add(amount));

            accountRepository.save(account);
        }

        record.refund(amount);
        recordRepository.saveAndFlush(record);

        return persist(PaymentOperation.refund(
                request.operationId(),
                transactionId,
                fingerprint,
                amount,
                record.currentStatus(),
                record.capturedAmountCents(),
                record.refundedAmountCents(),
                now()));
    }

    private Account lockAccount(AuthorizationRecord record) {

        Card card = record.getCard();

        if (card == null) {
            throw new IllegalStateException(
                    "Autorisation sans carte associée : "
                            + record.getTransactionId());
        }

        // CFL-52 : verrouiller la carte avant le compte
        if (card.isPrepaid()) {

            entityManager.refresh(
                    card,
                    LockModeType.PESSIMISTIC_WRITE);
        }

        Long accountId = card.getAccount().getId();

        return accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new IllegalStateException(
                        "Compte introuvable pour la transaction "
                                + record.getTransactionId()));
    }

    private OperationResponse persist(PaymentOperation operation) {
        operationRepository.saveAndFlush(operation);
        return operation.toResponse();
    }

    private Optional<PaymentOperation> findOperation(OperationType type, UUID key) {
        return operationRepository.findByOperationTypeAndIdempotencyKey(type, key);
    }

    private OperationResponse resolveAfterIntegrityViolation(
            OperationType type,
            UUID idempotencyKey,
            String fingerprint,
            UUID transactionId,
            DataIntegrityViolationException exception) {
        // La transaction perdante est déjà annulée (rollback de l'execute) : on relit dans une NOUVELLE
        // transaction, jamais dans une transaction rollback-only.
        PaymentOperation winner = transactionTemplate.execute(status ->
                findOperation(type, idempotencyKey).orElse(null));
        if (winner == null) {
            // Ce n'était pas une collision d'idempotence : ne pas masquer une autre erreur d'intégrité.
            throw exception;
        }
        return replayOrConflict(winner, fingerprint, transactionId);
    }

    private OperationResponse replayOrConflict(PaymentOperation operation, String fingerprint, UUID transactionId) {
        if (operation.getRequestFingerprint() != null
                && MessageDigest.isEqual(
                        operation.getRequestFingerprint().getBytes(StandardCharsets.US_ASCII),
                        fingerprint.getBytes(StandardCharsets.US_ASCII))) {
            return operation.toResponse();
        }
        throw new IdempotencyConflictException(transactionId);
    }

    private Instant now() {
        // Précision microseconde reproductible après aller-retour PostgreSQL (comme AuthorizationProcessor).
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
