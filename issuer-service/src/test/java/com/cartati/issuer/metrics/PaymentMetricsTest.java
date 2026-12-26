package com.cartati.issuer.metrics;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.issuer.authorization.IdempotencyConflictException;
import com.cartati.issuer.authorization.InvalidTransactionStateException;
import com.cartati.issuer.settlement.AmountExceededException;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.actuate.observability.AutoConfigureObservability;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

/**
 * Unit tests for {@link PaymentMetrics} using {@link SimpleMeterRegistry} (no Spring context).
 * A nested {@link PrometheusEndpointTest} verifies the live {@code /actuator/prometheus} endpoint.
 */
class PaymentMetricsTest {

    private MeterRegistry registry;
    private PaymentMetrics metrics;

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new PaymentMetrics(registry);
    }

    // -------------------------------------------------------------------------
    // authorizationOutcome mapping
    // -------------------------------------------------------------------------

    @Test
    void authorizationOutcome_autorisee_isApproved() {
        assertThat(PaymentMetrics.authorizationOutcome("AUTORISEE"))
                .isEqualTo(PaymentMetrics.OUTCOME_APPROVED);
    }

    @Test
    void authorizationOutcome_enAttente_isPendingOtp() {
        assertThat(PaymentMetrics.authorizationOutcome("EN_ATTENTE"))
                .isEqualTo(PaymentMetrics.OUTCOME_PENDING_OTP);
    }

    @Test
    void authorizationOutcome_refusee_isRefused() {
        assertThat(PaymentMetrics.authorizationOutcome("REFUSEE"))
                .isEqualTo(PaymentMetrics.OUTCOME_REFUSED);
    }

    @Test
    void authorizationOutcome_null_isError() {
        assertThat(PaymentMetrics.authorizationOutcome(null))
                .isEqualTo(PaymentMetrics.OUTCOME_ERROR);
    }

    @Test
    void authorizationOutcome_unknownStatus_isError() {
        assertThat(PaymentMetrics.authorizationOutcome("CAPTUREE"))
                .isEqualTo(PaymentMetrics.OUTCOME_ERROR);
    }

    // -------------------------------------------------------------------------
    // exceptionOutcome mapping
    // -------------------------------------------------------------------------

    @Test
    void exceptionOutcome_idempotencyConflict_isConflict() {
        assertThat(PaymentMetrics.exceptionOutcome(new IdempotencyConflictException(UUID.randomUUID())))
                .isEqualTo(PaymentMetrics.OUTCOME_CONFLICT);
    }

    @Test
    void exceptionOutcome_invalidTransactionState_isInvalidState() {
        assertThat(PaymentMetrics.exceptionOutcome(new InvalidTransactionStateException(UUID.randomUUID())))
                .isEqualTo(PaymentMetrics.OUTCOME_INVALID_STATE);
    }

    @Test
    void exceptionOutcome_amountExceeded_isInvalidState() {
        assertThat(PaymentMetrics.exceptionOutcome(new AmountExceededException(UUID.randomUUID())))
                .isEqualTo(PaymentMetrics.OUTCOME_INVALID_STATE);
    }

    @Test
    void exceptionOutcome_genericRuntimeException_isError() {
        assertThat(PaymentMetrics.exceptionOutcome(new RuntimeException("db down")))
                .isEqualTo(PaymentMetrics.OUTCOME_ERROR);
    }

    @Test
    void exceptionOutcome_null_isError() {
        assertThat(PaymentMetrics.exceptionOutcome(null))
                .isEqualTo(PaymentMetrics.OUTCOME_ERROR);
    }

    // -------------------------------------------------------------------------
    // Authorization recording — approved
    // -------------------------------------------------------------------------

    @Test
    void recordAuthorization_approved_incrementsApprovedCounterAndTimer() {
        long start = System.nanoTime() - TimeUnit.MILLISECONDS.toNanos(5);
        metrics.recordAuthorization(start, "AUTORISEE");

        assertCounter(PaymentMetrics.OP_AUTHORIZATION, PaymentMetrics.OUTCOME_APPROVED, 1.0);
        assertCounter(PaymentMetrics.OP_AUTHORIZATION, PaymentMetrics.OUTCOME_REFUSED, 0.0);
        assertCounter(PaymentMetrics.OP_AUTHORIZATION, PaymentMetrics.OUTCOME_PENDING_OTP, 0.0);
        assertTimerCount(PaymentMetrics.OP_AUTHORIZATION, 1);
        assertTimerTotalAtLeastNanos(PaymentMetrics.OP_AUTHORIZATION,
                TimeUnit.MILLISECONDS.toNanos(5));
    }

    // -------------------------------------------------------------------------
    // Authorization recording — pending OTP
    // -------------------------------------------------------------------------

    @Test
    void recordAuthorization_pendingOtp_incrementsPendingOtpCounter() {
        metrics.recordAuthorization(System.nanoTime(), "EN_ATTENTE");

        assertCounter(PaymentMetrics.OP_AUTHORIZATION, PaymentMetrics.OUTCOME_PENDING_OTP, 1.0);
        assertCounter(PaymentMetrics.OP_AUTHORIZATION, PaymentMetrics.OUTCOME_APPROVED, 0.0);
        assertTimerCount(PaymentMetrics.OP_AUTHORIZATION, 1);
    }

    // -------------------------------------------------------------------------
    // Authorization recording — refused
    // -------------------------------------------------------------------------

    @Test
    void recordAuthorization_refused_incrementsRefusedCounter() {
        metrics.recordAuthorization(System.nanoTime(), "REFUSEE");

        assertCounter(PaymentMetrics.OP_AUTHORIZATION, PaymentMetrics.OUTCOME_REFUSED, 1.0);
        assertCounter(PaymentMetrics.OP_AUTHORIZATION, PaymentMetrics.OUTCOME_APPROVED, 0.0);
        assertTimerCount(PaymentMetrics.OP_AUTHORIZATION, 1);
    }

    // -------------------------------------------------------------------------
    // Authorization recording — technical failure
    // -------------------------------------------------------------------------

    @Test
    void recordAuthorizationError_technicalException_incrementsErrorCounterAndTimer() {
        long start = System.nanoTime() - TimeUnit.MILLISECONDS.toNanos(3);
        metrics.recordAuthorizationError(start, new RuntimeException("db timeout"));

        assertCounter(PaymentMetrics.OP_AUTHORIZATION, PaymentMetrics.OUTCOME_ERROR, 1.0);
        assertCounter(PaymentMetrics.OP_AUTHORIZATION, PaymentMetrics.OUTCOME_APPROVED, 0.0);
        assertTimerCount(PaymentMetrics.OP_AUTHORIZATION, 1);
        assertTimerTotalAtLeastNanos(PaymentMetrics.OP_AUTHORIZATION,
                TimeUnit.MILLISECONDS.toNanos(3));
    }

    // -------------------------------------------------------------------------
    // Authorization recording — business conflict
    // -------------------------------------------------------------------------

    @Test
    void recordAuthorizationError_idempotencyConflict_incrementsConflictCounter() {
        metrics.recordAuthorizationError(System.nanoTime(),
                new IdempotencyConflictException(UUID.randomUUID()));

        assertCounter(PaymentMetrics.OP_AUTHORIZATION, PaymentMetrics.OUTCOME_CONFLICT, 1.0);
        assertCounter(PaymentMetrics.OP_AUTHORIZATION, PaymentMetrics.OUTCOME_ERROR, 0.0);
        assertTimerCount(PaymentMetrics.OP_AUTHORIZATION, 1);
    }

    // -------------------------------------------------------------------------
    // Capture recording — approved
    // -------------------------------------------------------------------------

    @Test
    void recordCapture_approved_incrementsApprovedCounterAndTimer() {
        long start = System.nanoTime() - TimeUnit.MILLISECONDS.toNanos(4);
        metrics.recordCapture(start);

        assertCounter(PaymentMetrics.OP_CAPTURE, PaymentMetrics.OUTCOME_APPROVED, 1.0);
        assertTimerCount(PaymentMetrics.OP_CAPTURE, 1);
        assertTimerTotalAtLeastNanos(PaymentMetrics.OP_CAPTURE,
                TimeUnit.MILLISECONDS.toNanos(4));
    }

    // -------------------------------------------------------------------------
    // Capture recording — invalid state
    // -------------------------------------------------------------------------

    @Test
    void recordCaptureError_invalidState_incrementsInvalidStateCounterAndTimer() {
        long start = System.nanoTime() - TimeUnit.MILLISECONDS.toNanos(2);
        metrics.recordCaptureError(start, new InvalidTransactionStateException(UUID.randomUUID()));

        assertCounter(PaymentMetrics.OP_CAPTURE, PaymentMetrics.OUTCOME_INVALID_STATE, 1.0);
        assertCounter(PaymentMetrics.OP_CAPTURE, PaymentMetrics.OUTCOME_APPROVED, 0.0);
        assertTimerCount(PaymentMetrics.OP_CAPTURE, 1);
        assertTimerTotalAtLeastNanos(PaymentMetrics.OP_CAPTURE,
                TimeUnit.MILLISECONDS.toNanos(2));
    }

    @Test
    void recordCaptureError_amountExceeded_incrementsInvalidStateCounter() {
        metrics.recordCaptureError(System.nanoTime(), new AmountExceededException(UUID.randomUUID()));

        assertCounter(PaymentMetrics.OP_CAPTURE, PaymentMetrics.OUTCOME_INVALID_STATE, 1.0);
        assertCounter(PaymentMetrics.OP_CAPTURE, PaymentMetrics.OUTCOME_ERROR, 0.0);
    }

    @Test
    void recordCaptureError_technicalException_incrementsErrorCounter() {
        metrics.recordCaptureError(System.nanoTime(), new RuntimeException("lock timeout"));

        assertCounter(PaymentMetrics.OP_CAPTURE, PaymentMetrics.OUTCOME_ERROR, 1.0);
        assertCounter(PaymentMetrics.OP_CAPTURE, PaymentMetrics.OUTCOME_APPROVED, 0.0);
    }

    // -------------------------------------------------------------------------
    // Refund recording — approved
    // -------------------------------------------------------------------------

    @Test
    void recordRefund_approved_incrementsApprovedCounterAndTimer() {
        long start = System.nanoTime() - TimeUnit.MILLISECONDS.toNanos(2);
        metrics.recordRefund(start);

        assertCounter(PaymentMetrics.OP_REFUND, PaymentMetrics.OUTCOME_APPROVED, 1.0);
        assertTimerCount(PaymentMetrics.OP_REFUND, 1);
        assertTimerTotalAtLeastNanos(PaymentMetrics.OP_REFUND,
                TimeUnit.MILLISECONDS.toNanos(2));
    }

    // -------------------------------------------------------------------------
    // Refund recording — business conflict
    // -------------------------------------------------------------------------

    @Test
    void recordRefundError_idempotencyConflict_incrementsConflictCounter() {
        metrics.recordRefundError(System.nanoTime(),
                new IdempotencyConflictException(UUID.randomUUID()));

        assertCounter(PaymentMetrics.OP_REFUND, PaymentMetrics.OUTCOME_CONFLICT, 1.0);
        assertCounter(PaymentMetrics.OP_REFUND, PaymentMetrics.OUTCOME_APPROVED, 0.0);
        assertTimerCount(PaymentMetrics.OP_REFUND, 1);
    }

    @Test
    void recordRefundError_technicalException_incrementsErrorCounter() {
        metrics.recordRefundError(System.nanoTime(), new RuntimeException("connection lost"));

        assertCounter(PaymentMetrics.OP_REFUND, PaymentMetrics.OUTCOME_ERROR, 1.0);
    }

    // -------------------------------------------------------------------------
    // Exactly-once recording
    // -------------------------------------------------------------------------

    @Test
    void multipleAuthorizationCalls_accumulateCorrectly() {
        metrics.recordAuthorization(System.nanoTime(), "AUTORISEE");
        metrics.recordAuthorization(System.nanoTime(), "AUTORISEE");
        metrics.recordAuthorization(System.nanoTime(), "REFUSEE");

        assertCounter(PaymentMetrics.OP_AUTHORIZATION, PaymentMetrics.OUTCOME_APPROVED, 2.0);
        assertCounter(PaymentMetrics.OP_AUTHORIZATION, PaymentMetrics.OUTCOME_REFUSED, 1.0);
        assertTimerCount(PaymentMetrics.OP_AUTHORIZATION, 3);
    }

    @Test
    void captureAndRefundCounters_areIndependent() {
        metrics.recordCapture(System.nanoTime());
        metrics.recordRefund(System.nanoTime());
        metrics.recordRefund(System.nanoTime());

        assertCounter(PaymentMetrics.OP_CAPTURE, PaymentMetrics.OUTCOME_APPROVED, 1.0);
        assertCounter(PaymentMetrics.OP_REFUND, PaymentMetrics.OUTCOME_APPROVED, 2.0);
        assertTimerCount(PaymentMetrics.OP_CAPTURE, 1);
        assertTimerCount(PaymentMetrics.OP_REFUND, 2);
    }

    @Test
    void authorizationCounter_doesNotCrossContaminateCaptureOrRefund() {
        metrics.recordAuthorization(System.nanoTime(), "AUTORISEE");

        assertCounter(PaymentMetrics.OP_CAPTURE, PaymentMetrics.OUTCOME_APPROVED, 0.0);
        assertCounter(PaymentMetrics.OP_REFUND, PaymentMetrics.OUTCOME_APPROVED, 0.0);
        assertTimerCount(PaymentMetrics.OP_CAPTURE, 0);
        assertTimerCount(PaymentMetrics.OP_REFUND, 0);
    }

    // -------------------------------------------------------------------------
    // Idempotent replay: contributes to duration, does not add a second outcome count
    // (verified via the authorizationOutcome mapping — replay calls recordAuthorization
    // with the same status as the original, so the counter increments once per call;
    // the caller in AuthorizationService only calls recordAuthorization once per authorize())
    // -------------------------------------------------------------------------

    @Test
    void singleRecordAuthorizationCall_producesExactlyOneTimerObservationAndOneCounterIncrement() {
        metrics.recordAuthorization(System.nanoTime(), "AUTORISEE");

        assertTimerCount(PaymentMetrics.OP_AUTHORIZATION, 1);
        assertCounter(PaymentMetrics.OP_AUTHORIZATION, PaymentMetrics.OUTCOME_APPROVED, 1.0);
    }

    @Test
    void singleRecordCaptureCall_producesExactlyOneTimerObservationAndOneCounterIncrement() {
        metrics.recordCapture(System.nanoTime());

        assertTimerCount(PaymentMetrics.OP_CAPTURE, 1);
        assertCounter(PaymentMetrics.OP_CAPTURE, PaymentMetrics.OUTCOME_APPROVED, 1.0);
    }

    // -------------------------------------------------------------------------
    // Duration recording for both success and failure
    // -------------------------------------------------------------------------

    @Test
    void durationIsPositiveForSuccessfulAuthorization() {
        long start = System.nanoTime() - TimeUnit.MILLISECONDS.toNanos(10);
        metrics.recordAuthorization(start, "AUTORISEE");

        assertTimerTotalAtLeastNanos(PaymentMetrics.OP_AUTHORIZATION,
                TimeUnit.MILLISECONDS.toNanos(10));
    }

    @Test
    void durationIsPositiveForFailedAuthorization() {
        long start = System.nanoTime() - TimeUnit.MILLISECONDS.toNanos(6);
        metrics.recordAuthorizationError(start, new RuntimeException("fail"));

        assertTimerTotalAtLeastNanos(PaymentMetrics.OP_AUTHORIZATION,
                TimeUnit.MILLISECONDS.toNanos(6));
    }

    @Test
    void durationIsPositiveForFailedCapture() {
        long start = System.nanoTime() - TimeUnit.MILLISECONDS.toNanos(4);
        metrics.recordCaptureError(start, new InvalidTransactionStateException(UUID.randomUUID()));

        assertTimerTotalAtLeastNanos(PaymentMetrics.OP_CAPTURE,
                TimeUnit.MILLISECONDS.toNanos(4));
    }

    @Test
    void durationIsPositiveForFailedRefund() {
        long start = System.nanoTime() - TimeUnit.MILLISECONDS.toNanos(3);
        metrics.recordRefundError(start, new AmountExceededException(UUID.randomUUID()));

        assertTimerTotalAtLeastNanos(PaymentMetrics.OP_REFUND,
                TimeUnit.MILLISECONDS.toNanos(3));
    }

    // -------------------------------------------------------------------------
    // Pre-registration: all label combinations exist from startup
    // -------------------------------------------------------------------------

    @Test
    void allLabelCombinations_arePreRegisteredAtStartup() {
        String[] operations = {
                PaymentMetrics.OP_AUTHORIZATION,
                PaymentMetrics.OP_CAPTURE,
                PaymentMetrics.OP_REFUND
        };
        String[] outcomes = {
                PaymentMetrics.OUTCOME_APPROVED,
                PaymentMetrics.OUTCOME_PENDING_OTP,
                PaymentMetrics.OUTCOME_REFUSED,
                PaymentMetrics.OUTCOME_CONFLICT,
                PaymentMetrics.OUTCOME_INVALID_STATE,
                PaymentMetrics.OUTCOME_ERROR
        };
        for (String op : operations) {
            assertThat(registry.find(PaymentMetrics.METRIC_DURATION)
                    .tag("operation", op).timer())
                    .as("timer pre-registered for operation=%s", op)
                    .isNotNull();
            for (String outcome : outcomes) {
                assertThat(registry.find(PaymentMetrics.METRIC_TOTAL)
                        .tag("operation", op).tag("outcome", outcome).counter())
                        .as("counter pre-registered for operation=%s outcome=%s", op, outcome)
                        .isNotNull();
            }
        }
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void assertCounter(String operation, String outcome, double expected) {
        Counter counter = registry.find(PaymentMetrics.METRIC_TOTAL)
                .tag("operation", operation)
                .tag("outcome", outcome)
                .counter();
        assertThat(counter)
                .as("counter[operation=%s, outcome=%s] must exist", operation, outcome)
                .isNotNull();
        assertThat(counter.count())
                .as("counter[operation=%s, outcome=%s]", operation, outcome)
                .isEqualTo(expected);
    }

    private void assertTimerCount(String operation, long expectedCount) {
        Timer timer = registry.find(PaymentMetrics.METRIC_DURATION)
                .tag("operation", operation)
                .timer();
        assertThat(timer)
                .as("timer[operation=%s] must exist", operation)
                .isNotNull();
        assertThat(timer.count())
                .as("timer[operation=%s] count", operation)
                .isEqualTo(expectedCount);
    }

    private void assertTimerTotalAtLeastNanos(String operation, long minNanos) {
        Timer timer = registry.find(PaymentMetrics.METRIC_DURATION)
                .tag("operation", operation)
                .timer();
        assertThat(timer).isNotNull();
        assertThat(timer.totalTime(TimeUnit.NANOSECONDS))
                .as("timer[operation=%s] total must be >= %d ns", operation, minNanos)
                .isGreaterThanOrEqualTo(minNanos);
    }

    // =========================================================================
    // Integration test: Prometheus endpoint (full Spring context, H2)
    // =========================================================================

    @SpringBootTest
    @AutoConfigureMockMvc
    @AutoConfigureObservability
    static class PrometheusEndpointTest {

        @Autowired
        private MockMvc mockMvc;

        @Autowired
        private PaymentMetrics paymentMetrics;

        @Test
        void prometheusEndpoint_isReachableAndReturns200() throws Exception {
            mockMvc.perform(get("/actuator/prometheus"))
                    .andExpect(status().isOk());
        }

        @Test
        void prometheusEndpoint_exposesDurationMetricName() throws Exception {
            paymentMetrics.recordAuthorization(System.nanoTime() - 1_000_000L, "AUTORISEE");

            mockMvc.perform(get("/actuator/prometheus"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(
                            Matchers.containsString("cartati_payment_operation_duration_seconds")));
        }

        @Test
        void prometheusEndpoint_exposesTotalMetricName() throws Exception {
            paymentMetrics.recordAuthorization(System.nanoTime() - 1_000_000L, "REFUSEE");

            mockMvc.perform(get("/actuator/prometheus"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(
                            Matchers.containsString("cartati_payment_operation_total")));
        }

        @Test
        void prometheusEndpoint_containsAllOperationLabels() throws Exception {
            mockMvc.perform(get("/actuator/prometheus"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(
                            Matchers.containsString("operation=\"authorization\"")))
                    .andExpect(content().string(
                            Matchers.containsString("operation=\"capture\"")))
                    .andExpect(content().string(
                            Matchers.containsString("operation=\"refund\"")));
        }

        @Test
        void prometheusEndpoint_containsAllOutcomeLabels() throws Exception {
            mockMvc.perform(get("/actuator/prometheus"))
                    .andExpect(status().isOk())
                    .andExpect(content().string(
                            Matchers.containsString("outcome=\"approved\"")))
                    .andExpect(content().string(
                            Matchers.containsString("outcome=\"refused\"")))
                    .andExpect(content().string(
                            Matchers.containsString("outcome=\"pending_otp\"")))
                    .andExpect(content().string(
                            Matchers.containsString("outcome=\"conflict\"")))
                    .andExpect(content().string(
                            Matchers.containsString("outcome=\"invalid_state\"")))
                    .andExpect(content().string(
                            Matchers.containsString("outcome=\"error\"")));
        }

        @Test
        void prometheusEndpoint_doesNotContainSensitiveIdentifiers() throws Exception {
            String body = mockMvc.perform(get("/actuator/prometheus"))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();

            // No UUID-shaped value must appear as a Prometheus label value.
            assertThat(body).doesNotContainPattern(
                    "=\"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\"");
        }
    }
}
