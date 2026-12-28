package com.cartati.issuer.security;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** CFL-76 : le vrai Spring Security devant les vraies routes de l'émetteur. */
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(properties = "bankati.jwt.secret=" + TestJwt.SECRET)
class IssuerSecurityTest {

    private static final String CLIENT_ROUTE = "/api/v1/cardholder/cards";
    private static final String STAFF_ROUTE = "/api/v1/reconciliation/files";
    private static final String BLOCK_ROUTE = "/api/issuer/cards/inconnue/block";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void aClientReachesOnlyTheClientRoutes() throws Exception {
        String client = TestJwt.bearer("CLIENT");
        call(get(CLIENT_ROUTE), client).andExpect(status().isOk());
        call(get(STAFF_ROUTE), client).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Operation reservee au personnel de la banque"));
        call(get("/api/issuer/accounts").param("ownerUserId", UUID.randomUUID().toString()), client)
                .andExpect(status().isForbidden());
        call(json(put("/api/issuer/cards/inconnue/verify")), client).andExpect(status().isForbidden());
    }

    @ParameterizedTest
    @ValueSource(strings = {"ADMIN", "AGENT"})
    void staffReachesTheAgencyButNotTheClientSpace(String role) throws Exception {
        String staff = TestJwt.bearer(role);
        call(get("/api/issuer/accounts").param("ownerUserId", UUID.randomUUID().toString()), staff)
                .andExpect(status().isOk());
        call(get(CLIENT_ROUTE), staff).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Operation reservee aux clients"));
    }

    /** 404 : la carte n'existe pas, mais l'appelant a le droit de la bloquer. */
    @Test
    void clientAndStaffMayBlockACardAMerchantMayNot() throws Exception {
        for (String role : new String[]{"CLIENT", "AGENT", "ADMIN"}) {
            call(post(BLOCK_ROUTE), TestJwt.bearer(role)).andExpect(status().isNotFound());
        }
        call(post(BLOCK_ROUTE), TestJwt.bearer("MERCHANT")).andExpect(status().isForbidden());
        mockMvc.perform(post(BLOCK_ROUTE)).andExpect(status().isUnauthorized());
    }

    @Test
    void withoutATokenEveryUserRouteAnswers401() throws Exception {
        for (String url : new String[]{CLIENT_ROUTE, STAFF_ROUTE, "/api/issuer/accounts",
                "/api/v1/cardholder/authorizations/pending-otp",
                "/api/v1/cardholder/authorizations/" + UUID.randomUUID() + "/otp"}) {
            mockMvc.perform(get(url)).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.detail").value("Token JWT absent"));
        }
    }

    @Test
    void anInvalidTokenAnswers401() throws Exception {
        rejected(token(TestJwt.SECRET, jwt -> jwt.expiration(Date.from(Instant.now().minusSeconds(5)))));
        rejected(token("abcdefghijklmnopqrstuvwxyz123456", jwt -> { }));
        rejected(token(TestJwt.SECRET, jwt -> jwt.expiration(null)));
        rejected(token(TestJwt.SECRET, jwt -> jwt.subject("pas-un-uuid")));
        rejected(token(TestJwt.SECRET, jwt -> jwt.claim("mustChangePassword", null)));
        rejected("Bearer n.importe.quoi");
    }

    @Test
    void aTemporaryPasswordAnswers403() throws Exception {
        call(get(CLIENT_ROUTE), token(TestJwt.SECRET, jwt -> jwt.claim("mustChangePassword", true)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.detail").value("Changement de mot de passe obligatoire"));
    }

    /** Le switch n'envoie pas de jeton. 404 et 400 : la requête a atteint le contrôleur. */
    @Test
    void theSwitchStillCallsWithoutAToken() throws Exception {
        UUID id = UUID.randomUUID();
        mockMvc.perform(get("/api/v1/authorizations/" + id).header("X-Transaction-Id", id))
                .andExpect(status().isNotFound());
        for (String url : new String[]{"/api/v1/authorizations", "/api/v1/captures", "/api/v1/reversals",
                "/api/v1/refunds"}) {
            mockMvc.perform(json(post(url))).andExpect(status().isBadRequest());
        }
    }

    @Test
    void healthStaysOpenAndAForgottenRouteIsClosed() throws Exception {
        mockMvc.perform(get("/actuator/info")).andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/route-oubliee")).andExpect(status().isForbidden());
    }

    private void rejected(String authorization) throws Exception {
        call(get(CLIENT_ROUTE), authorization).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.detail").value("Token JWT invalide ou expire"));
    }

    private ResultActions call(MockHttpServletRequestBuilder request, String authorization) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, authorization));
    }

    private static MockHttpServletRequestBuilder json(MockHttpServletRequestBuilder request) {
        return request.contentType(MediaType.APPLICATION_JSON).content("{}");
    }

    private static String token(String secret, Consumer<JwtBuilder> change) {
        JwtBuilder jwt = Jwts.builder()
                .subject(UUID.randomUUID().toString())
                .claim("role", "CLIENT")
                .claim("mustChangePassword", false)
                .expiration(Date.from(Instant.now().plusSeconds(300)));
        change.accept(jwt);
        return "Bearer " + jwt.signWith(Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8))).compact();
    }
}
