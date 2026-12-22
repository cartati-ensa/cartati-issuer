package com.cartati.issuer.cardholder;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.issuer.security.JwtValidator;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class CardholderControllerTest {

    private MockMvc mockMvc;
    private CardholderService service;
    private JwtValidator jwtValidator;

    @BeforeEach
    void setUp() {
        service = org.mockito.Mockito.mock(CardholderService.class);
        jwtValidator = org.mockito.Mockito.mock(JwtValidator.class);
        mockMvc = MockMvcBuilders.standaloneSetup(
                new CardholderController(service, jwtValidator))
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .build();
    }

    @Test
    void accountsDerivesOwnerFromJwtSubject() throws Exception {
        UUID ownerId = UUID.randomUUID();
        when(jwtValidator.validateClient("Bearer client-token")).thenReturn(ownerId);
        when(service.accounts(ownerId)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/cardholder/accounts/me")
                        .header("Authorization", "Bearer client-token"))
                .andExpect(status().isOk());

        verify(service).accounts(ownerId);
    }

    @Test
    void cardsDerivesOwnerFromJwtSubject() throws Exception {
        UUID ownerId = UUID.randomUUID();
        when(jwtValidator.validateClient("Bearer client-token")).thenReturn(ownerId);
        when(service.cards(ownerId)).thenReturn(List.of());

        mockMvc.perform(get("/api/v1/cardholder/cards")
                        .header("Authorization", "Bearer client-token"))
                .andExpect(status().isOk());

        verify(service).cards(ownerId);
    }

    @Test
    void operationsDerivesOwnerFromJwtSubjectAndUsesPaging() throws Exception {
        UUID ownerId = UUID.randomUUID();
        when(jwtValidator.validateClient("Bearer client-token")).thenReturn(ownerId);
        when(service.operations(eq(ownerId), argThat((Pageable pageable) ->
                pageable.getPageNumber() == 0 && pageable.getPageSize() == 20)))
                .thenReturn(new CardholderOperationPageResponse(List.of(), 0, 20, 0, 0, true, true));

        mockMvc.perform(get("/api/v1/cardholder/operations")
                        .header("Authorization", "Bearer client-token"))
                .andExpect(status().isOk());

        verify(service).operations(eq(ownerId), argThat((Pageable pageable) ->
                pageable.getPageNumber() == 0 && pageable.getPageSize() == 20));
    }
}
