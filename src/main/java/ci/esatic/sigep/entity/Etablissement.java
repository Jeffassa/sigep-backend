package ci.esatic.sigep.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Établissement = TENANT du SaaS. Chaque donnée métier (utilisateurs, enseignants,
 * séances, émargements…) appartient à un seul établissement. L'isolation entre
 * établissements est assurée au Module 2 (filtre par {@code etablissement_id}).
 */
@Entity
@Table(name = "etablissements", uniqueConstraints = @UniqueConstraint(columnNames = "slug"))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Etablissement {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String nom;

    /** Identifiant court et unique (URL / futur sous-domaine), ex. "esatic". */
    @Column(nullable = false, unique = true)
    private String slug;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private Plan plan = Plan.FREE;

    /**
     * Validation du dossier d'inscription par le SUPER ADMIN : une inscription self-service
     * naît EN_ATTENTE (connexion bloquée) jusqu'à validation. Les établissements créés en
     * interne (défaut, plateforme) sont VALIDE d'office.
     */
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private StatutEtablissement statut = StatutEtablissement.VALIDE;

    @Builder.Default
    private boolean actif = true;

    /** Quota d'enseignants (0 = illimité). Utilisé pour le gating FREE (Module 3). */
    @Builder.Default
    private int maxEnseignants = 10;

    /**
     * Assistant de la console activé par l'établissement. Il envoie des données (pseudonymisées) à
     * un fournisseur d'IA hors de Côte d'Ivoire : désactivé tant qu'un administrateur ne l'a pas
     * choisi, et l'on garde qui l'a fait, et quand.
     */
    @Builder.Default
    @Column(name = "assistant_active", nullable = false)
    private boolean assistantActive = false;

    @Column(name = "assistant_active_le")
    private java.time.LocalDateTime assistantActiveLe;

    @Column(name = "assistant_active_par")
    private String assistantActivePar;

    @Builder.Default
    private LocalDateTime dateCreation = LocalDateTime.now();

    /**
     * Fin de la période d'abonnement payée (plans Pro/Entreprise). {@code null} = pas
     * d'expiration (plan Free gratuit, ou tenant illimité). Au-delà de cette date,
     * l'accès au SaaS est bloqué jusqu'au renouvellement (cf. AbonnementService).
     */
    private LocalDate dateExpiration;

    // ─── Configuration propre au tenant (V16) ───────────────────────────
    // Défauts = comportement historique (ESATIC / UTC+0) pour ne rien changer
    // aux établissements existants.

    /** Fuseau horaire IANA (ex. "Africa/Abidjan"). Base des calculs d'émargement et des crons (E1). */
    @Column(nullable = false, length = 64)
    @Builder.Default
    private String fuseau = "Africa/Abidjan";

    /** Locale (ex. "fr") : langue des e-mails, PDF et prompts IA (F5). */
    @Column(nullable = false, length = 10)
    @Builder.Default
    private String locale = "fr";

    /** Pays de l'établissement (code ISO à deux lettres, UEMOA), choisi à l'inscription. */
    @Column(name = "pays_code", length = 2)
    private String paysCode;

    /** Type d'établissement (SUPERIEUR, SECONDAIRE, …) : contextualise l'analyse IA (F5). */
    @Column(name = "type_etablissement", nullable = false, length = 40)
    @Builder.Default
    private String typeEtablissement = "SUPERIEUR";

    /** Profil de colonnes attendu par l'import planning de ce tenant. */
    @Column(name = "format_emploi_du_temps", nullable = false, length = 30)
    @Builder.Default
    private String formatEmploiDuTemps = "STANDARD";

    /** Tolérance d'émargement AVANT le début de séance, en minutes (E7). */
    @Column(name = "tolerance_avant_minutes", nullable = false)
    @Builder.Default
    private int toleranceAvantMinutes = 15;

    /** Tolérance d'émargement APRÈS la fin de séance, en minutes (E7). */
    @Column(name = "tolerance_apres_minutes", nullable = false)
    @Builder.Default
    private int toleranceApresMinutes = 30;

    /** Nom affiché (branding) ; à défaut, {@link #nom} est utilisé (E13). */
    @Column(name = "nom_affiche")
    private String nomAffiche;

    /** URL du logo de l'établissement (branding E13). */
    @Column(name = "logo_url", length = 512)
    private String logoUrl;

    /**
     * Image du logo, stockée en base.
     *
     * <p>En base et non sur le disque : l'hébergement recrée son système de fichiers à chaque
     * déploiement, si bien qu'un fichier déposé disparaîtrait au premier redémarrage — et
     * l'établissement verrait son logo s'effacer sans comprendre pourquoi.
     *
     * <p>{@code LAZY} parce que ce champ est lu à chaque page via le contexte du tenant : le
     * charger systématiquement ferait transiter l'image entière pour l'afficher en 32 pixels.
     */
    @lombok.ToString.Exclude
    @Basic(fetch = jakarta.persistence.FetchType.LAZY)
    @Column(name = "logo_donnees")
    private byte[] logoDonnees;

    /** Type MIME de l'image ci-dessus, restitué tel quel à la réponse HTTP. */
    @Column(name = "logo_type", length = 64)
    private String logoType;

    /** Couleur principale hex (ex. "#000666") ; null = couleur plateforme (E13). */
    @Column(name = "couleur_principale", length = 9)
    private String couleurPrincipale;

    /** Expéditeur des e-mails métier de ce tenant ; null = expéditeur plateforme (E9). */
    @Column(name = "email_from")
    private String emailFrom;

    /** Adresse de réponse des e-mails métier de ce tenant (E9). */
    @Column(name = "email_reply_to")
    private String emailReplyTo;

    /** Numéro Mobile Money d'encaissement propre à l'établissement (E11). */
    @Column(name = "mobile_money_numero", length = 40)
    private String mobileMoneyNumero;

    /** Clé kiosque QR propre au tenant (autorise l'affichage du QR) — remplace la variable globale (C4). */
    @Column(name = "kiosk_key", length = 64)
    private String kioskKey;

    /** Réseau d'où l'écran d'émargement peut s'afficher (IP ou plages CIDR). Vide : partout. */
    @Column(name = "ecran_reseaux", length = 500)
    private String ecranReseaux;

    /**
     * Zone d'émargement : le téléphone de l'enseignant doit se trouver à moins de
     * {@link #zoneRayonMetres} de ce point pour émarger. Sans centre : aucun contrôle.
     */
    @Column(name = "zone_latitude")
    private Double zoneLatitude;

    @Column(name = "zone_longitude")
    private Double zoneLongitude;

    @Column(name = "zone_rayon_metres")
    private Integer zoneRayonMetres;

    /**
     * Téléphone de confiance exigé : un émargement n'est accepté que signé par le téléphone que
     * l'administration a validé pour cet enseignant. Suppose une zone d'émargement définie.
     */
    @Builder.Default
    @Column(name = "telephone_exige", nullable = false)
    private boolean telephoneExige = false;

    @Column(name = "telephone_exige_le")
    private LocalDateTime telephoneExigeLe;

    @Column(name = "telephone_exige_par")
    private String telephoneExigePar;

    /**
     * Rapprochement avec les listes officielles de l'État (MESRS, MENA) : reconnu d'office si son
     * nom y figure sans ambiguïté, sinon à vérifier par la plateforme.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "reconnaissance", nullable = false, length = 20)
    @Builder.Default
    private StatutReconnaissance reconnaissance = StatutReconnaissance.A_VERIFIER;

    /** La fiche officielle retenue, recopiée : les listes sont remplacées à chaque import. */
    @Column(name = "officiel_source", length = 30)
    private String officielSource;

    @Column(name = "officiel_code", length = 20)
    private String officielCode;

    @Column(name = "officiel_nom")
    private String officielNom;

    /** Décision manuelle de la plateforme : son auteur, sa date et le constat qui la fonde. */
    @Column(name = "reconnaissance_auteur")
    private String reconnaissanceAuteur;

    @Column(name = "reconnaissance_date")
    private LocalDateTime reconnaissanceDate;

    @Column(name = "reconnaissance_constat", length = 500)
    private String reconnaissanceConstat;

    /** L'établissement vérifie la position de ses enseignants à l'émargement. */
    @Transient
    public boolean isZoneDefinie() {
        return zoneLatitude != null && zoneLongitude != null && zoneRayonMetres != null;
    }

    /** Libellé affichable du tenant : nom personnalisé si défini, sinon nom légal. */
    @Transient
    public String getNomEffectif() {
        return (nomAffiche != null && !nomAffiche.isBlank()) ? nomAffiche : nom;
    }
}
