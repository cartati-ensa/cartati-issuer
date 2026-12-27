package com.cartati.issuer.card;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
@TestPropertySource(properties = {
        "bankati.jwt.secret=" + TestJwt.SECRET,
        "cartati.issuer.prepaid.anonymous-max-balance-cents=200000",
        "cartati.issuer.prepaid.verified-max-balance-cents=2000000"
})
class PrepaidLevelControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private CardRepository cardRepository;

    @Autowired
    private CardIssuanceService issuanceService;

    @Autowired
    private PrepaidTopUpService topUpService;

    private UUID ownerId;
    private String cardToken;
    private String url;

    @BeforeEach
    void setUp() {

        ownerId = UUID.randomUUID();

        Account account = new Account(
                "ACC-" + UUID.randomUUID(),
                "Test Holder",
                new BigDecimal("30000.00"),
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

        url = "/api/issuer/cards/"
                + cardToken + "/verify";
    }

    private MockHttpServletRequestBuilder request(UUID owner) {

        return put(url)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {
                          "ownerUserId": "%s"
                        }
                        """.formatted(owner));
    }

    @Test
    void shouldAllowAgentToVerifyCard() throws Exception {

        mockMvc.perform(request(ownerId)
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("AGENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.prepaidLevel")
                        .value("VERIFIED"));

        Card card = cardRepository
                .findByCardToken(cardToken)
                .orElseThrow();

        assertThat(card.getPrepaidLevel())
                .isEqualTo(PrepaidLevel.VERIFIED);

        assertThat(card.getPrepaidBalance()).isZero();
    }

    @Test
    void shouldAllowAdminToVerifyCard() throws Exception {

        mockMvc.perform(request(ownerId)
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.prepaidLevel")
                        .value("VERIFIED"));
    }

    @Test
    void shouldRejectClientSelfVerification() throws Exception {

        mockMvc.perform(request(ownerId)
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("CLIENT", ownerId)))
                .andExpect(status().isForbidden());
    }

    @Test
    void shouldRejectMissingJwt() throws Exception {

        mockMvc.perform(request(ownerId))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void shouldRejectWrongOwner() throws Exception {

        mockMvc.perform(request(UUID.randomUUID())
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("AGENT")))
                .andExpect(status().isConflict());
    }

    @Test
    void shouldBeIdempotent() throws Exception {

        String agentJwt = TestJwt.bearer("AGENT");

        mockMvc.perform(request(ownerId)
                        .header(HttpHeaders.AUTHORIZATION, agentJwt))
                .andExpect(status().isOk());

        mockMvc.perform(request(ownerId)
                        .header(HttpHeaders.AUTHORIZATION, agentJwt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.prepaidLevel")
                        .value("VERIFIED"));
    }

    @Test
    void verifiedCardShouldAcceptHigherBalance()
            throws Exception {

        mockMvc.perform(request(ownerId)
                        .header(HttpHeaders.AUTHORIZATION,
                                TestJwt.bearer("AGENT")))
                .andExpect(status().isOk());

        PrepaidTopUpResponse response = topUpService.topUp(
                cardToken,
                ownerId,
                new PrepaidTopUpRequest(
                        UUID.randomUUID(), 500_000L));

        assertThat(response.balanceCents())
                .isEqualTo(500_000L);
    }
}