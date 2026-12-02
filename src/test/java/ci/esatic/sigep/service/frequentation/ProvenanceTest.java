package ci.esatic.sigep.service.frequentation;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** D'où vient un visiteur, et sur quel appareil : sans rien garder de l'adresse d'origine. */
class ProvenanceTest {

    private static final String SITE = "sigep.store";

    @Test
    void lesReseauxEtMoteursConnus_sontNommes() {
        assertThat(Provenance.source("", "https://l.facebook.com", SITE)).isEqualTo("Facebook");
        assertThat(Provenance.source("", "https://lm.facebook.com", SITE)).isEqualTo("Facebook");
        assertThat(Provenance.source("", "https://www.google.ci", SITE)).isEqualTo("Google");
        assertThat(Provenance.source("", "https://www.google.co.uk", SITE)).isEqualTo("Google");
        assertThat(Provenance.source("", "https://www.linkedin.com", SITE)).isEqualTo("LinkedIn");
        assertThat(Provenance.source("", "https://web.whatsapp.com", SITE)).isEqualTo("WhatsApp");
        assertThat(Provenance.source("", "https://t.co", SITE)).isEqualTo("X (Twitter)");
        assertThat(Provenance.source("", "https://www.g2.com", SITE)).isEqualTo("G2");
    }

    @Test
    void unSousDomaineDeGoogle_nEstPasToujoursUneRecherche() {
        assertThat(Provenance.source("", "https://gemini.google.com", SITE)).isEqualTo("Assistant IA");
        assertThat(Provenance.source("", "https://mail.google.com", SITE)).isEqualTo("E-mail");
    }

    @Test
    void lesApplicationsAndroid_sontReconnuesParLeurPaquet() {
        assertThat(Provenance.source("", "android-app://com.whatsapp", SITE)).isEqualTo("WhatsApp");
        assertThat(Provenance.source("", "android-app://com.whatsapp.w4b/", SITE)).isEqualTo("WhatsApp");
        assertThat(Provenance.source("", "android-app://com.google.android.gm", SITE)).isEqualTo("E-mail");
        assertThat(Provenance.source("", "android-app://com.inconnue.app", SITE)).isEqualTo(Provenance.DIRECT);
    }

    @Test
    void unLienDeCampagne_lEmporteSurLaProvenance() {
        // WhatsApp ne transmet souvent aucune provenance : le lien de campagne la donne.
        assertThat(Provenance.source("whatsapp", "", SITE)).isEqualTo("WhatsApp");
        assertThat(Provenance.source("FB", "https://www.google.com", SITE)).isEqualTo("Facebook");
        assertThat(Provenance.source("radio-abidjan", "", SITE)).isEqualTo("Radio-abidjan");
        assertThat(Provenance.source("<script>", "", SITE)).isEqualTo("Script");
    }

    @Test
    void sansProvenance_cEstUnAccesDirect_etUnAutreSite_gardeSonNom() {
        assertThat(Provenance.source("", "", SITE)).isEqualTo(Provenance.DIRECT);
        assertThat(Provenance.source(null, null, SITE)).isEqualTo(Provenance.DIRECT);
        assertThat(Provenance.source("", "javascript:alert(1)", SITE)).isEqualTo(Provenance.DIRECT);
        assertThat(Provenance.source("", "https://www.unytech-africa.com", SITE)).isEqualTo("unytech-africa.com");
    }

    @Test
    void uneAutrePageDuSite_estUneNavigationInterne() {
        assertThat(Provenance.estInterne("https://sigep.store", SITE)).isTrue();
        assertThat(Provenance.estInterne("https://www.sigep.store", SITE)).isTrue();
        assertThat(Provenance.estInterne("https://sigep.store.exemple.com", SITE)).isFalse();
        assertThat(Provenance.source("", "https://sigep.store", SITE)).isEqualTo(Provenance.INTERNE);
    }

    @Test
    void leGenreDAppareil_seLitDansLeNavigateur() {
        assertThat(Provenance.appareil("Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) Mobile/15E148"))
                .isEqualTo(Provenance.MOBILE);
        assertThat(Provenance.appareil("Mozilla/5.0 (Linux; Android 14; SM-A145F) Chrome/120.0 Mobile Safari/537.36"))
                .isEqualTo(Provenance.MOBILE);
        assertThat(Provenance.appareil("Mozilla/5.0 (Linux; Android 13; SM-X200) Chrome/120.0 Safari/537.36"))
                .isEqualTo(Provenance.TABLETTE);
        assertThat(Provenance.appareil("Mozilla/5.0 (iPad; CPU OS 16_0 like Mac OS X)")).isEqualTo(Provenance.TABLETTE);
        assertThat(Provenance.appareil("Mozilla/5.0 (Windows NT 10.0; Win64; x64) Chrome/120.0 Safari/537.36"))
                .isEqualTo(Provenance.ORDINATEUR);
    }

    @Test
    void laCampagne_estNettoyee() {
        assertThat(Provenance.campagne("lancement-30-11")).isEqualTo("lancement-30-11");
        assertThat(Provenance.campagne("rentrée 2027")).isEqualTo("rentrée 2027");
        assertThat(Provenance.campagne("<b>promo</b>")).isEqualTo("bpromob");
        assertThat(Provenance.campagne("  ")).isNull();
        assertThat(Provenance.campagne(null)).isNull();
    }
}
