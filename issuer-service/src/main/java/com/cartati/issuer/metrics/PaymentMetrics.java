package com.cartati.issuer.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import java.util.concurrent.TimeUnit;
import org.springframework.stereotype.Component;

/**
 * Application-level payment metrics for the Issuer Service.
 *
 * <p>Two instruments are published:
 * <ul>
 *   <li>{@code cartati_payment_operation_duration_seconds} — Timer, one series per operation.</li>
 *   <li>{@code cartati_payment_operation_total} — Counter, one series per (operation, outcome).</li>
 * </ul>
 *
 * <p>Labels are strictly bounded — no identifier, PAN, CVV, OTP or transaction ID is ever used:
 * <ul>
 *   <li>{@code operation}: {@code authorization}, {@code capture}, {@code refund}</li>
 *   <li>{@code outcome}: {@code approved}, {@code pending_otp}, {@code refused},
 *       {@code conflict}, {@code invalid_state}, {@code error}</li>
 * </ul>
 *
 * <p>Services record successful outcomes only after the operation transaction commits. Successful
 * idempotent replays record duration after the replay lookup completes, without incrementing the
 * outcome counter. Failed operations are recorded after their transaction has rolled back.
 */
@Component
public class PaymentMetrics {

    static final String METRIC_DURATION = "cartati_payment_operation_duration_seconds";
    static final String METRIC_TOTAL    = "cartati_payment_operation_total";

    static final String OP_AUTHORIZATION = "authorization";
    static final String OP_CAPTURE       = "capture";
    static final String OP_REFUND        = "refund";

    static final String OUTCOME_APPROVED      = "approved";
    static final String OUTCOME_PENDING_OTP   = "pending_otp";
    static final String OUTCOME_REFUSED       = "refused";
    static final String OUTCOME_CONFLICT      = "conflict";
    static final String OUTCOME_INVALID_STATE = "invalid_state";
    static final String OUTCOME_ERROR         = "error";

    private final MeterRegistry registry;

    public PaymentMetrics(MeterRegistry registry) {
        this.registry = registry;
        // Pre-register every (operation, outcome) combination so Prometheus sees all series
        // from the first scrape, even before any payment has been processed.
        for (String op : new String[]{OP_AUTHORIZATION, OP_CAPTURE, OP_REFUND}) {
            timer(op);
            for (String outcome : new String[]{
                    OUTCOME_APPROVED, OUTCOME_PENDING_OTP, OUTCOME_REFUSED,
                    OUTCOME_CONFLICT, OUTCOME_INVALID_STATE, OUTCOME_ERROR}) {
                counter(op, outcome);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Authorization
    // -------------------------------------------------------------------------

    /**
     * Records a newly completed authorization after its transaction commits.
     *
     * @param startNanos {@code System.nanoTime()} captured before the TransactionTemplate call
     * @param status     {@code AuthorizationResponse.status()} —
     *                   {@code "AUTORISEE"}, {@code "EN_ATTENTE"} or {@code "REFUSEE"}
     */
    public void recordAuthorization(long startNanos, String status) {
        record(OP_AUTHORIZATION, authorizationOutcome(status), startNanos);
    }

    /** Records only the duration of a successful idempotent authorization replay. */
    public void recordAuthorizationReplay(long startNanos) {
        recordDuration(OP_AUTHORIZATION, startNanos);
    }

    /**
     * Records a failed authorization (exception escaped the service method, transaction rolled back).
     *
     * @param startNanos {@code System.nanoTime()} captured before the TransactionTemplate call
     * @param ex         the exception that was thrown
     */
    public void recordAuthorizationError(long startNanos, Throwable ex) {
        record(OP_AUTHORIZATION, exceptionOutcome(ex), startNanos);
    }

    // -------------------------------------------------------------------------
    // Capture
    // -------------------------------------------------------------------------

    /** Records a newly completed capture after its transaction commits. */
    public void recordCapture(long startNanos) {
        record(OP_CAPTURE, OUTCOME_APPROVED, startNanos);
    }

    /** Records only the duration of a successful idempotent capture replay. */
    public void recordCaptureReplay(long startNanos) {
        recordDuration(OP_CAPTURE, startNanos);
    }

    /** Records a failed capture (exception escaped the service method). */
    public void recordCaptureError(long startNanos, Throwable ex) {
        record(OP_CAPTURE, exceptionOutcome(ex), startNanos);
    }

    // -------------------------------------------------------------------------
    // Refund
    // -------------------------------------------------------------------------

    /** Records a newly completed refund after its transaction commits. */
    public void recordRefund(long startNanos) {
        record(OP_REFUND, OUTCOME_APPROVED, startNanos);
    }

    /** Records only the duration of a successful idempotent refund replay. */
    public void recordRefundReplay(long startNanos) {
        recordDuration(OP_REFUND, startNanos);
    }

    /** Records a failed refund (exception escaped the service method). */
    public void recordRefundError(long startNanos, Throwable ex) {
        record(OP_REFUND, exceptionOutcome(ex), startNanos);
    }

    // -------------------------------------------------------------------------
    // Internal helpers — package-private for unit testing
    // -------------------------------------------------------------------------

    private void record(String operation, String outcome, long startNanos) {
        recordDuration(operation, startNanos);
        counter(operation, outcome).increment();
    }

    private void recordDuration(String operation, long startNanos) {
        long elapsedNanos = System.nanoTime() - startNanos;
        timer(operation).record(elapsedNanos, TimeUnit.NANOSECONDS);
    }

    private Timer timer(String operation) {
        return Timer.builder(METRIC_DURATION)
                .description("Payment operation processing duration at the issuer")
                .tag("operation", operation)
                .register(registry);
    }

    private Counter counter(String operation, String outcome) {
        return Counter.builder(METRIC_TOTAL)
                .description("Payment operation count by operation type and outcome")
                .tag("operation", operation)
                .tag("outcome", outcome)
                .register(registry);
    }

    /**
     * Maps an {@code AuthorizationResponse.status()} string to an outcome label.
     * Any unrecognised status is treated as a technical error.
     */
    static String authorizationOutcome(String status) {
        if (status == null) {
            return OUTCOME_ERROR;
        }
        return switch (status) {
            case "AUTORISEE"  -> OUTCOME_APPROVED;
            case "EN_ATTENTE" -> OUTCOME_PENDING_OTP;
            case "REFUSEE"    -> OUTCOME_REFUSED;
            default           -> OUTCOME_ERROR;
        };
    }

    /**
     * Maps a thrown exception to a bounded outcome label.
     * Business exceptions that represent caller errors get their own labels;
     * everything else is {@code error}.
     */
    static String exceptionOutcome(Throwable ex) {
        if (ex == null) {
            return OUTCOME_ERROR;
        }
        return switch (ex.getClass().getSimpleName()) {
            case "IdempotencyConflictException"                -> OUTCOME_CONFLICT;
            case "InvalidTransactionStateException",
                 "AmountExceededException"                     -> OUTCOME_INVALID_STATE;
            default                                            -> OUTCOME_ERROR;
        };
    }
}
