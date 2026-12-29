package com.cartati.issuer.wallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withResourceNotFound;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

/** CFL-55 : les échanges avec token-service suivent contracts/tokenization.md. */
class TokenClientTest {

    private static final String TOKENS = "http://token-service/api/v1/tokens";

    private final RestClient.Builder builder = RestClient.builder();
    private final MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
    private final TokenClient client = new TokenClient(builder);

    @Test
    void exchangesTheNumberForAToken() {
        server.expect(requestTo(TOKENS)).andExpect(method(HttpMethod.POST))
                .andExpect(content().json("""
                        {"pan":"4000001234567899","expiryMonth":9,"expiryYear":2030}""", true))
                .andRespond(withSuccess("""
                        {"token":"tok_1","maskedPan":"400000******7899","expiryMonth":9,"expiryYear":2030}""",
                        MediaType.APPLICATION_JSON));

        assertThat(client.tokenize("4000001234567899", 9, 2030)).isEqualTo("tok_1");
        server.verify();
    }

    @Test
    void asksForANewCode() {
        server.expect(requestTo(TOKENS + "/tok_1/cryptograms")).andExpect(method(HttpMethod.POST))
                .andRespond(withSuccess("""
                        {"token":"tok_1","cryptogram":"ABCDEF01","expiresAt":"2026-12-30T10:02:00Z"}""",
                        MediaType.APPLICATION_JSON));

        assertThat(client.newCode("tok_1")).contains(
                new TokenClient.WalletCode("tok_1", "ABCDEF01", Instant.parse("2026-12-30T10:02:00Z")));
    }

    @Test
    void anUnknownTokenIsNotAFailure() {
        server.expect(requestTo(TOKENS + "/tok_1/cryptograms")).andRespond(withResourceNotFound());

        assertThat(client.newCode("tok_1")).isEmpty();
    }

    @Test
    void aFailureAnswers503() {
        server.expect(requestTo(TOKENS)).andRespond(withServerError());

        assertThatThrownBy(() -> client.tokenize("4000001234567899", 9, 2030))
                .isInstanceOfSatisfying(ResponseStatusException.class,
                        error -> assertThat(error.getStatusCode().value()).isEqualTo(503));
    }
}
