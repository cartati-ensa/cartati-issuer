package com.cartati.issuer.exception;

import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Traduit les exceptions métier en réponses HTTP (format RFC 7807 « problem details »). */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(AccountNotFoundException.class)
    ProblemDetail handleAccountNotFound(AccountNotFoundException ex) {
        return problem(HttpStatus.NOT_FOUND, "Compte introuvable", ex.getMessage());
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

    /** Validation du corps : on liste champ -> message, sans jamais renvoyer la valeur refusée  */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex, HttpHeaders headers, HttpStatusCode status, WebRequest request) {
        Map<String, String> errors = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors()
                .forEach(error -> errors.putIfAbsent(error.getField(), error.getDefaultMessage()));
        ProblemDetail problem = problem(HttpStatus.BAD_REQUEST, "Validation échouée", "Requête invalide");
        problem.setProperty("errors", errors);
        return handleExceptionInternal(ex, problem, headers, HttpStatus.BAD_REQUEST, request);
    }

    private static ProblemDetail problem(HttpStatus status, String title, String detail) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(status, detail);
        problem.setTitle(title);
        return problem;
    }
}