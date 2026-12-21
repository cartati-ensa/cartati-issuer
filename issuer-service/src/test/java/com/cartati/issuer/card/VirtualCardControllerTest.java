package com.cartati.issuer.card;

import static org.assertj.core.api.Assertions.assertThat;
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
import java.util.UUID;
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

/** CFL-53 : création d'une carte virtuelle par le porteur (propriété, rôle, aucun mouvement à la création). */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@TestPropertySource(properties = "bankati.jwt.secret=" + TestJwt.SECRET)
class VirtualCardControllerTest {

    private static final String URL = "/api/v1/cardholder/virtual-cards";
    private static final UUID OWNER = UUID.fromString("11111111-1111-1111-1111-111111111111");

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private AccountRepository accountRepository;
    @Autowired
    private CardRepository cardRepository;

    private Account account;

    @BeforeEach
    void setUp() {
        account = new Account(
                "ACC-VC-001", "VC Holder", new BigDecimal("1000.00"), BigDecimal.ZERO, "MAD", AccountStatus.ACTIVE);
        account.setOwnerUserId(OWNER);
        account = accountRepository.saveAndFlush(account);
    }

    @Test
    void post_valideParLeProprietaire_retourne201_noStore_sansMouvement() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT", OWNER))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"ACC-VC-001","maxAmountCents":50000,"merchantId":"M-SHOP"}
                        """))
                .andExpect(status().isCreated())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.pan").isString())
                .andExpect(jsonPath("$.cvv").isString())
                .andExpect(jsonPath("$.maskedPan").value(matchesPattern("^400000\\*{6}\\d{4}$")))
                .andExpect(jsonPath("$.maxAmountCents").value(50000))
                .andExpect(jsonPath("$.merchantId").value("M-SHOP"))
                .andExpect(jsonPath("$.virtualExpiresAt").isString())
                .andExpect(jsonPath("$.accountNumber").value("ACC-VC-001"));

        // Une carte virtuelle a bien été persistée, de type DEBIT, avec ses métadonnées virtuelles.
        Card card = cardRepository.findAllByAccount_Id(account.getId()).get(0);
        assertThat(card.isVirtual()).isTrue();
        assertThat(card.getCardType()).isEqualTo(CardType.DEBIT);
        assertThat(card.getMaxAmount()).isEqualByComparingTo("500.00");
        assertThat(card.getMerchantRestriction()).isEqualTo("M-SHOP");

        // Aucun mouvement ni réservation à la création : la carte virtuelle n'a pas de solde propre.
        Account reloaded = accountRepository.findById(account.getId()).orElseThrow();
        assertThat(reloaded.getBalance()).isEqualByComparingTo("1000.00");
        assertThat(reloaded.getReservedBalance()).isEqualByComparingTo("0.00");
    }

    @Test
    void post_sansCommercant_retourne201_merchantNull() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT", OWNER))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"ACC-VC-001","maxAmountCents":50000}
                        """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.merchantId").doesNotExist());

        assertThat(cardRepository.findAllByAccount_Id(account.getId()).get(0).getMerchantRestriction()).isNull();
    }

    @Test
    void post_compteDAutrui_retourne404Masque() throws Exception {
        // Le porteur authentifié n'est pas propriétaire : compte masqué en 404 (ne pas révéler son existence).
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT", UUID.randomUUID()))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"ACC-VC-001","maxAmountCents":50000}
                        """))
                .andExpect(status().isNotFound());
        assertThat(cardRepository.count()).isZero();
    }

    @Test
    void post_compteInconnu_retourne404() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT", OWNER))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"INCONNU","maxAmountCents":50000}
                        """))
                .andExpect(status().isNotFound());
    }

    @Test
    void post_compteNonMad_retourne422() throws Exception {
        Account eur = new Account("ACC-VC-EUR", "EUR Holder", new BigDecimal("1000.00"), BigDecimal.ZERO, "EUR",
                AccountStatus.ACTIVE);
        eur.setOwnerUserId(OWNER);
        accountRepository.saveAndFlush(eur);

        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT", OWNER))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"ACC-VC-EUR","maxAmountCents":50000}
                        """))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.title").value("Devise du compte non éligible"));
    }

    @Test
    void post_jetonAdmin_retourne403() throws Exception {
        // Un ADMIN seul ne remplace pas le porteur : endpoint réservé au rôle CLIENT.
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("ADMIN"))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"ACC-VC-001","maxAmountCents":50000}
                        """))
                .andExpect(status().isForbidden());
    }

    @Test
    void post_sansJeton_retourne401() throws Exception {
        mockMvc.perform(post(URL).contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"ACC-VC-001","maxAmountCents":50000}
                        """))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void post_maxAmountManquant_retourne400() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT", OWNER))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"ACC-VC-001"}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.maxAmountCents").exists());
    }

    @Test
    void post_maxAmountNonPositif_retourne400() throws Exception {
        mockMvc.perform(post(URL).header(HttpHeaders.AUTHORIZATION, TestJwt.bearer("CLIENT", OWNER))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"accountNumber":"ACC-VC-001","maxAmountCents":0}
                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.maxAmountCents").exists());
    }
}
