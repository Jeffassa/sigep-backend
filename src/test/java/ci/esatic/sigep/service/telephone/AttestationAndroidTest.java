package ci.esatic.sigep.service.telephone;

import org.junit.jupiter.api.Test;

import java.security.cert.X509Certificate;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AttestationAndroidTest {

    private static final String SIGNATURE_HEX = HexFormat.of().formatHex(ChaineDeTest.SIGNATURE_APPLI);

    private static AttestationAndroid verificateur(ChaineDeTest c) {
        return new AttestationAndroid(List.of(c.racine.getPublic()), ChaineDeTest.PAQUET, Set.of(SIGNATURE_HEX));
    }

    private static AttestationAndroid.Resultat analyser(ChaineDeTest.Options o) throws Exception {
        ChaineDeTest c = ChaineDeTest.creer(o);
        return verificateur(c).analyser(c.chaine);
    }

    @Test
    void unTelephoneEnOrdre_estCertifie_etExigeLEmpreinte() throws Exception {
        ChaineDeTest c = ChaineDeTest.creer();
        AttestationAndroid.Resultat r = verificateur(c).analyser(c.chaine);

        assertThat(r.chaineGoogle()).isTrue();
        assertThat(r.niveau()).isEqualTo(AttestationAndroid.Niveau.TEE);
        assertThat(r.biometrie()).isTrue();
        assertThat(r.demarrageVerifie()).isTrue();
        assertThat(r.appliOfficielle()).isTrue();
        assertThat(r.certifie()).isTrue();
        assertThat(r.raisons()).isEmpty();
        assertThat(r.cle().getEncoded()).isEqualTo(c.feuille.getPublic().getEncoded());
    }

    @Test
    void strongBox_estReconnu() throws Exception {
        ChaineDeTest.Options o = new ChaineDeTest.Options();
        o.niveau = 2;
        assertThat(analyser(o).niveau()).isEqualTo(AttestationAndroid.Niveau.STRONGBOX);
    }

    @Test
    void uneChaineQuiNeRemontePasAGoogle_neProuveRien() throws Exception {
        ChaineDeTest c = ChaineDeTest.creer();
        ChaineDeTest autre = ChaineDeTest.creer();
        AttestationAndroid.Resultat r = verificateur(autre).analyser(c.chaine);

        assertThat(r.chaineGoogle()).isFalse();
        assertThat(r.certifie()).isFalse();
        // Une description non garantie peut affirmer n'importe quoi : rien n'en est retenu.
        assertThat(r.biometrie()).isFalse();
        assertThat(r.raisons()).contains("certificat non émis par Google");
    }

    @Test
    void uneChaineAlteree_nEstPasReconnue() throws Exception {
        ChaineDeTest c = ChaineDeTest.creer();
        ChaineDeTest autre = ChaineDeTest.creer();
        // La feuille d'une chaîne, l'intermédiaire et la racine d'une autre.
        List<X509Certificate> melange = List.of(c.chaine.get(0), autre.chaine.get(1), autre.chaine.get(2));
        assertThat(verificateur(autre).analyser(melange).chaineGoogle()).isFalse();
    }

    @Test
    void uneCleHorsDeLaPuce_nEstPasCertifiee() throws Exception {
        ChaineDeTest.Options o = new ChaineDeTest.Options();
        o.niveau = 0;
        AttestationAndroid.Resultat r = analyser(o);
        assertThat(r.niveau()).isEqualTo(AttestationAndroid.Niveau.LOGICIEL);
        assertThat(r.certifie()).isFalse();
        assertThat(r.biometrie()).isFalse();
    }

    @Test
    void sansAuthentification_pasDEmpreinte() throws Exception {
        ChaineDeTest.Options o = new ChaineDeTest.Options();
        o.sansAuth = true;
        AttestationAndroid.Resultat r = analyser(o);
        assertThat(r.biometrie()).isFalse();
        assertThat(r.certifie()).isTrue();
    }

    @Test
    void codePinAccepte_neComptePasCommeEmpreinte() throws Exception {
        ChaineDeTest.Options o = new ChaineDeTest.Options();
        o.typeAuth = 3L; // code ou biométrie : un code se prête
        assertThat(analyser(o).biometrie()).isFalse();
    }

    @Test
    void authentificationValablePlusieursMinutes_neCompteParCommeEmpreinteAChaqueUsage() throws Exception {
        ChaineDeTest.Options o = new ChaineDeTest.Options();
        o.delai = 300L;
        assertThat(analyser(o).biometrie()).isFalse();
    }

    @Test
    void sansLecteurDEmpreinte_leCodeDuTelephoneExigeAChaqueUsage_estReconnu() throws Exception {
        ChaineDeTest.Options o = new ChaineDeTest.Options();
        o.typeAuth = 1L; // code de verrouillage seul, à chaque usage (Android 11 et plus)
        AttestationAndroid.Resultat r = analyser(o);
        assertThat(r.biometrie()).isFalse();
        assertThat(r.code()).isTrue();
        assertThat(r.certifie()).isTrue();
    }

    @Test
    void codeOuEmpreinteQuelquesSecondes_commeSurAndroid10_compteCommeCode() throws Exception {
        ChaineDeTest.Options o = new ChaineDeTest.Options();
        o.typeAuth = 3L;
        o.delai = 15L;
        AttestationAndroid.Resultat r = analyser(o);
        assertThat(r.biometrie()).isFalse();
        assertThat(r.code()).isTrue();
    }

    @Test
    void unCodeValablePlusieursMinutes_neCompteNiCommeCodeNiCommeEmpreinte() throws Exception {
        ChaineDeTest.Options o = new ChaineDeTest.Options();
        o.typeAuth = 1L;
        o.delai = 300L;
        AttestationAndroid.Resultat r = analyser(o);
        assertThat(r.code()).isFalse();
        assertThat(r.biometrie()).isFalse();
    }

    @Test
    void lEmpreinte_nEstPasComptéeCommeUnCode() throws Exception {
        AttestationAndroid.Resultat r = analyser(new ChaineDeTest.Options());
        assertThat(r.biometrie()).isTrue();
        assertThat(r.code()).isFalse();
    }

    @Test
    void sansAuthentificationNiCode_rienNEstExige() throws Exception {
        ChaineDeTest.Options o = new ChaineDeTest.Options();
        o.typeAuth = null;
        o.sansAuth = true;
        AttestationAndroid.Resultat r = analyser(o);
        assertThat(r.biometrie()).isFalse();
        assertThat(r.code()).isFalse();
    }

    @Test
    void chargeurDeverrouille_ouSystemeModifie_nEstPasCertifie() throws Exception {
        ChaineDeTest.Options deverrouille = new ChaineDeTest.Options();
        deverrouille.verrouille = false;
        assertThat(analyser(deverrouille).demarrageVerifie()).isFalse();
        assertThat(analyser(deverrouille).certifie()).isFalse();

        ChaineDeTest.Options modifie = new ChaineDeTest.Options();
        modifie.etatDemarrage = 2;
        assertThat(analyser(modifie).certifie()).isFalse();
    }

    @Test
    void autreApplication_ouAutreSignature_nEstPasOfficielle() throws Exception {
        ChaineDeTest.Options paquet = new ChaineDeTest.Options();
        paquet.paquet = "com.exemple.copie";
        assertThat(analyser(paquet).appliOfficielle()).isFalse();

        ChaineDeTest.Options signature = new ChaineDeTest.Options();
        signature.signatureAppli = new byte[32];
        AttestationAndroid.Resultat r = analyser(signature);
        assertThat(r.appliOfficielle()).isFalse();
        assertThat(r.certifie()).isFalse();
        assertThat(r.raisons()).contains("application autre que SIGEP officielle");
    }

    @Test
    void sansAttestation_laCleResteUtilisable_maisNonCertifiee() throws Exception {
        ChaineDeTest.Options o = new ChaineDeTest.Options();
        o.description = false;
        ChaineDeTest c = ChaineDeTest.creer(o);
        AttestationAndroid.Resultat r = verificateur(c).analyser(c.chaine);
        assertThat(r.cle()).isNotNull();
        assertThat(r.certifie()).isFalse();
        assertThat(r.raisons()).contains("aucune attestation fournie par le téléphone");
    }

    @Test
    void uneCleRsa_estRefusee() {
        ChaineDeTest.Options o = new ChaineDeTest.Options();
        o.rsa = true;
        ChaineDeTest c = ChaineDeTest.creer(o);
        assertThatThrownBy(() -> verificateur(c).analyser(c.chaine))
                .isInstanceOf(AttestationAndroid.AttestationInvalideException.class);
    }

    @Test
    void desOctetsQuelconques_sontRefuses() {
        assertThatThrownBy(() -> AttestationAndroid.lireChaine(List.of(new byte[]{1, 2, 3})))
                .isInstanceOf(AttestationAndroid.AttestationInvalideException.class);
        assertThatThrownBy(() -> AttestationAndroid.lireChaine(List.of()))
                .isInstanceOf(AttestationAndroid.AttestationInvalideException.class);
    }

    @Test
    void lesRacinesDeGoogle_sontEmbarquees() {
        assertThat(RacinesGoogle.charger()).hasSize(2);
    }
}
