package com.cartati.issuer.authorization;

import java.security.MessageDigest;
import java.util.Optional;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AuthorizationService {

    private final AuthorizationProcessor processor;
    private final AuthorizationRecordRepository recordRepository;
    private final AuthorizationRequestFingerprinter fingerprinter;
    private final TransactionTemplate transactionTemplate;

    public AuthorizationService(
            AuthorizationProcessor processor,
            AuthorizationRecordRepository recordRepository,
            AuthorizationRequestFingerprinter fingerprinter,
            PlatformTransactionManager transactionManager) {
        this.processor = processor;
        this.recordRepository = recordRepository;
        this.fingerprinter = fingerprinter;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.transactionTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public AuthorizationResponse authorize(AuthorizationRequest request) {
        if (request.channel() == AuthorizationChannel.ECOMMERCE && request.cvv() == null) {
            throw new MissingAuthorizationCvvException();
        }
        if (request.cvv() != null) {
            throw new CvvVerificationUnavailableException();
        }

        String fingerprint = fingerprinter.fingerprint(request);
        try {
            return transactionTemplate.execute(status -> processor.process(request, fingerprint));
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
            return original.toResponse();
        }
    }
}
