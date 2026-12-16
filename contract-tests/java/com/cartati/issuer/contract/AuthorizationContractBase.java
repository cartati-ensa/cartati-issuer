package com.cartati.issuer.contract;

import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.cartati.issuer.authorization.AuthorizationChannel;
import com.cartati.issuer.authorization.AuthorizationController;
import com.cartati.issuer.authorization.AuthorizationResponse;
import com.cartati.issuer.authorization.AuthorizationService;
import com.jayway.jsonpath.JsonPath;
import io.restassured.module.mockmvc.RestAssuredMockMvc;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcBuilderCustomizer;
import org.springframework.boot.test.autoconfigure.web.servlet.MockMvcPrint;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;

/**
 * Base des tests de contrat fournisseur (B -> C) générés par Spring Cloud Contract.
 *
 * <p>On garde le vrai {@link AuthorizationController} et le vrai {@code GlobalExceptionHandler}
 * (chargés par la tranche {@code @WebMvcTest}) ; seul {@link AuthorizationService} est mocké.
 * Les stubs sont volontairement restrictifs : si la requête reçue dévie (devise, montant,
 * transactionId, canal), aucun stub ne correspond, le service renvoie {@code null} et le contrat
 * échoue. C'est ainsi que la conservation des montants/centimes et la devise MAD sont vérifiées
 * côté requête. Données exclusivement fictives.
 *
 * <p>{@code print = NONE} évite que MockMvc n'affiche le corps de requête (PAN/CVV, même fictifs)
 * en cas d'échec. Les gardes transverses sur les réponses sont portées par
 * {@link ContractResponseGuards}.
 */
@WebMvcTest(AuthorizationController.class)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Import(AuthorizationContractBase.ContractResponseGuards.class)
public abstract class AuthorizationContractBase {

    private static final UUID APPROVED_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID DECLINED_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final long AMOUNT_CENTS = 12550L;
    private static final String MASKED_PAN = "400000******7890";
    private static final Instant RESPONDED_AT = Instant.parse("2026-12-14T10:15:31Z");

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AuthorizationService authorizationService;

    @BeforeEach
    void setUp() {
        RestAssuredMockMvc.mockMvc(mockMvc);

        AuthorizationResponse approved = new AuthorizationResponse(
                APPROVED_ID, "AUTORISEE", null, "A1B2C3", false, null, AMOUNT_CENTS, MASKED_PAN, null, RESPONDED_AT);
        AuthorizationResponse declined = new AuthorizationResponse(
                DECLINED_ID, "REFUSEE", "SOLDE_INSUFFISANT", null, false, null, null, MASKED_PAN,
                "Insufficient balance", RESPONDED_AT);

        when(authorizationService.authorize(argThat(request ->
                request != null
                        && APPROVED_ID.equals(request.transactionId())
                        && "MAD".equals(request.currency())
                        && Long.valueOf(AMOUNT_CENTS).equals(request.amountCents())
                        && request.channel() == AuthorizationChannel.ECOMMERCE)))
                .thenReturn(approved);

        when(authorizationService.authorize(argThat(request ->
                request != null
                        && DECLINED_ID.equals(request.transactionId())
                        && "MAD".equals(request.currency())
                        && Long.valueOf(AMOUNT_CENTS).equals(request.amountCents())
                        && request.channel() == AuthorizationChannel.ECOMMERCE)))
                .thenReturn(declined);
    }

    /**
     * Gardes appliquées à toutes les réponses des contrats, via le {@link MockMvc} injecté dans
     * {@link RestAssuredMockMvc} : absence stricte des clés sensibles, invariants métier et absence
     * d'appel métier sur les rejets techniques.
     */
    @TestConfiguration
    static class ContractResponseGuards {

        @Bean
        MockMvcBuilderCustomizer contractResponseGuards(AuthorizationService authorizationService) {
            return builder -> builder
                    .alwaysExpect(jsonPath("$..pan").doesNotHaveJsonPath())
                    .alwaysExpect(jsonPath("$..cvv").doesNotHaveJsonPath())
                    .alwaysExpect(jsonPath("$..otp").doesNotHaveJsonPath())
                    .alwaysExpect(businessInvariants(authorizationService));
        }

        private static ResultMatcher businessInvariants(AuthorizationService authorizationService) {
            return result -> {
                if (result.getResponse().getStatus() == 400) {
                    verifyNoInteractions(authorizationService);
                    return;
                }
                String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
                if (body == null || body.isBlank()) {
                    return;
                }
                Object status = JsonPath.read(body, "$.status");
                if ("AUTORISEE".equals(status)) {
                    jsonPath("$.declineCode").doesNotExist().match(result);
                } else if ("REFUSEE".equals(status)) {
                    jsonPath("$.authorizationCode").doesNotExist().match(result);
                }
            };
        }
    }
}