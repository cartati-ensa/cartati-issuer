package com.cartati.issuer.contract;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import com.cartati.issuer.authorization.AuthorizationChannel;
import com.cartati.issuer.authorization.AuthorizationController;
import com.cartati.issuer.authorization.AuthorizationResponse;
import com.cartati.issuer.authorization.AuthorizationService;
import com.cartati.issuer.authorization.IdempotencyConflictException;
import com.cartati.issuer.authorization.InvalidTransactionStateException;
import com.cartati.issuer.authorization.TransactionNotFoundException;
import com.cartati.issuer.security.JwtProperties;
import com.cartati.issuer.security.SecurityConfig;
import com.cartati.issuer.settlement.AmountExceededException;
import com.cartati.issuer.settlement.CaptureController;
import com.cartati.issuer.settlement.OperationResponse;
import com.cartati.issuer.settlement.RefundController;
import com.cartati.issuer.settlement.ReversalController;
import com.cartati.issuer.settlement.ReversalReason;
import com.cartati.issuer.settlement.ReversalService;
import com.cartati.issuer.settlement.SettlementService;
import com.jayway.jsonpath.JsonPath;
import com.jayway.jsonpath.PathNotFoundException;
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
@WebMvcTest({AuthorizationController.class, CaptureController.class, RefundController.class,
        ReversalController.class})
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
// CFL-76 : sans la vraie configuration, Spring Security demanderait un mot de passe au switch
@Import({AuthorizationContractBase.ContractResponseGuards.class, SecurityConfig.class, JwtProperties.class})
public abstract class AuthorizationContractBase {

    private static final UUID APPROVED_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");
    private static final UUID DECLINED_ID = UUID.fromString("22222222-2222-2222-2222-222222222222");
    private static final UUID OTP_PENDING_ID = UUID.fromString("aaaa0001-0000-0000-0000-000000000001");
    private static final UUID OTP_VALID_ID = UUID.fromString("aaaa0002-0000-0000-0000-000000000002");
    private static final UUID OTP_WRONG_ID = UUID.fromString("aaaa0003-0000-0000-0000-000000000003");
    private static final UUID OTP_FINAL_ID = UUID.fromString("aaaa0004-0000-0000-0000-000000000004");
    private static final UUID OTP_BLOCKED_ID = UUID.fromString("aaaa0005-0000-0000-0000-000000000005");
    private static final UUID OTP_STATE_EXPIRED_ID = UUID.fromString("aaaa0006-0000-0000-0000-000000000006");
    private static final long AMOUNT_CENTS = 12550L;
    private static final String MASKED_PAN = "400000******7890";
    private static final Instant RESPONDED_AT = Instant.parse("2026-12-14T10:15:31Z");
    private static final Instant OTP_EXPIRES_AT = Instant.parse("2026-12-14T10:20:31Z");

    // CFL-50 : identifiants des contrats capture/remboursement.
    private static final UUID CAPTURE_OK_ID = UUID.fromString("cccc0001-0000-0000-0000-000000000001");
    private static final UUID CAPTURE_EXCEEDED_ID = UUID.fromString("cccc0002-0000-0000-0000-000000000002");
    private static final UUID CAPTURE_NOT_FOUND_ID = UUID.fromString("cccc0003-0000-0000-0000-000000000003");
    private static final UUID REFUND_PARTIAL_TX = UUID.fromString("cccc0005-0000-0000-0000-000000000005");
    private static final UUID REFUND_PARTIAL_OP = UUID.fromString("dddd0001-0000-0000-0000-000000000001");
    private static final UUID REFUND_FULL_TX = UUID.fromString("cccc0006-0000-0000-0000-000000000006");
    private static final UUID REFUND_FULL_OP = UUID.fromString("dddd0002-0000-0000-0000-000000000002");
    private static final UUID REFUND_CONFLICT_TX = UUID.fromString("cccc0007-0000-0000-0000-000000000007");
    private static final UUID REFUND_CONFLICT_OP = UUID.fromString("dddd0003-0000-0000-0000-000000000003");

    // CFL-49 : identifiants des contrats d'annulation.
    private static final UUID REVERSAL_OK_ID = UUID.fromString("eeee0001-0000-0000-0000-000000000001");
    private static final UUID REVERSAL_UNKNOWN_ID = UUID.fromString("eeee0002-0000-0000-0000-000000000002");
    private static final UUID REVERSAL_CAPTURED_ID = UUID.fromString("eeee0003-0000-0000-0000-000000000003");

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private AuthorizationService authorizationService;

    @MockBean
    private SettlementService settlementService;

    @MockBean
    private ReversalService reversalService;

    @BeforeEach
    void setUp() {
        RestAssuredMockMvc.mockMvc(mockMvc);

        AuthorizationResponse approved = new AuthorizationResponse(
                APPROVED_ID, "AUTORISEE", null, "A1B2C3", false, null, AMOUNT_CENTS, MASKED_PAN, null, RESPONDED_AT);
        AuthorizationResponse declined = new AuthorizationResponse(
                DECLINED_ID, "REFUSEE", "SOLDE_INSUFFISANT", null, false, null, null, MASKED_PAN,
                "Insufficient balance", RESPONDED_AT);
        // CFL-48 : attente OTP + décisions de soumission (stubs d'interface ; la politique réelle
        // est prouvée par les tests métier/PostgreSQL, pas par ces mocks).
        AuthorizationResponse otpPending = new AuthorizationResponse(
                OTP_PENDING_ID, "EN_ATTENTE", null, null, true, OTP_EXPIRES_AT, null, MASKED_PAN, null, RESPONDED_AT);
        AuthorizationResponse otpValid = new AuthorizationResponse(
                OTP_VALID_ID, "AUTORISEE", null, "A1B2C3", false, null, AMOUNT_CENTS, MASKED_PAN, null, RESPONDED_AT);
        AuthorizationResponse otpWrongThenPending = new AuthorizationResponse(
                OTP_WRONG_ID, "EN_ATTENTE", null, null, true, OTP_EXPIRES_AT, null, MASKED_PAN,
                "OTP incorrect, 2 essai(s) restant(s)", RESPONDED_AT);
        AuthorizationResponse otpInvalidFinal = new AuthorizationResponse(
                OTP_FINAL_ID, "REFUSEE", "OTP_INVALIDE", null, false, null, null, MASKED_PAN, "OTP invalide",
                RESPONDED_AT);
        AuthorizationResponse otpCardBlocked = new AuthorizationResponse(
                OTP_BLOCKED_ID, "REFUSEE", "CARTE_BLOQUEE", null, false, null, null, MASKED_PAN, "Card is blocked",
                RESPONDED_AT);

        when(authorizationService.authorize(argThat(request ->
                request != null
                        && APPROVED_ID.equals(request.transactionId())
                        && "MAD".equals(request.currency())
                        && Long.valueOf(AMOUNT_CENTS).equals(request.amountCents())
                        && request.channel() == AuthorizationChannel.POS)))
                .thenReturn(approved);

        when(authorizationService.authorize(argThat(request ->
                request != null
                        && DECLINED_ID.equals(request.transactionId())
                        && "MAD".equals(request.currency())
                        && Long.valueOf(AMOUNT_CENTS).equals(request.amountCents())
                        && request.channel() == AuthorizationChannel.ECOMMERCE)))
                .thenReturn(declined);

        when(authorizationService.authorize(argThat(request ->
                request != null
                        && OTP_PENDING_ID.equals(request.transactionId())
                        && request.channel() == AuthorizationChannel.ECOMMERCE)))
                .thenReturn(otpPending);

        when(authorizationService.submitOtp(eq(OTP_VALID_ID), anyString())).thenReturn(otpValid);
        when(authorizationService.submitOtp(eq(OTP_WRONG_ID), anyString())).thenReturn(otpWrongThenPending);
        when(authorizationService.submitOtp(eq(OTP_FINAL_ID), anyString())).thenReturn(otpInvalidFinal);
        when(authorizationService.submitOtp(eq(OTP_BLOCKED_ID), anyString())).thenReturn(otpCardBlocked);

        // CFL-48 : lecture d'état d'une transaction dont l'OTP a expiré sans soumission.
        AuthorizationResponse otpStateExpired = new AuthorizationResponse(
                OTP_STATE_EXPIRED_ID, "REFUSEE", "OTP_INVALIDE", null, false, null, null, MASKED_PAN, "OTP expiré",
                RESPONDED_AT);
        when(authorizationService.getState(OTP_STATE_EXPIRED_ID)).thenReturn(otpStateExpired);

        // CFL-50 : stubs capture/remboursement (interface prouvée ici ; la politique financière réelle
        // est prouvée par les tests métier et PostgreSQL). operationId nul pour une capture.
        OperationResponse captureOk = new OperationResponse(
                CAPTURE_OK_ID, null, "SUCCESS", null, "CAPTUREE", 8_000L, null, null, RESPONDED_AT);
        when(settlementService.capture(argThat(request ->
                request != null
                        && CAPTURE_OK_ID.equals(request.transactionId())
                        && Long.valueOf(8_000L).equals(request.amountCents()))))
                .thenReturn(captureOk);
        when(settlementService.capture(argThat(request ->
                request != null && CAPTURE_EXCEEDED_ID.equals(request.transactionId()))))
                .thenThrow(new AmountExceededException(CAPTURE_EXCEEDED_ID));
        when(settlementService.capture(argThat(request ->
                request != null && CAPTURE_NOT_FOUND_ID.equals(request.transactionId()))))
                .thenThrow(new TransactionNotFoundException(CAPTURE_NOT_FOUND_ID));

        OperationResponse refundPartial = new OperationResponse(
                REFUND_PARTIAL_TX, REFUND_PARTIAL_OP, "SUCCESS", null, "CAPTUREE", 8_000L, 3_000L, null, RESPONDED_AT);
        when(settlementService.refund(argThat(request ->
                request != null && REFUND_PARTIAL_OP.equals(request.operationId()))))
                .thenReturn(refundPartial);
        OperationResponse refundFull = new OperationResponse(
                REFUND_FULL_TX, REFUND_FULL_OP, "SUCCESS", null, "REMBOURSEE", 8_000L, 8_000L, null, RESPONDED_AT);
        when(settlementService.refund(argThat(request ->
                request != null && REFUND_FULL_OP.equals(request.operationId()))))
                .thenReturn(refundFull);
        when(settlementService.refund(argThat(request ->
                request != null && REFUND_CONFLICT_OP.equals(request.operationId()))))
                .thenThrow(new IdempotencyConflictException(REFUND_CONFLICT_TX));

        // CFL-49 : annulation (la politique financière réelle est prouvée par ReversalServiceTest).
        when(reversalService.reverse(argThat(request ->
                request != null && REVERSAL_OK_ID.equals(request.transactionId())
                        && request.reason() == ReversalReason.CANCELLATION)))
                .thenReturn(new OperationResponse(
                        REVERSAL_OK_ID, null, "SUCCESS", null, "ANNULEE", null, null, null, RESPONDED_AT));
        when(reversalService.reverse(argThat(request ->
                request != null && REVERSAL_UNKNOWN_ID.equals(request.transactionId())
                        && request.reason() == ReversalReason.TIMEOUT)))
                .thenReturn(new OperationResponse(
                        REVERSAL_UNKNOWN_ID, null, "NOTHING_TO_REVERSE", null, "ANNULEE", null, null, null,
                        RESPONDED_AT));
        when(reversalService.reverse(argThat(request ->
                request != null && REVERSAL_CAPTURED_ID.equals(request.transactionId()))))
                .thenThrow(new InvalidTransactionStateException(REVERSAL_CAPTURED_ID));
    }

    /**
     * Gardes appliquées à toutes les réponses des contrats, via le {@link MockMvc} injecté dans
     * {@link RestAssuredMockMvc} : absence stricte des clés sensibles, invariants métier et absence
     * d'appel métier sur les rejets techniques.
     */
    @TestConfiguration
    static class ContractResponseGuards {

        @Bean
        MockMvcBuilderCustomizer contractResponseGuards(
                AuthorizationService authorizationService, SettlementService settlementService) {
            return builder -> builder
                    .alwaysExpect(jsonPath("$..pan").doesNotHaveJsonPath())
                    .alwaysExpect(jsonPath("$..cvv").doesNotHaveJsonPath())
                    .alwaysExpect(jsonPath("$..otp").doesNotHaveJsonPath())
                    .alwaysExpect(businessInvariants(authorizationService, settlementService));
        }

        private static ResultMatcher businessInvariants(
                AuthorizationService authorizationService, SettlementService settlementService) {
            return result -> {
                if (result.getResponse().getStatus() == 400) {
                    // Rejet de validation : aucun appel métier (autorisation ou règlement) avant le service.
                    verifyNoInteractions(authorizationService, settlementService);
                    return;
                }
                String body = result.getResponse().getContentAsString(StandardCharsets.UTF_8);
                if (body == null || body.isBlank()) {
                    return;
                }
                // Décision d'autorisation : $.status est une chaîne métier (AuthorizationResponse).
                Object status = readOrNull(body, "$.status");
                if (status instanceof String authStatus) {
                    if ("AUTORISEE".equals(authStatus)) {
                        jsonPath("$.declineCode").doesNotExist().match(result);
                    } else if ("REFUSEE".equals(authStatus)) {
                        jsonPath("$.authorizationCode").doesNotExist().match(result);
                    } else if ("EN_ATTENTE".equals(authStatus)) {
                        // CFL-48 : attente OTP -> ni authorizationCode ni declineCode
                        jsonPath("$.authorizationCode").doesNotExist().match(result);
                        jsonPath("$.declineCode").doesNotExist().match(result);
                    }
                    return;
                }
                // CFL-50 : opération de règlement (OperationResponse) -> invariants propres : un succès
                // ne porte pas de declineCode. On ne réutilise pas les invariants d'autorisation.
                if (readOrNull(body, "$.transactionStatus") instanceof String
                        && "SUCCESS".equals(readOrNull(body, "$.result"))) {
                    jsonPath("$.declineCode").doesNotExist().match(result);
                }
            };
        }

        private static Object readOrNull(String body, String path) {
            try {
                return JsonPath.read(body, path);
            } catch (PathNotFoundException exception) {
                return null;
            }
        }
    }
}