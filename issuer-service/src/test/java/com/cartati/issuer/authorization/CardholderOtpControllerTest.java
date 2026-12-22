package com.cartati.issuer.authorization;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.issuer.security.JwtProperties;
import com.cartati.issuer.security.JwtValidator;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class CardholderOtpControllerTest {

    private final AuthorizationService authorizationService = mock(AuthorizationService.class);
    private final MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new CardholderOtpController(
            authorizationService, new JwtValidator(mock(JwtProperties.class)))).build();

    /** Sans jeton : 401 (non authentifie), pas 400 (requete mal formee). */
    @Test
    void missingTokenIsUnauthorized() throws Exception {
        mockMvc.perform(get("/api/v1/cardholder/authorizations/pending-otp")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/v1/cardholder/authorizations/" + UUID.randomUUID() + "/otp"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(authorizationService);
    }
}
