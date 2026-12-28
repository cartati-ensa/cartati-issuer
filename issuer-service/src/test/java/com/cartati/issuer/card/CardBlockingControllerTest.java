
package com.cartati.issuer.card;

import com.cartati.issuer.security.SignedInUser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.server.ResponseStatusException;

import java.util.UUID;

import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class CardBlockingControllerTest {

    private MockMvc mockMvc;
    private CardBlockingService service;
    private UUID userId;

    private static final String TOKEN = "TEST_CARD_TOKEN";
    private static final String URL =
            "/api/issuer/cards/" + TOKEN + "/block";

    @BeforeEach
    void setUp() {

        service = mock(CardBlockingService.class);
        userId = UUID.randomUUID();

        mockMvc = MockMvcBuilders.standaloneSetup(
                new CardBlockingController(service)
        ).setCustomArgumentResolvers(new SignedInUser(userId)).build();
    }

    /** Les refus 401 et 403 sont vérifiés avec le vrai Spring Security dans IssuerSecurityTest. */
    private TestingAuthenticationToken signedIn(String role) {
        return new TestingAuthenticationToken(userId, null, "ROLE_" + role);
    }

    @Test
    void shouldBlockCardSuccessfully() throws Exception {

        when(service.blockForLoss(TOKEN, userId))
                .thenReturn(CardStatus.BLOCKED);

        mockMvc.perform(post(URL)
                        .principal(signedIn("CLIENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BLOCKED"))
                .andExpect(jsonPath("$.cardToken").value(TOKEN));

        verify(service).blockForLoss(TOKEN, userId);
    }

    @Test
    void shouldRejectUnknownCard() throws Exception {

        when(service.blockForLoss(TOKEN, userId))
                .thenThrow(new ResponseStatusException(
                        HttpStatus.NOT_FOUND));

        mockMvc.perform(post(URL)
                        .principal(signedIn("CLIENT")))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldRejectInvalidCardStatus() throws Exception {

        when(service.blockForLoss(TOKEN, userId))
                .thenThrow(new ResponseStatusException(
                        HttpStatus.CONFLICT));

        mockMvc.perform(post(URL)
                        .principal(signedIn("CLIENT")))
                .andExpect(status().isConflict());
    }

    @Test
    void staffBlocksWithoutTheOwnerCheck() throws Exception {
        when(service.blockAtAgency(TOKEN, userId)).thenReturn(CardStatus.BLOCKED);

        mockMvc.perform(post(URL).principal(signedIn("AGENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BLOCKED"));

        verify(service, never()).blockForLoss(any(), any());
    }
}
