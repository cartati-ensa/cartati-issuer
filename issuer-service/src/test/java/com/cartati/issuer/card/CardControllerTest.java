package com.cartati.issuer.card;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.cartati.issuer.account.Account;
import com.cartati.issuer.account.AccountRepository;
import com.cartati.issuer.account.AccountStatus;
import com.cartati.issuer.security.TestJwt;
import java.math.BigDecimal;
import org.junit.jupiter.api.BeforeEach;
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
class CardControllerTest {

    private static final String ADMIN = TestJwt.bearer("ADMIN");

    private static final String URL = "/api/issuer/cards";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AccountRepository accountRepository;

    @BeforeEach
    void setUp() {
        accountRepository.save(new Account(
                "ACC-TEST-001", "Test Holder", new BigDecimal("1000.00"), BigDecimal.ZERO, "MAD", AccountStatus.ACTIVE));
    }

    @Test
    void post_valide_retourne201_noStore_etDetailsDeLaCarte() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, ADMIN).contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"ACC-TEST-001","cardType":"DEBIT","dailyLimitCents":50000,"monthlyLimitCents":300000}
                        """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.pan").isString())
                .andExpect(jsonPath("$.cvv").isString())
                .andExpect(jsonPath("$.maskedPan").value(matchesPattern("^400000\\*{6}\\d{4}$")))
                .andExpect(jsonPath("$.status").value("ACTIVE"))
                .andExpect(jsonPath("$.dailyLimitCents").value(50000));
    }

    @Test
    void post_compteInconnu_retourne404() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, ADMIN).contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"INCONNU","cardType":"DEBIT","dailyLimitCents":50000,"monthlyLimitCents":300000}
                        """))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Compte introuvable"));
    }

    @Test
    void post_numeroDeCompteManquant_retourne400AvecLeChampEnErreur() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, ADMIN).contentType(MediaType.APPLICATION_JSON).content("""
                        {"cardType":"DEBIT","dailyLimitCents":50000,"monthlyLimitCents":300000}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.accountNumber").exists());
    }

    @Test
    void post_plafondNegatif_retourne400() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, ADMIN).contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"ACC-TEST-001","cardType":"DEBIT","dailyLimitCents":-5,"monthlyLimitCents":300000}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.dailyLimitCents").exists());
    }

    @Test
    void post_typeDeCarteInconnu_retourne400() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, ADMIN).contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"ACC-TEST-001","cardType":"GOLD","dailyLimitCents":50000,"monthlyLimitCents":300000}
                        """))
                .andExpect(status().isBadRequest());
    }

    @Test
    void post_sansJeton_retourne401() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"ACC-TEST-001","cardType":"DEBIT","dailyLimitCents":50000,"monthlyLimitCents":300000}
                        """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void post_jetonPorteur_retourne403() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT"))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"ACC-TEST-001","cardType":"DEBIT","dailyLimitCents":50000,"monthlyLimitCents":300000}
                        """))
                .andExpect(status().isForbidden());
    }

    @Test
    void post_jetonAgent_retourne201() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("AGENT"))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"ACC-TEST-001","cardType":"DEBIT","dailyLimitCents":50000,"monthlyLimitCents":300000}
                        """))
                .andExpect(status().isCreated());
    }
}
