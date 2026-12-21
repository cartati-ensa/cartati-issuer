package com.cartati.issuer.authorization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.servlet.ServletException;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class AuthorizationMdcFilterTest {

    private static final String TRANSACTION_ID = "cccc0001-0000-0000-0000-000000000001";
    private static final String CORRELATION_ID = "cfl50-revue";
    private final AuthorizationMdcFilter filter = new AuthorizationMdcFilter();

    @BeforeEach
    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "/api/v1/authorizations", "/api/v1/captures", "/api/v1/refunds", "/api/v1/reversals"
    })
    void paymentRoutesExposeCorrelationDuringRequestAndCleanItAfterward(String uri) throws Exception {
        MockHttpServletRequest request = request(uri);
        AtomicBoolean called = new AtomicBoolean();

        filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> {
            called.set(true);
            assertThat(MDC.get("transactionId")).isEqualTo(TRANSACTION_ID);
            assertThat(MDC.get("correlationId")).isEqualTo(CORRELATION_ID);
        });

        assertThat(called.get()).isTrue();
        assertThat(MDC.get("transactionId")).isNull();
        assertThat(MDC.get("correlationId")).isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/api/v1/captures", "/api/v1/refunds", "/api/v1/reversals"})
    void failedPaymentRequestStillCleansCorrelation(String uri) {
        assertThatThrownBy(() -> filter.doFilter(request(uri), new MockHttpServletResponse(), (req, res) -> {
            assertThat(MDC.get("transactionId")).isEqualTo(TRANSACTION_ID);
            assertThat(MDC.get("correlationId")).isEqualTo(CORRELATION_ID);
            throw new ServletException("test");
        })).isInstanceOf(ServletException.class);

        assertThat(MDC.get("transactionId")).isNull();
        assertThat(MDC.get("correlationId")).isNull();
    }

    @Test
    void unrelatedRouteDoesNotPopulatePaymentCorrelation() throws Exception {
        filter.doFilter(request("/actuator/health"), new MockHttpServletResponse(), (req, res) -> {
            assertThat(MDC.get("transactionId")).isNull();
            assertThat(MDC.get("correlationId")).isNull();
        });
    }

    private MockHttpServletRequest request(String uri) {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", uri);
        request.addHeader("X-Transaction-Id", TRANSACTION_ID);
        request.addHeader("X-Correlation-Id", CORRELATION_ID);
        return request;
    }
}
