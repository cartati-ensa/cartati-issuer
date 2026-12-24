package com.cartati.issuer.exception;

import com.cartati.issuer.authorization.AuthorizationRequestMismatchException;
import com.cartati.issuer.authorization.IdempotencyConflictException;
import com.cartati.issuer.authorization.InvalidTransactionStateException;
import com.cartati.issuer.authorization.MissingAuthorizationCvvException;
import com.cartati.issuer.authorization.TransactionNotFoundException;
import com.cartati.issuer.authorization.UnmappedAuthorizationOutcomeException;
import com.cartati.issuer.reconciliation.SettlementValidationException;
import com.cartati.issuer.settlement.AmountExceededException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.time.Instant;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.ServletRequestBindingException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Traduit les exceptions métier en réponses HTTP (format RFC 7807 « problem details »). */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(AccountNotFoundException.class)
    ProblemDetail handleAccountNotFound(AccountNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "Compte introuvable", ex.getMessage());
    }

    @ExceptionHandler(AccountAlreadyExistsException.class)
    ProblemDetail handleAccountAlreadyExists(AccountAlreadyExistsException ex) {
        return problem(HttpStatus.CONFLICT, "Compte déjà existant", ex.getMessage());
    }

    @ExceptionHandler(AccountNotActiveException.class)
    ProblemDetail handleAccountNotActive(AccountNotActiveException ex) {
        return problem(HttpStatus.CONFLICT, "Compte non actif", ex.getMessage());
    }

    @ExceptionHandler(InvalidLimitsException.class)
    ProblemDetail handleInvalidLimits(InvalidLimitsException ex) {
        return problem(HttpStatus.BAD_REQUEST, "Plafonds invalides", ex.getMessage());
    }

    @ExceptionHandler(UnsupportedCardTypeException.class)
    ProblemDetail handleUnsupportedCardType(UnsupportedCardTypeException ex) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "Type de carte non supporté", ex.getMessage());
    }

    @ExceptionHandler(VirtualCardCurrencyException.class)
    ProblemDetail handleVirtualCardCurrency(VirtualCardCurrencyException ex) {
        return problem(HttpStatus.UNPROCESSABLE_ENTITY, "Devise du compte non éligible", ex.getMessage());
    }

    @ExceptionHandler(IdempotencyConflictException.class)
    ProblemDetail handleIdempotencyConflict(IdempotencyConflictException ex) {
        ProblemDetail problem = problem(
                HttpStatus.CONFLICT, "Idempotency conflict", "transactionId was already used with a different payload");
        problem.setProperty("code", "IDEMPOTENCY_CONFLICT");
        problem.setProperty("transactionId", ex.getTransactionId());
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(TransactionNotFoundException.class)
    ProblemDetail handleTransactionNotFound(TransactionNotFoundException ex) {
        ProblemDetail problem = problem(HttpStatus.NOT_FOUND, "Transaction not found", ex.getMessage());
        problem.setProperty("code", "TRANSACTION_NOT_FOUND");
        problem.setProperty("transactionId", ex.getTransactionId());
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(InvalidTransactionStateException.class)
    ProblemDetail handleInvalidTransactionState(InvalidTransactionStateException ex) {
        ProblemDetail problem = problem(HttpStatus.CONFLICT, "Invalid state", ex.getMessage());
        problem.setProperty("code", "INVALID_STATE");
        problem.setProperty("transactionId", ex.getTransactionId());
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(AmountExceededException.class)
    ProblemDetail handleAmountExceeded(AmountExceededException ex) {
        ProblemDetail problem = problem(HttpStatus.CONFLICT, "Amount exceeded", ex.getMessage());
        problem.setProperty("code", "AMOUNT_EXCEEDED");
        problem.setProperty("transactionId", ex.getTransactionId());
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(AuthorizationRequestMismatchException.class)
    ProblemDetail handleAuthorizationRequestMismatch(AuthorizationRequestMismatchException ex) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Invalid request", ex.getMessage());
        problem.setProperty("code", "VALIDATION_ERROR");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    /** CFL-62 : nom de fichier invalide, ou numéro déjà dépassé. La demande est fausse, pas le serveur. */
    @ExceptionHandler(SettlementValidationException.class)
    ProblemDetail handleSettlementValidation(SettlementValidationException ex) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Fichier de compensation refusé", ex.getMessage());
        problem.setProperty("code", "VALIDATION_ERROR");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(MissingAuthorizationCvvException.class)
    ProblemDetail handleMissingAuthorizationCvv(MissingAuthorizationCvvException ex) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Invalid request", ex.getMessage());
        problem.setProperty("code", "VALIDATION_ERROR");
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    @ExceptionHandler(UnmappedAuthorizationOutcomeException.class)
    ProblemDetail handleUnmappedAuthorizationOutcome(UnmappedAuthorizationOutcomeException ex) {
        log.error(
                "Authorization outcome has no agreed refusal-code mapping: transactionId={} reason={}",
                ex.getTransactionId(),
                ex.getReason());
        ProblemDetail problem = problem(
                HttpStatus.SERVICE_UNAVAILABLE,
                "Authorization outcome unavailable",
                "No agreed refusal code exists for this business outcome; authorization was not completed");
        problem.setProperty("code", "SERVICE_UNAVAILABLE");
        problem.setProperty("transactionId", ex.getTransactionId());
        problem.setProperty("timestamp", Instant.now());
        return problem;
    }

    /** Validation du corps : on liste champ -> message, sans jamais renvoyer la valeur refusée  */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Validation échouée", "Requête invalide");
        problem.setProperty("errors", errors);
        problem.setProperty("code", "VALIDATION_ERROR");
        problem.setProperty("timestamp", Instant.now());
        return handleExceptionInternal(ex, problem, headers, HttpStatus.BAD_REQUEST, request);
    }

    @Override
    protected ResponseEntity<Object> handleHttpMessageNotReadable(
            HttpMessageNotReadableException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return validationError(ex, headers, request);
    }

    @Override
    protected ResponseEntity<Object> handleServletRequestBindingException(
            ServletRequestBindingException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return validationError(ex, headers, request);
    }

    @Override
    protected ResponseEntity<Object> handleTypeMismatch(
            TypeMismatchException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        return validationError(ex, headers, request);
    }

    private ResponseEntity<Object> validationError(Exception exception, HttpHeaders headers, WebRequest request) {
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Invalid request", "Request is invalid");
        problem.setProperty("code", "VALIDATION_ERROR");
        problem.setProperty("timestamp", Instant.now());
        return handleExceptionInternal(exception, problem, headers, HttpStatus.BAD_REQUEST, request);
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}