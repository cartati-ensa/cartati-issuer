
package com.cartati.issuer.card;

import com.cartati.issuer.security.JwtValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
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
    private JwtValidator jwtValidator;
    private UUID userId;

    private static final String TOKEN = "TEST_CARD_TOKEN";
    private static final String JWT = "Bearer test-token";
    private static final String URL =
            "/api/issuer/cards/" + TOKEN + "/block";

    @BeforeEach
    void setUp() {

        service = mock(CardBlockingService.class);
        jwtValidator = mock(JwtValidator.class);
        userId = UUID.randomUUID();

        mockMvc = MockMvcBuilders.standaloneSetup(
                new CardBlockingController(service, jwtValidator)
        ).build();
    }

    @Test
    void shouldBlockCardSuccessfully() throws Exception {

        when(jwtValidator.validateClient(JWT))
                .thenReturn(userId);

        when(service.blockForLoss(TOKEN, userId))
                .thenReturn(CardStatus.BLOCKED);

        mockMvc.perform(post(URL)
                        .header("Authorization", JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BLOCKED"))
                .andExpect(jsonPath("$.cardToken").value(TOKEN));

        verify(service).blockForLoss(TOKEN, userId);
    }

    @Test
    void shouldRejectMissingJwt() throws Exception {

        when(jwtValidator.validateClient(null))
                .thenThrow(new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED));

        mockMvc.perform(post(URL))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(service);
    }

    @Test
    void shouldRejectUnauthorizedRole() throws Exception {

        when(jwtValidator.validateClient(JWT))
                .thenThrow(new ResponseStatusException(
                        HttpStatus.FORBIDDEN));

        mockMvc.perform(post(URL)
                        .header("Authorization", JWT))
                .andExpect(status().isForbidden());

        verifyNoInteractions(service);
    }

    @Test
    void shouldRejectUnknownCard() throws Exception {

        when(jwtValidator.validateClient(JWT))
                .thenReturn(userId);

        when(service.blockForLoss(TOKEN, userId))
                .thenThrow(new ResponseStatusException(
                        HttpStatus.NOT_FOUND));

        mockMvc.perform(post(URL)
                        .header("Authorization", JWT))
                .andExpect(status().isNotFound());
    }

    @Test
    void shouldRejectInvalidCardStatus() throws Exception {

        when(jwtValidator.validateClient(JWT))
                .thenReturn(userId);

        when(service.blockForLoss(TOKEN, userId))
                .thenThrow(new ResponseStatusException(
                        HttpStatus.CONFLICT));

        mockMvc.perform(post(URL)
                        .header("Authorization", JWT))
                .andExpect(status().isConflict());
    }

    @Test
    void staffBlocksWithoutTheOwnerCheck() throws Exception {
        when(jwtValidator.staffId(JWT)).thenReturn(java.util.Optional.of(userId));
        when(service.blockAtAgency(TOKEN, userId)).thenReturn(CardStatus.BLOCKED);

        mockMvc.perform(post(URL).header("Authorization", JWT))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("BLOCKED"));

        verify(service, never()).blockForLoss(any(), any());
    }
}
