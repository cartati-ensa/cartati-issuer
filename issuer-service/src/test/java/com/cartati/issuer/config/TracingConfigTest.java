package com.cartati.issuer.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.micrometer.common.KeyValue;
import io.micrometer.observation.Observation;
import org.junit.jupiter.api.Test;
import org.springframework.http.server.observation.ServerRequestObservationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** CFL-63 : transactionId en tag des traces, sans numéro de compte. */
class TracingConfigTest {

    private static final String ID = "11111111-1111-4111-8111-111111111111";

    private final TracingConfig config = new TracingConfig();

    @Test
    void requestFromTheSwitchIsTagged() {
        assertEquals(ID, value(config.transactionIdTag().map(received("/api/v1/authorizations", ID)), "transactionId"));
        assertNull(value(config.transactionIdTag().map(received("/api/v1/authorizations", "pas-un-uuid")), "transactionId"));
    }

    @Test
    void accountNumberIsReplacedByTheRoute() {
        ServerRequestObservationContext context = received("/api/issuer/accounts/ACC-123456", ID);
        context.setPathPattern("/api/issuer/accounts/{accountNumber}");

        assertEquals("/api/issuer/accounts/{accountNumber}",
                value(config.hideAccountAndCardIdentifiers().map(context), "http.url"));
    }

    @Test
    void healthChecksAreIgnored() {
        assertFalse(config.ignoreTechnicalCalls().test("http.server.requests", received("/actuator/health", ID)));
    }

    private static String value(Observation.Context context, String key) {
        KeyValue value = context.getHighCardinalityKeyValue(key);
        return value == null ? null : value.getValue();
    }

    private static ServerRequestObservationContext received(String path, String transactionId) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
        request.addHeader("X-Transaction-Id", transactionId);
        return new ServerRequestObservationContext(request, new MockHttpServletResponse());
    }
}
