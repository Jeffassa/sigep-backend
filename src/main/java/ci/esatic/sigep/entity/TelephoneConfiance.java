package ci.esatic.sigep.entity;

import ci.esatic.sigep.tenant.TenantListener;
import ci.esatic.sigep.tenant.TenantScoped;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.Filter;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;

/**
 * Téléphone avec lequel un enseignant émarge.
 *
 * <p>Le téléphone a créé dans sa puce de sécurité une paire de clés dont la partie privée ne
 * sort jamais. Elle signe chaque émargement ; le serveur vérifie la signature avec la partie
 * publique gardée ici. Un mot de passe prêté ne suffit donc pas à émarger : il faut aussi ce
 * téléphone, et l'empreinte de son titulaire quand la clé l'exige.
 *
 * <p>Une ligne par fiche d'enseignant et par clé. Un vacataire présente la même clé à chaque
 * établissement où il enseigne, et chacun la valide pour lui-même.
 */
@Entity
@Table(name = "telephones_confiance")
@Filter(name = "tenantFilter", condition = "etablissement_id = :tenantId")
@EntityListeners(TenantListener.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class TelephoneConfiance implements TenantScoped {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "enseignant_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Enseignant enseignant;

    /** SubjectPublicKeyInfo (DER), en base64. */
    @Column(name = "cle_publique", nullable = false, columnDefinition = "TEXT")
    private String clePublique;

    /** SHA-256 de la clé publique, en hexadécimal : identifie la clé, et donne le code affiché. */
    @Column(name = "empreinte_cle", nullable = false, length = 64)
    private String empreinteCle;

    /** SHA-256 de l'identifiant Android, propre à SIGEP sur ce téléphone. */
    @Column(name = "appareil_hache", length = 64)
    private String appareilHache;

    @Column(length = 80)
    private String fabricant;

    @Column(length = 80)
    private String modele;

    @Column(name = "version_android", length = 20)
    private String versionAndroid;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private StatutTelephone statut;

    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private MotifTelephone motif;

    /** La puce n'utilise la clé qu'après l'empreinte (ou le visage) du titulaire, à chaque émargement. */
    @Column(nullable = false)
    private boolean biometrie;

    /** À défaut d'empreinte : la puce exige le code de verrouillage du téléphone à chaque émargement. */
    @Column(name = "code_appareil", nullable = false)
    private boolean codeAppareil;

    /**
     * Le certificat d'Android atteste une clé dans une vraie puce, un système d'origine verrouillé
     * et l'application SIGEP officielle.
     */
    @Column(nullable = false)
    private boolean certifie;

    /** STRONGBOX, TEE ou LOGICIEL ; null si le téléphone n'a fourni aucune attestation. */
    @Column(name = "niveau_securite", length = 20)
    private String niveauSecurite;

    @Column(name = "demarrage_verifie", nullable = false)
    private boolean demarrageVerifie;

    @Column(name = "appli_officielle", nullable = false)
    private boolean appliOfficielle;

    /** Ce qui manque pour que le téléphone soit certifié, en clair ; null s'il l'est. */
    @Column(name = "raison_non_certifie", length = 255)
    private String raisonNonCertifie;

    @Column(name = "demande_le", nullable = false)
    private LocalDateTime demandeLe;

    @Column(name = "decide_le")
    private LocalDateTime decideLe;

    @Column(name = "decide_par")
    private String decidePar;

    @Column(name = "derniere_utilisation")
    private LocalDateTime derniereUtilisation;

    @Column(name = "etablissement_id")
    private Long etablissementId;

    /** Code à six chiffres, affiché aussi par l'application : l'administration compare les deux. */
    @Transient
    public String getCode() {
        return CodeTelephone.depuisEmpreinte(empreinteCle);
    }

    /** « Tecno Spark 10 », ou « Téléphone » si l'application n'a rien dit. */
    @Transient
    public String getNomAppareil() {
        String f = fabricant == null ? "" : fabricant.trim();
        String m = modele == null ? "" : modele.trim();
        if (!f.isEmpty() && !m.isEmpty() && !m.toLowerCase().startsWith(f.toLowerCase())) {
            return Character.toUpperCase(f.charAt(0)) + f.substring(1) + " " + m;
        }
        return m.isEmpty() ? (f.isEmpty() ? "Téléphone" : f) : m;
    }

    /**
     * Ce que la puce exige avant chaque émargement, selon le certificat d'Android : EMPREINTE, CODE
     * (code de verrouillage du téléphone), AUCUNE, ou NON_ATTESTEE quand le certificat n'a pas pu
     * être lu ou ne remonte pas à Google.
     */
    @Transient
    public String getVerification() {
        if (niveauSecurite == null) return "NON_ATTESTEE";
        if (biometrie) return "EMPREINTE";
        return codeAppareil ? "CODE" : "AUCUNE";
    }

    /** Le téléphone apporte toutes les garanties : clé certifiée et empreinte exigée. */
    @Transient
    public boolean isComplet() {
        return certifie && biometrie;
    }
}
