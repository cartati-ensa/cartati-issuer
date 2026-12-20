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

    @Test
    void lecture_compteInconnu_retourne404() throws Exception {
        mockMvc.perform(get(URL + "/INCONNU").header(HttpHeaders.AUTHORIZATION, ADMIN))
                .andExpect(status().isNotFound());
    }
}
