package com.cartati.issuer.settlement;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.authorization.AuthorizationRecord;
import com.cartati.issuer.authorization.AuthorizationRecordRepository;
import com.cartati.issuer.authorization.InvalidTransactionStateException;
import com.cartati.issuer.authorization.TransactionIdLock;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/** CFL-49: idempotent release of an authorization reservation. */
@Service
public class ReversalService {

    private static final Logger log = LoggerFactory.getLogger(ReversalService.class);

    private final AuthorizationRecordRepository recordRepository;
    private final PaymentOperationRepository operationRepository;
    private final AccountRepository accountRepository;
    private final OperationFingerprinter fingerprinter;
    private final TransactionIdLock transactionIdLock;
    private final Clock clock;
    private final TransactionTemplate transactionTemplate;

    public ReversalService(
            AuthorizationRecordRepository recordRepository,
            PaymentOperationRepository operationRepository,
            AccountRepository accountRepository,
            OperationFingerprinter fingerprinter,
            TransactionIdLock transactionIdLock,
            Clock clock,
            PlatformTransactionManager transactionManager) {
        this.recordRepository = recordRepository;
        this.operationRepository = operationRepository;
        this.accountRepository = accountRepository;
        this.fingerprinter = fingerprinter;
        this.transactionIdLock = transactionIdLock;
        this.clock = clock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public OperationResponse reverse(ReversalRequest request) {
        String fingerprint = fingerprinter.reversal(request);
        try {
            return transactionTemplate.execute(status -> doReverse(request, fingerprint));
        } catch (DataIntegrityViolationException exception) {
            PaymentOperation winner = transactionTemplate.execute(status -> findOperation(request.transactionId())
                    .orElse(null));
            if (winner == null) {
                throw exception;
            }
            return replayOrConflict(winner, fingerprint, request.transactionId());
        }
    }

    private OperationResponse doReverse(ReversalRequest request, String fingerprint) {
        UUID transactionId = request.transactionId();
        transactionIdLock.lock(transactionId);

        Optional<PaymentOperation> existing = findOperation(transactionId);
        if (existing.isPresent()) {
            return replayOrConflict(existing.get(), fingerprint, transactionId);
        }

        AuthorizationRecord record = recordRepository.findByTransactionIdForUpdate(transactionId).orElse(null);
        Instant respondedAt = now();
        if (record == null) {
            log.info("No authorization found for reversal transactionId={}", transactionId);
            return persist(PaymentOperation.reversal(
                    transactionId, fingerprint, BigDecimal.ZERO, "ANNULEE", "NOTHING_TO_REVERSE", respondedAt));
        }

        String currentStatus = record.currentStatus();
        if ("ANNULEE".equals(currentStatus)) {
            return persist(PaymentOperation.reversal(
                    transactionId, fingerprint, record.getAmount(), "ANNULEE", "NOTHING_TO_REVERSE", respondedAt));
        }
        if (!"AUTORISEE".equals(currentStatus) && !"EN_ATTENTE".equals(currentStatus)) {
            throw new InvalidTransactionStateException(transactionId);
        }

        Account account = lockAccount(record);
        if (account.getReservedBalance().compareTo(record.getAmount()) < 0) {
            throw new IllegalStateException("Reserved balance is below the authorization amount");
        }
        account.setReservedBalance(account.getReservedBalance().subtract(record.getAmount()));
        accountRepository.saveAndFlush(account);

        record.cancel(respondedAt);
        recordRepository.saveAndFlush(record);
        return persist(PaymentOperation.reversal(
                transactionId, fingerprint, record.getAmount(), "ANNULEE", "SUCCESS", respondedAt));
    }

    private Account lockAccount(AuthorizationRecord record) {
        if (record.getCard() == null) {
            throw new IllegalStateException(
                    "Reversible authorization has no linked card: " + record.getTransactionId());
        }
        Long accountId = record.getCard().getAccount().getId();
        return accountRepository.findByIdForUpdate(accountId)
                .orElseThrow(() -> new IllegalStateException(
                        "Account missing for transaction " + record.getTransactionId()));
    }

    private Optional<PaymentOperation> findOperation(UUID transactionId) {
        return operationRepository.findByOperationTypeAndIdempotencyKey(OperationType.REVERSAL, transactionId);
    }

    private OperationResponse persist(PaymentOperation operation) {
        operationRepository.saveAndFlush(operation);
        return operation.toResponse();
    }

    private OperationResponse replayOrConflict(PaymentOperation operation, String fingerprint, UUID transactionId) {
        if (operation.getRequestFingerprint() != null
                && MessageDigest.isEqual(
                        operation.getRequestFingerprint().getBytes(StandardCharsets.US_ASCII),
                        fingerprint.getBytes(StandardCharsets.US_ASCII))) {
            return operation.toResponse();
        }
        throw new com.cartati.issuer.authorization.IdempotencyConflictException(transactionId);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }
}
