package ci.esatic.sigep.integration;

import ci.esatic.sigep.config.DataInitializer;
import ci.esatic.sigep.entity.*;
import ci.esatic.sigep.repository.*;
import ci.esatic.sigep.security.JwtService;
import ci.esatic.sigep.service.telephone.ChaineDeTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Téléphone de confiance, de bout en bout : activation depuis l'application, validation dans la
 * console, puis émargements signés (ou non) quand l'établissement l'exige.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class TelephoneConfianceTest {

    @MockitoBean private DataInitializer dataInitializer;

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private JwtService jwtService;
    @Autowired private RoleRepository roleRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private EtablissementRepository etablissementRepository;
    @Autowired private EnseignantRepository enseignantRepository;
    @Autowired private MatiereRepository matiereRepository;
    @Autowired private ClasseRepository classeRepository;
    @Autowired private SalleRepository salleRepository;
    @Autowired private SeanceRepository seanceRepository;
    @Autowired private EmargementRepository emargementRepository;
    @Autowired private TelephoneConfianceRepository telephoneRepository;

    private static final double LAT = 5.35996;
    private static final double LON = -4.00826;
    private static final double PRECISION = 12.0;

    private Etablissement ecole;
    private User admin;
    private User prof;
    private User collegue;
    private String jwtProf;
    private String jwtCollegue;
    private Long seanceId;

    @BeforeEach
    void setUp() {
        LocalTime now = LocalTime.now();
        assumeTrue(now.isAfter(LocalTime.of(0, 20)) && now.isBefore(LocalTime.of(23, 25)),
                "Test ignoré dans la fenêtre minuit (calcul de tolérance horaire)");

        long n = System.nanoTime();
        ecole = etablissementRepository.save(Etablissement.builder().nom("Lycée Test").slug("tel-" + n)
                .plan(Plan.PRO).kioskKey("cle-tel-" + n)
                .zoneLatitude(5.359950).zoneLongitude(-4.008260).zoneRayonMetres(300)
                .build());

        Role roleProf = roleRepository.findByName(ERole.ROLE_ENSEIGNANT)
                .orElseGet(() -> roleRepository.save(new Role(null, ERole.ROLE_ENSEIGNANT)));
        Role roleAdmin = roleRepository.findByName(ERole.ROLE_ADMIN)
                .orElseGet(() -> roleRepository.save(new Role(null, ERole.ROLE_ADMIN)));

        admin = userRepository.save(User.builder().email("admin-" + n + "@test.local").password("{noop}x")
                .roles(new HashSet<>(Set.of(roleAdmin))).etablissement(ecole).build());
        prof = userRepository.save(User.builder().email("prof-" + n + "@test.local").password("{noop}x")
                .roles(new HashSet<>(Set.of(roleProf))).etablissement(ecole).build());
        collegue = userRepository.save(User.builder().email("collegue-" + n + "@test.local").password("{noop}x")
                .roles(new HashSet<>(Set.of(roleProf))).etablissement(ecole).build());

        Enseignant ens = enseignantRepository.save(Enseignant.builder().matricule("TEL-1-" + n).nom("Kone")
                .prenom("Awa").statut(StatutEnseignant.VALIDATED).user(prof).etablissementId(ecole.getId()).build());
        enseignantRepository.save(Enseignant.builder().matricule("TEL-2-" + n).nom("Yao")
                .prenom("Paul").statut(StatutEnseignant.VALIDATED).user(collegue).etablissementId(ecole.getId()).build());

        Matiere matiere = matiereRepository.save(Matiere.builder().libelle("Physique").build());
        Classe classe = classeRepository.save(Classe.builder().libelle("Tle D").filiere("D").niveau(3).build());
        Salle salle = salleRepository.save(Salle.builder().libelle("S1").batiment("A").capacite(40).build());
        seanceId = seanceRepository.save(Seance.builder()
                .date(LocalDate.now()).heureDebut(now).heureFin(now.plusMinutes(1))
                .matiere(matiere).classe(classe).salle(salle).enseignant(ens)
                .etablissementId(ecole.getId())
                .type(TypeSeance.NORMALE).statut(StatutSeance.A_FAIRE).build()).getId();

        jwtProf = jwtService.generateToken(prof);
        jwtCollegue = jwtService.generateToken(collegue);
    }

    // ─── Outils ─────────────────────────────────────────────────────────────────

    private ResultActions activer(String jwt, ChaineDeTest c, String androidId) throws Exception {
        String defi = lire(mockMvc.perform(post("/api/telephone/defi").header("Authorization", "Bearer " + jwt))
                .andExpect(status().isOk())).path("data").path("defi").asString();
        String charge = objectMapper.writeValueAsString(Map.of("v", 1, "usage", "ACTIVATION", "defi", defi));
        Map<String, Object> corps = new LinkedHashMap<>();
        corps.put("defi", defi);
        corps.put("chaine", c.base64());
        corps.put("preuve", Map.of("charge", charge, "signature", c.signer(charge)));
        corps.put("androidId", androidId);
        corps.put("fabricant", "TECNO");
        corps.put("modele", "TECNO KI5k");
        corps.put("versionAndroid", "13");
        return mockMvc.perform(post("/api/telephone").header("Authorization", "Bearer " + jwt)
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(corps)));
    }

    private Long activerEtValider(ChaineDeTest c) throws Exception {
        Long id = lire(activer(jwtProf, c, "android-prof").andExpect(status().isOk())).path("data").path("id").asLong();
        mockMvc.perform(post("/admin/telephones/" + id + "/valider").with(user(admin)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        return id;
    }

    private void exiger() throws Exception {
        mockMvc.perform(post("/admin/telephones/exiger").with(user(admin)).with(csrf()).param("actif", "true"))
                .andExpect(status().is3xxRedirection());
        assertThat(etablissementRepository.findById(ecole.getId()).orElseThrow().isTelephoneExige()).isTrue();
    }

    private Map<String, Object> position() {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("latitude", LAT);
        p.put("longitude", LON);
        p.put("precisionMetres", PRECISION);
        p.put("positionSimulee", false);
        return p;
    }

    /** La charge que signe l'application : séance, empreinte du QR, position. */
    private String charge(String qrToken, Map<String, Object> position) throws Exception {
        Map<String, Object> c = new LinkedHashMap<>();
        c.put("v", 1);
        c.put("usage", "EMARGEMENT");
        c.put("seanceId", seanceId);
        c.put("qr", HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(qrToken.getBytes(StandardCharsets.UTF_8))));
        c.putAll(position);
        return objectMapper.writeValueAsString(c);
    }

    private ResultActions emarger(String jwt, String qrToken, Map<String, Object> position,
                                  Map<String, String> preuve) throws Exception {
        return emarger("/api/emargements", jwt, qrToken, position, preuve);
    }

    private ResultActions emarger(String chemin, String jwt, String qrToken, Map<String, Object> position,
                                  Map<String, String> preuve) throws Exception {
        Map<String, Object> corps = new LinkedHashMap<>();
        corps.put("seanceId", seanceId);
        corps.put("qrToken", qrToken);
        corps.put("signatureBase64", "aGVsbG8=");
        corps.putAll(position);
        if (preuve != null) corps.put("telephone", preuve);
        return mockMvc.perform(post(chemin).header("Authorization", "Bearer " + jwt)
                .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(corps)));
    }

    private Map<String, String> preuve(ChaineDeTest c, String charge) {
        return Map.of("charge", charge, "signature", c.signer(charge));
    }

    private String qr() {
        return jwtService.generateUniversalQrToken(30_000L, ecole.getId());
    }

    private JsonNode lire(ResultActions r) throws Exception {
        return objectMapper.readTree(r.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private String code(ResultActions r) throws Exception {
        return lire(r).path("data").path("code").asString();
    }

    // ─── Activation ─────────────────────────────────────────────────────────────

    @Test
    void activation_creeUneDemandeEnAttente_avecLeCodeDeLaCle() throws Exception {
        ChaineDeTest c = ChaineDeTest.creer();
        JsonNode r = lire(activer(jwtProf, c, "android-prof").andExpect(status().isOk()));

        assertThat(r.path("data").path("statut").asString()).isEqualTo("EN_ATTENTE");
        assertThat(r.path("data").path("code").asString()).isEqualTo(CodeTelephone.depuisEmpreinte(c.empreinte()));
        // Chaîne de test : pas signée par Google, donc pas certifiée — mais bien enregistrée.
        assertThat(r.path("data").path("certifie").asBoolean()).isFalse();

        JsonNode etat = lire(mockMvc.perform(get("/api/telephone").param("empreinte", c.empreinte())
                .header("Authorization", "Bearer " + jwtProf)).andExpect(status().isOk()));
        assertThat(etat.path("data").path("telephone").path("statut").asString()).isEqualTo("EN_ATTENTE");
        assertThat(etat.path("data").path("zoneDefinie").asBoolean()).isTrue();

        // La même clé présentée deux fois ne crée pas deux demandes.
        activer(jwtProf, c, "android-prof").andExpect(status().isOk());
        assertThat(telephoneRepository.countByStatut(StatutTelephone.EN_ATTENTE)).isEqualTo(1);
    }

    @Test
    void activation_signeeParUneAutreCle_estRefusee() throws Exception {
        ChaineDeTest c = ChaineDeTest.creer();
        ChaineDeTest autre = ChaineDeTest.creer();
        String defi = lire(mockMvc.perform(post("/api/telephone/defi").header("Authorization", "Bearer " + jwtProf)))
                .path("data").path("defi").asString();
        String charge = objectMapper.writeValueAsString(Map.of("v", 1, "usage", "ACTIVATION", "defi", defi));
        Map<String, Object> corps = Map.of("defi", defi, "chaine", c.base64(),
                "preuve", Map.of("charge", charge, "signature", autre.signer(charge)));
        mockMvc.perform(post("/api/telephone").header("Authorization", "Bearer " + jwtProf)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(corps)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.code").value("TELEPHONE_INVALIDE"));
    }

    @Test
    void activation_avecUnDefiEmisPourUnAutreCompte_estRefusee() throws Exception {
        ChaineDeTest c = ChaineDeTest.creer();
        String defiCollegue = lire(mockMvc.perform(post("/api/telephone/defi")
                .header("Authorization", "Bearer " + jwtCollegue))).path("data").path("defi").asString();
        String charge = objectMapper.writeValueAsString(Map.of("v", 1, "usage", "ACTIVATION", "defi", defiCollegue));
        Map<String, Object> corps = Map.of("defi", defiCollegue, "chaine", c.base64(),
                "preuve", Map.of("charge", charge, "signature", c.signer(charge)));
        mockMvc.perform(post("/api/telephone").header("Authorization", "Bearer " + jwtProf)
                        .contentType(MediaType.APPLICATION_JSON).content(objectMapper.writeValueAsString(corps)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.code").value("DEFI_EXPIRE"));
    }

    @Test
    void unTelephone_neSertQuAUnSeulEnseignant() throws Exception {
        activer(jwtProf, ChaineDeTest.creer(), "meme-telephone").andExpect(status().isOk());
        activer(jwtCollegue, ChaineDeTest.creer(), "meme-telephone")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.code").value("TELEPHONE_DEJA_UTILISE"));
    }

    @Test
    void unChangementDeTelephone_remplaceLAncien_aLaValidation() throws Exception {
        Long ancien = activerEtValider(ChaineDeTest.creer());
        ChaineDeTest nouveau = ChaineDeTest.creer();
        Long id = lire(activer(jwtProf, nouveau, "autre-android").andExpect(status().isOk()))
                .path("data").path("id").asLong();
        assertThat(telephoneRepository.findById(id).orElseThrow().getMotif()).isEqualTo(MotifTelephone.CHANGEMENT);

        mockMvc.perform(post("/admin/telephones/" + id + "/valider").with(user(admin)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        assertThat(telephoneRepository.findById(id).orElseThrow().getStatut()).isEqualTo(StatutTelephone.ACTIF);
        assertThat(telephoneRepository.findById(ancien).orElseThrow().getStatut()).isEqualTo(StatutTelephone.REMPLACE);
    }

    @Test
    void uneNouvelleCleSurLeMemeTelephone_estSignalee() throws Exception {
        activerEtValider(ChaineDeTest.creer());
        Long id = lire(activer(jwtProf, ChaineDeTest.creer(), "android-prof").andExpect(status().isOk()))
                .path("data").path("id").asLong();
        assertThat(telephoneRepository.findById(id).orElseThrow().getMotif()).isEqualTo(MotifTelephone.CLE_RENOUVELEE);
    }

    // ─── Émargement ─────────────────────────────────────────────────────────────

    @Test
    void exige_unEmargementSigneParLeTelephoneValide_estAccepte() throws Exception {
        ChaineDeTest c = ChaineDeTest.creer();
        Long id = activerEtValider(c);
        exiger();

        String qr = qr();
        emarger(jwtProf, qr, position(), preuve(c, charge(qr, position())))
                .andExpect(status().isOk());

        Emargement e = emargementRepository.findBySeanceId(seanceId).orElseThrow();
        assertThat(e.getTelephoneId()).isEqualTo(id);
        assertThat(telephoneRepository.findById(id).orElseThrow().getDerniereUtilisation()).isNotNull();
    }

    @Test
    void exige_sansSignature_estRefuse_etLeQrResteUtilisable() throws Exception {
        ChaineDeTest c = ChaineDeTest.creer();
        activerEtValider(c);
        exiger();

        String qr = qr();
        emarger(jwtProf, qr, position(), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.code").value("TELEPHONE_NON_RECONNU"));
        // Le refus n'a pas consommé le QR : depuis le bon téléphone, il passe.
        emarger(jwtProf, qr, position(), preuve(c, charge(qr, position()))).andExpect(status().isOk());
    }

    @Test
    void exige_unAutreTelephone_avecLeBonMotDePasse_estRefuse() throws Exception {
        activerEtValider(ChaineDeTest.creer());
        exiger();

        ChaineDeTest telephoneDuCollegue = ChaineDeTest.creer();
        String qr = qr();
        emarger(jwtProf, qr, position(), preuve(telephoneDuCollegue, charge(qr, position())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.code").value("TELEPHONE_NON_RECONNU"));
        assertThat(emargementRepository.existsBySeanceId(seanceId)).isFalse();
    }

    @Test
    void exige_uneSignatureDUneAutreDemande_estRefusee() throws Exception {
        ChaineDeTest c = ChaineDeTest.creer();
        activerEtValider(c);
        exiger();

        String qr = qr();
        Map<String, Object> ailleurs = position();
        ailleurs.put("latitude", 5.4);
        // Signée pour une position, envoyée avec une autre.
        emarger(jwtProf, qr, position(), preuve(c, charge(qr, ailleurs)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.code").value("TELEPHONE_NON_RECONNU"));
        // Signée pour un autre QR.
        emarger(jwtProf, qr, position(), preuve(c, charge(qr(), position())))
                .andExpect(status().isBadRequest());
    }

    @Test
    void exige_sansTelephoneActif_lEnseignantSaitQuoiFaire() throws Exception {
        exiger();
        String qr = qr();
        emarger(jwtProf, qr, position(), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.code").value("TELEPHONE_NON_ACTIVE"));

        activer(jwtProf, ChaineDeTest.creer(), "android-prof").andExpect(status().isOk());
        emarger(jwtProf, qr, position(), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.code").value("TELEPHONE_EN_ATTENTE"));
    }

    @Test
    void exige_unTelephoneRetire_neSertPlus() throws Exception {
        ChaineDeTest c = ChaineDeTest.creer();
        Long id = activerEtValider(c);
        exiger();
        mockMvc.perform(post("/admin/telephones/" + id + "/retirer").with(user(admin)).with(csrf()))
                .andExpect(status().is3xxRedirection());

        String qr = qr();
        emarger(jwtProf, qr, position(), preuve(c, charge(qr, position())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.code").value("TELEPHONE_NON_ACTIVE"));
    }

    @Test
    void nonExige_sansSignature_rienNeChange_etUneSignatureValideEstRetenue() throws Exception {
        ChaineDeTest c = ChaineDeTest.creer();
        Long id = activerEtValider(c);

        String qr = qr();
        emarger(jwtProf, qr, position(), preuve(c, charge(qr, position()))).andExpect(status().isOk());
        assertThat(emargementRepository.findBySeanceId(seanceId).orElseThrow().getTelephoneId()).isEqualTo(id);
    }

    @Test
    void nonExige_unEmargementSansSignature_resteAccepte() throws Exception {
        emarger(jwtProf, qr(), position(), null).andExpect(status().isOk());
        assertThat(emargementRepository.findBySeanceId(seanceId).orElseThrow().getTelephoneId()).isNull();
    }

    @Test
    void exige_horsLigne_laSignatureFaiteAuScanEstVerifiee() throws Exception {
        ChaineDeTest c = ChaineDeTest.creer();
        Long id = activerEtValider(c);
        exiger();

        String qr = qr();
        emarger("/api/emargements/hors-ligne", jwtProf, qr, position(), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.data.code").value("TELEPHONE_NON_RECONNU"));
        emarger("/api/emargements/hors-ligne", jwtProf, qr, position(), preuve(c, charge(qr, position())))
                .andExpect(status().isOk());
        assertThat(emargementRepository.findBySeanceId(seanceId).orElseThrow().getTelephoneId()).isEqualTo(id);
    }

    // ─── Console ────────────────────────────────────────────────────────────────

    @Test
    void exigerLeTelephone_supposeUneZone_etLaZoneNePeutPlusEtreRetiree() throws Exception {
        exiger();
        mockMvc.perform(post("/admin/ecran-emargement/zone").with(user(admin)).with(csrf()).param("retirer", "1"))
                .andExpect(redirectedUrl("/admin/ecran-emargement#zone"));
        assertThat(etablissementRepository.findById(ecole.getId()).orElseThrow().isZoneDefinie()).isTrue();

        mockMvc.perform(post("/admin/telephones/exiger").with(user(admin)).with(csrf()).param("actif", "false"))
                .andExpect(status().is3xxRedirection());
        mockMvc.perform(post("/admin/ecran-emargement/zone").with(user(admin)).with(csrf()).param("retirer", "1"))
                .andExpect(redirectedUrl("/admin/ecran-emargement?zoneRetiree=1#zone"));

        // Sans zone, impossible de l'exiger.
        mockMvc.perform(post("/admin/telephones/exiger").with(user(admin)).with(csrf()).param("actif", "true"))
                .andExpect(flash().attributeExists("error"));
        assertThat(etablissementRepository.findById(ecole.getId()).orElseThrow().isTelephoneExige()).isFalse();
    }

    @Test
    void laConsole_montreLaDemandeEtSonCode() throws Exception {
        ChaineDeTest c = ChaineDeTest.creer();
        String code = code(activer(jwtProf, c, "android-prof").andExpect(status().isOk()));

        String page = mockMvc.perform(get("/admin/telephones").with(user(admin)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(page).contains("Téléphones à valider").contains(code).contains("Kone").contains("Non certifié")
                // Chaîne de test non signée par Google : ce que la puce exige n'est pas attesté.
                .contains("Vérification non attestée");
    }

    @Test
    void validerEnLot_laisseDeCoteLesTelephonesNonCertifies() throws Exception {
        activer(jwtProf, ChaineDeTest.creer(), "android-prof").andExpect(status().isOk());
        mockMvc.perform(post("/admin/telephones/valider-certifies").with(user(admin)).with(csrf()))
                .andExpect(status().is3xxRedirection());
        // Chaîne de test non signée par Google : à valider un par un.
        assertThat(telephoneRepository.countByStatut(StatutTelephone.EN_ATTENTE)).isEqualTo(1);
    }

    @Test
    void unEnseignant_nePeutPasValiderSonPropreTelephone() throws Exception {
        Long id = lire(activer(jwtProf, ChaineDeTest.creer(), "android-prof").andExpect(status().isOk()))
                .path("data").path("id").asLong();
        mockMvc.perform(post("/admin/telephones/" + id + "/valider").with(user(prof)).with(csrf()))
                .andExpect(status().isForbidden());
        assertThat(telephoneRepository.findById(id).orElseThrow().getStatut()).isEqualTo(StatutTelephone.EN_ATTENTE);
    }
}
