package ci.esatic.sigep.integration;

import ci.esatic.sigep.config.DataInitializer;
import ci.esatic.sigep.service.frequentation.FrequentationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * La fréquentation du site public : comptée sans cookie, sans adresse IP en base, et lue par le
 * seul super administrateur.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FrequentationTest {

    private static final String MOBILE = "Mozilla/5.0 (Linux; Android 14; SM-A145F) Chrome/120.0 Mobile Safari/537.36";

    @MockitoBean private DataInitializer dataInitializer;
    @Autowired private MockMvc mockMvc;
    @Autowired private FrequentationService frequentation;
    @Autowired private JdbcTemplate jdbc;

    @BeforeEach
    void viderLaTable() {
        frequentation.ecrire();
        jdbc.update("DELETE FROM frequentation");
    }

    private void signaler(String corps, String userAgent, String ip) throws Exception {
        mockMvc.perform(post("/frequentation").contentType(MediaType.TEXT_PLAIN)
                        .content(corps.getBytes(StandardCharsets.UTF_8))
                        .header("User-Agent", userAgent)
                        .with(r -> { r.setRemoteAddr(ip); return r; }))
                .andExpect(status().isNoContent());
    }

    private List<Map<String, Object>> lignes() {
        frequentation.ecrire();
        return jdbc.queryForList("SELECT * FROM frequentation");
    }

    @Test
    void unePageVue_estComptee_sansAdresseIpNiParametres() throws Exception {
        signaler("{\"p\":\"/inscription/paiement/REF-SECRETE?jeton=abc\",\"r\":\"https://l.facebook.com\",\"s\":\"\",\"c\":\"lancement\",\"e\":true}",
                MOBILE, "41.66.20.7");

        List<Map<String, Object>> lignes = lignes();
        assertThat(lignes).hasSize(1);
        Map<String, Object> l = lignes.get(0);
        assertThat(l.get("CHEMIN")).isEqualTo("/inscription/paiement");
        assertThat(l.get("SOURCE")).isEqualTo("Facebook");
        assertThat(l.get("CAMPAGNE")).isEqualTo("lancement");
        assertThat(l.get("APPAREIL")).isEqualTo("Mobile");
        assertThat(l.get("ENTREE")).isEqualTo(true);
        // Ni l'adresse, ni la référence du paiement, ni le jeton n'arrivent en base.
        assertThat(l.values().toString()).doesNotContain("41.66.20.7", "REF-SECRETE", "abc");
        assertThat((String) l.get("VISITEUR")).hasSize(32);
    }

    @Test
    void lesAdressesHorsDuSite_lesRobots_etLesSignauxIllisibles_sontIgnores() throws Exception {
        signaler("{\"p\":\"/admin/dashboard\",\"e\":true}", MOBILE, "41.66.20.8");
        signaler("{\"p\":\"/\",\"e\":true}", "Googlebot/2.1 (+http://www.google.com/bot.html)", "66.249.66.1");
        signaler("{\"p\":\"/\",\"e\":true}", "", "41.66.20.9");
        signaler("pas du json", MOBILE, "41.66.20.10");
        signaler("{\"p\":\"/\",\"r\":\"" + "x".repeat(3000) + "\"}", MOBILE, "41.66.20.11");

        assertThat(lignes()).isEmpty();
    }

    @Test
    void lesPagesSuivantes_neSontPasDesArrivees_etLeVisiteurEstLeMemeDansLaJournee() throws Exception {
        signaler("{\"p\":\"/\",\"r\":\"\",\"e\":true}", MOBILE, "41.66.20.12");
        signaler("{\"p\":\"/inscription\",\"r\":\"http://localhost\",\"e\":false}", MOBILE, "41.66.20.12");

        List<Map<String, Object>> lignes = lignes();
        assertThat(lignes).hasSize(2);
        assertThat(lignes).extracting(l -> l.get("ENTREE")).containsExactlyInAnyOrder(true, false);
        assertThat(lignes).extracting(l -> l.get("SOURCE")).contains("Accès direct", "Navigation interne");
        assertThat(lignes.get(0).get("VISITEUR")).isEqualTo(lignes.get(1).get("VISITEUR"));
    }

    @Test
    void leSuperAdministrateur_litLesChiffres_etPersonneDAutre() throws Exception {
        signaler("{\"p\":\"/\",\"r\":\"https://www.google.ci\",\"e\":true}", MOBILE, "41.66.20.13");
        signaler("{\"p\":\"/emargement-qr-code\",\"r\":\"\",\"s\":\"whatsapp\",\"e\":true}",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/120.0", "41.66.20.14");
        frequentation.ecrire();

        mockMvc.perform(get("/plateforme/frequentation").param("jours", "7")
                        .with(user("racine").roles("SUPER_ADMIN")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.jours").value(7))
                .andExpect(jsonPath("$.periode.visites").value(2))
                .andExpect(jsonPath("$.periode.visiteurs").value(2))
                .andExpect(jsonPath("$.periode.pages").value(2))
                .andExpect(jsonPath("$.dates.length()").value(7))
                .andExpect(content().string(containsString("Google")))
                .andExpect(content().string(containsString("WhatsApp")))
                .andExpect(content().string(containsString("Guide : émargement par QR code")));

        mockMvc.perform(get("/plateforme/frequentation").with(user("ecole").roles("ADMIN")))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/plateforme/frequentation"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void lesPagesPubliques_chargentLeScriptDeMesure() throws Exception {
        for (String page : List.of("/", "/inscription", "/confidentialite", "/emargement-qr-code")) {
            mockMvc.perform(get(page))
                    .andExpect(status().isOk())
                    .andExpect(content().string(containsString("/js/frequentation")));
        }
    }
}
