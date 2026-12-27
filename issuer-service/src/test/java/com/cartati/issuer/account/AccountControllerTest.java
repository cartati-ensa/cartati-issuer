package com.cartati.issuer.account;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.issuer.security.TestJwt;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "bankati.jwt.secret=" + TestJwt.SECRET)
class AccountControllerTest {

    private static final String URL = "/api/issuer/accounts";
    private static final String ADMIN = TestJwt.bearer("ADMIN");
    private static final String BODY = """
            {"accountNumber":"ACC-API-001","accountHolderName":"Porteur Test","initialBalanceCents":500000,"currency":"MAD"}
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AccountRepository accountRepository;

    @Autowired
    private com.cartati.issuer.card.CardRepository cardRepository;

    @Test
    void creation_retourne201_avecSoldeEnCentimes_etVersionInitialisee() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, ADMIN)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accountNumber").value("ACC-API-001"))
                .andExpect(jsonPath("$.balanceCents").value(500000))
                .andExpect(jsonPath("$.reservedBalanceCents").value(0))
                .andExpect(jsonPath("$.status").value("ACTIVE"));

        Account saved = accountRepository.findByAccountNumber("ACC-API-001").orElseThrow();
        org.assertj.core.api.Assertions.assertThat(saved.getVersion()).isNotNull();
        org.assertj.core.api.Assertions.assertThat(saved.getUpdatedAt()).isNotNull();
    }

    @Test
    void creation_enDouble_retourne409() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, ADMIN)
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isCreated());
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, ADMIN)
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("Compte déjà existant"));
    }

    @Test
    void creation_sansJeton_retourne401_etJetonPorteur_retourne403() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT"))
                        .contentType(MediaType.APPLICATION_JSON).content(BODY))
                .andExpect(status().isForbidden());
    }

    @Test
    void creation_soldeNegatif_ouDeviseAutre_retourne400() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, ADMIN)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"ACC-API-002","accountHolderName":"X","initialBalanceCents":-1}
                        """))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, ADMIN)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"ACC-API-002","accountHolderName":"X","initialBalanceCents":100,"currency":"EUR"}
                        """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rattachement_porteur_puis_lecture() throws Exception {
        UUID owner = UUID.randomUUID();
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, ADMIN)
                .contentType(MediaType.APPLICATION_JSON).content(BODY)).andExpect(status().isCreated());

        mockMvc.perform(put(URL + "/ACC-API-001/owner").header(HttpHeaders.AUTHORIZATION, ADMIN)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"ownerUserId\":\"" + owner + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerUserId").value(owner.toString()));

        mockMvc.perform(get(URL + "/ACC-API-001").header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("AGENT")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ownerUserId").value(owner.toString()));
    }

    /** CFL-74, piège « montant décimal » : 1500.5 centimes est refusé, jamais tronqué à 1500. */
    @Test
    void ouverture_montantDecimal_retourne400() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, ADMIN)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountHolderName":"Yasmine Tazi","initialBalanceCents":1500.5}
                        """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void lecture_compteInconnu_retourne404() throws Exception {
        mockMvc.perform(get(URL + "/INCONNU").header(HttpHeaders.AUTHORIZATION, ADMIN))
                .andExpect(status().isNotFound());
    }

    @Test
    void espaceAgence_numeroGenere_puisComptesEtCartesDuClient() throws Exception {
        UUID owner = UUID.randomUUID();
        String agent = TestJwt.bearer("AGENT");
        mockMvc.perform(get(URL).param("ownerUserId", owner.toString()).header(HttpHeaders.AUTHORIZATION, agent))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(0));

        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, agent)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountHolderName":"Yasmine Tazi","ownerUserId":"%s","initialBalanceCents":150000}
                        """.formatted(owner)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.accountNumber").value(org.hamcrest.Matchers.matchesPattern("ATLAS-[0-9]{12}")));
        String number = accountRepository.findAllByOwnerUserId(owner).get(0).getAccountNumber();
        mockMvc.perform(post("/api/issuer/cards").header(HttpHeaders.AUTHORIZATION, agent)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"%s","cardType":"DEBIT","dailyLimitCents":500000,"monthlyLimitCents":2000000}
                        """.formatted(number)))
                .andExpect(status().isCreated());

        // Numéro masqué seulement : ni PAN ni CVV dans la liste
        mockMvc.perform(get(URL).param("ownerUserId", owner.toString()).header(HttpHeaders.AUTHORIZATION, agent))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].account.balanceCents").value(150000))
                .andExpect(jsonPath("$[0].cards.length()").value(1))
                .andExpect(jsonPath("$[0].cards[0].maskedPan").value(org.hamcrest.Matchers.containsString("******")))
                .andExpect(jsonPath("$[0].cards[0].pan").doesNotExist())
                .andExpect(jsonPath("$[0].cards[0].cvv").doesNotExist());

        // Opposition au guichet : refusée à un commerçant et à un autre client, acceptée pour l'agent
        String block = "/api/issuer/cards/"
                + cardRepository.findAllByOwnerUserId(owner).get(0).getCardToken() + "/block";
        mockMvc.perform(post(block)).andExpect(status().isUnauthorized());
        mockMvc.perform(post(block).header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("MERCHANT")))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(block).header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT")))
                .andExpect(status().isNotFound());
        mockMvc.perform(post(block).header(HttpHeaders.AUTHORIZATION, agent)).andExpect(status().isOk());
        mockMvc.perform(get(URL).param("ownerUserId", owner.toString()).header(HttpHeaders.AUTHORIZATION, agent))
                .andExpect(jsonPath("$[0].cards[0].status").value("BLOCKED"));
    }

    @Test
    void comptesDUnClient_reservesAuPersonnel_etNumeroVideRefuse() throws Exception {
        String owner = UUID.randomUUID().toString();
        mockMvc.perform(get(URL).param("ownerUserId", owner)).andExpect(status().isUnauthorized());
        for (String role : new String[] {"CLIENT", "MERCHANT"}) {
            mockMvc.perform(get(URL).param("ownerUserId", owner)
                            .header(HttpHeaders.AUTHORIZATION, TestJwt.bearer(role)))
                    .andExpect(status().isForbidden());
        }
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, ADMIN)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"  ","accountHolderName":"X","initialBalanceCents":100}
                        """))
                .andExpect(status().isBadRequest());
    }
}
