package com.cartati.issuer.wallet;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.card.Card;
import com.cartati.issuer.card.CardHasher;
import com.cartati.issuer.card.CardRepository;
import com.cartati.issuer.card.CardStatus;
import com.cartati.issuer.card.CardType;
import com.cartati.issuer.security.TestJwt;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** CFL-55 : ajouter sa carte au téléphone, puis obtenir un code de paiement. */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "bankati.jwt.secret=" + TestJwt.SECRET)
class WalletControllerTest {

    /** Numéro inventé pour ce test. */
    private static final String PAN = "4000001234567899";
    private static final UUID OWNER = UUID.randomUUID();
    private static final String WALLET = "/api/v1/cardholder/cards/carte-1/wallet";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private CardRepository cardRepository;
    @Autowired
    private CardHasher cardHasher;
    @MockBean
    private TokenClient tokenClient;

    private Card card;
    private String cvv;

    @BeforeEach
    void setUp() {
        Account account = new Account(
                "ACC-WALLET", "Holder", new BigDecimal("1000.00"), BigDecimal.ZERO, "MAD", AccountStatus.ACTIVE);
        account.setOwnerUserId(OWNER);
        account = accountRepository.saveAndFlush(account);
        card = new Card("carte-1", "400000******7899", 9, 2030, CardStatus.ACTIVE, CardType.DEBIT, account);
        card.setPanHash(cardHasher.hashPan(PAN));
        card = cardRepository.saveAndFlush(card);
        cvv = cardHasher.deriveCvv(PAN, 9, 2030);
        when(tokenClient.tokenize(PAN, 9, 2030)).thenReturn("tok_1");
    }

    @Test
    void theOwnerAddsTheCardThenGetsACode() throws Exception {
        Instant expiresAt = Instant.parse("2026-12-30T10:02:00Z");
        when(tokenClient.newCode("tok_1"))
                .thenReturn(Optional.of(new TokenClient.WalletCode("tok_1", "ABCDEF0123456789", expiresAt)));

        add(OWNER, PAN, cvv).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/v1/cardholder/cards").header(HttpHeaders.AUTHORIZATION, client(OWNER)))
                .andExpect(jsonPath("$[0].inWallet").value(true))
                // Le token n'est utile qu'avec un cryptogramme : la liste ne le donne pas
                .andExpect(content().string(not(containsString("tok_1"))));
        code(OWNER).andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.token").value("tok_1"))
                .andExpect(jsonPath("$.cryptogram").value("ABCDEF0123456789"))
                .andExpect(jsonPath("$.expiresAt").value("2026-12-30T10:02:00Z"));
    }

    @Test
    void aWrongNumberOrCvvAddsNothingAndSaysTheSameThing() throws Exception {
        String wrongCvv = cvv.equals("000") ? "001" : "000";
        String wrongPan = "4000009999997899";
        add(OWNER, PAN, wrongCvv).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value("Numero ou CVV incorrect"));
        add(OWNER, wrongPan, cardHasher.deriveCvv(wrongPan, 9, 2030)).andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.detail").value("Numero ou CVV incorrect"));
        add(OWNER, "4000", cvv).andExpect(status().isBadRequest())
                .andExpect(content().string(not(containsString("\"4000\""))));
        nothingSent();
    }

    @Test
    void anotherClientSeesNoCard() throws Exception {
        add(UUID.randomUUID(), PAN, cvv).andExpect(status().isNotFound());
        code(UUID.randomUUID()).andExpect(status().isNotFound());
        nothingSent();
    }

    @Test
    void aBlockedCardPaysNoMoreWithThePhone() throws Exception {
        add(OWNER, PAN, cvv).andExpect(status().isNoContent());
        Card blocked = cardRepository.findById(card.getId()).orElseThrow();
        blocked.setStatus(CardStatus.BLOCKED);
        cardRepository.saveAndFlush(blocked);

        code(OWNER).andExpect(status().isConflict());
        verify(tokenClient, never()).newCode(anyString());
    }

    @Test
    void aVirtualCardStaysOnline() throws Exception {
        card.setVirtualExpiresAt(Instant.now().plusSeconds(3600));
        cardRepository.saveAndFlush(card);
        add(OWNER, PAN, cvv).andExpect(status().isConflict());
        nothingSent();
    }

    /** 409 dans les deux cas : l'application propose alors d'ajouter la carte. */
    @Test
    void aCardNotAddedOrForgottenByTheTokenServiceHasNoCode() throws Exception {
        code(OWNER).andExpect(status().isConflict());

        add(OWNER, PAN, cvv).andExpect(status().isNoContent());
        when(tokenClient.newCode("tok_1")).thenReturn(Optional.empty());
        code(OWNER).andExpect(status().isConflict());
    }

    @Test
    void whenTheTokenServiceIsDownTheCardIsNotAdded() throws Exception {
        when(tokenClient.tokenize(PAN, 9, 2030))
                .thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
        add(OWNER, PAN, cvv).andExpect(status().isServiceUnavailable());
        assertThat(cardRepository.findById(card.getId()).orElseThrow().getWalletToken()).isNull();
    }

    @Test
    void onlyClientsHaveAWallet() throws Exception {
        mockMvc.perform(post(WALLET + "/codes").header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("AGENT")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(WALLET + "/codes")).andExpect(status().isUnauthorized());
    }

    private void nothingSent() {
        verify(tokenClient, never()).tokenize(any(), anyInt(), anyInt());
        assertThat(cardRepository.findById(card.getId()).orElseThrow().getWalletToken()).isNull();
    }

    private ResultActions add(UUID user, String pan, String code) throws Exception {
        return mockMvc.perform(post(WALLET).header(HttpHeaders.AUTHORIZATION, client(user))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"pan\":\"" + pan + "\",\"cvv\":\"" + code + "\"}"));
    }

    private ResultActions code(UUID user) throws Exception {
        return mockMvc.perform(post(WALLET + "/codes").header(HttpHeaders.AUTHORIZATION, client(user)));
    }

    private static String client(UUID user) {
        return TestJwt.bearer("CLIENT", user);
    }
}
