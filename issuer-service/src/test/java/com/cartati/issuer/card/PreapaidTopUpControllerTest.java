package com.cartati.issuer.card;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.security.TestJwt;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties =
        "bankati.jwt.secret=" + TestJwt.SECRET)
class PrepaidTopUpControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CardIssuanceService issuanceService;

    private UUID ownerId;
    private String cardToken;
    private String url;

    @BeforeEach
    void setUp() {

        ownerId = UUID.randomUUID();

        Account account = new Account(
                "ACC-" + UUID.randomUUID(),
                "Test Holder",
                new BigDecimal("3000.00"),
                BigDecimal.ZERO,
                "MAD",
                AccountStatus.ACTIVE);

        account.setOwnerUserId(ownerId);

        accountRepository.saveAndFlush(account);

        IssuedCardResponse issued =
                issuanceService.issueCard(
                        new IssueCardRequest(
                                account.getAccountNumber(),
                                CardType.PREPAID,
                                100_000L,
                                500_000L));

        cardToken = issued.cardToken();

        url = "/api/v1/cardholder/cards/"
                + cardToken + "/top-up";
    }

    private MockHttpServletRequestBuilder request(long amount) {

        return post(url)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "transactionId": "%s",
                          "amountCents": %d
                        }
                        """.formatted(UUID.randomUUID(), amount));
    }

    @Test
    void shouldTopUpSuccessfully() throws Exception {

        mockMvc.perform(request(30_000L)
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("CLIENT", ownerId)))

                .andExpect(status().isOk())
                .andExpect(header().string(
                        "Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.cardToken").value(cardToken))
                .andExpect(jsonPath("$.amountCents").value(30000))
                .andExpect(jsonPath("$.balanceCents").value(30000))
                .andExpect(jsonPath("$.availableBalanceCents")
                        .value(30000))
                .andExpect(jsonPath("$.transactionId").exists())
                .andExpect(jsonPath("$.processedAt").exists())
                .andExpect(jsonPath("$.pan").doesNotExist())
                .andExpect(jsonPath("$.cvv").doesNotExist());
    }

    @Test
    void shouldRejectMissingJwt() throws Exception {

        mockMvc.perform(request(30_000L))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectInvalidJwt() throws Exception {

        mockMvc.perform(request(30_000L)
                        .header(HttpHeaders.AUTHORIZATION,
                                "Bearer invalid-token"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectAgent() throws Exception {

        mockMvc.perform(request(30_000L)
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("AGENT")))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectAdmin() throws Exception {

        mockMvc.perform(request(30_000L)
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("ADMIN")))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectAnotherOwner() throws Exception {

        mockMvc.perform(request(30_000L)
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("CLIENT",
                                        UUID.randomUUID())))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldRejectNegativeAmount() throws Exception {

        mockMvc.perform(request(-100L)
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("CLIENT", ownerId)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void shouldRejectExceededLimit() throws Exception {

        mockMvc.perform(request(200_001L)
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("CLIENT", ownerId)))
                .andExpect(status().isConflict());
    }
}