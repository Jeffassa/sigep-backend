package ci.esatic.sigep.service;

import ci.esatic.sigep.dto.request.ActivationTelephoneRequest;
import ci.esatic.sigep.dto.request.PreuveTelephone;
import ci.esatic.sigep.dto.response.EtatTelephoneResponse;
import ci.esatic.sigep.dto.response.TelephoneResponse;
import ci.esatic.sigep.entity.*;
import ci.esatic.sigep.exception.MetierException;
import ci.esatic.sigep.exception.ResourceNotFoundException;
import ci.esatic.sigep.repository.EnseignantRepository;
import ci.esatic.sigep.repository.EtablissementRepository;
import ci.esatic.sigep.repository.TelephoneConfianceRepository;
import ci.esatic.sigep.service.telephone.AttestationAndroid;
import ci.esatic.sigep.service.telephone.DefiTelephone;
import ci.esatic.sigep.service.telephone.RevocationAttestation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.Signature;
import java.security.cert.X509Certificate;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Téléphone de confiance : le téléphone avec lequel chaque enseignant émarge.
 *
 * <p>L'application crée une clé dans la puce du téléphone et la présente ici avec son certificat
 * d'attestation. L'administration de l'établissement valide le téléphone, en comparant le code
 * affiché par l'application à celui de la console. Ensuite, chaque émargement porte une
 * signature de cette clé : avec un autre téléphone, même avec le bon mot de passe, la signature
 * manque, et l'émargement est refusé si l'établissement exige le téléphone de confiance.
 *
 * <p>Tant que l'établissement ne l'exige pas, une signature valide est simplement enregistrée
 * avec l'émargement, et son absence ne bloque rien : chacun peut activer son téléphone avant que
 * l'établissement ne bascule.
 */
@Service
@RequiredArgsConstructor
@Slf4j
public class TelephoneConfianceService {

    static final String USAGE_ACTIVATION = "ACTIVATION";
    static final String USAGE_EMARGEMENT = "EMARGEMENT";
    private static final String CHEMIN = "/api/telephone";

    private static final List<StatutTelephone> EN_COURS = List.of(StatutTelephone.ACTIF, StatutTelephone.EN_ATTENTE);

    private final TelephoneConfianceRepository telephones;
    private final EnseignantRepository enseignants;
    private final EtablissementRepository etablissements;
    private final EtablissementCourantService etablissementCourant;
    private final AttestationAndroid attestation;
    private final RevocationAttestation revocation;
    private final DefiTelephone defis;
    private final JournalSecuriteService journal;
    private final ObjectMapper json;

    // ─── Application mobile ─────────────────────────────────────────────────────

    /**
     * État vu depuis CE téléphone : l'application envoie l'empreinte de sa propre clé, et reçoit
     * la ligne qui la porte. Une demande déposée depuis un autre téléphone ne s'affiche donc pas
     * ici sous un faux code.
     */
    @Transactional(readOnly = true)
    public EtatTelephoneResponse etat(Long userId, String empreinte) {
        Enseignant ens = fiche(userId);
        Etablissement etab = etablissementDe(ens);
        String e = normaliserEmpreinte(empreinte);
        TelephoneConfiance celui = e == null ? null
                : telephones.findFirstByEnseignantIdAndEmpreinteCleOrderByIdDesc(ens.getId(), e).orElse(null);
        TelephoneConfiance actif = telephones
                .findFirstByEnseignantIdAndStatut(ens.getId(), StatutTelephone.ACTIF).orElse(null);
        boolean autre = actif != null && (celui == null || !actif.getId().equals(celui.getId()));
        return new EtatTelephoneResponse(
                etab != null && etab.isTelephoneExige(),
                etab != null && etab.isZoneDefinie(),
                celui == null ? null : vue(celui),
                autre,
                autre ? actif.getNomAppareil() : null);
    }

    /** Défi frais à signer par la clé, valable dix minutes, pour l'établissement de travail. */
    @Transactional(readOnly = true)
    public String defi(Long userId) {
        Enseignant ens = fiche(userId);
        return defis.emettre(userId, ens.getEtablissementId());
    }

    /**
     * Enregistre le téléphone qui présente sa clé, en attente de validation.
     *
     * <p>La demande est refusée si la chaîne ne contient pas de clé utilisable, si la signature
     * du défi ne correspond pas à cette clé, ou si ce téléphone est déjà celui d'un autre
     * enseignant de l'établissement. Un téléphone non certifié (pas d'attestation, système
     * modifié…) est enregistré quand même, avec ce qui lui manque : l'administration décide.
     */
    @Transactional
    public TelephoneResponse activer(Long userId, ActivationTelephoneRequest req) {
        Enseignant ens = fiche(userId);
        Long etabId = ens.getEtablissementId();
        if (!defis.verifier(req.getDefi(), userId, etabId)) {
            throw new MetierException("DEFI_EXPIRE", "L'activation a expiré : recommencez.");
        }

        List<X509Certificate> chaine;
        AttestationAndroid.Resultat r;
        try {
            chaine = AttestationAndroid.lireChaine(decoder(req.getChaine()));
            r = attestation.analyser(chaine);
        } catch (AttestationAndroid.AttestationInvalideException e) {
            journaliser(TypeEvenement.TELEPHONE_ACTIVATION_REFUSEE, ens, CHEMIN, "Clé illisible : " + e.getMessage());
            throw new MetierException("TELEPHONE_INVALIDE",
                    "Ce téléphone n'a pas fourni de clé utilisable. Mettez SIGEP à jour, puis recommencez.");
        }

        // Le téléphone détient la clé : il a signé le défi avec elle.
        if (!signatureValide(r.cle(), req.getPreuve()) || !chargeActivation(req.getPreuve().getCharge(), req.getDefi())) {
            journaliser(TypeEvenement.TELEPHONE_ACTIVATION_REFUSEE, ens, CHEMIN, "Signature du défi invalide");
            throw new MetierException("TELEPHONE_INVALIDE",
                    "La signature du téléphone ne correspond pas à sa clé. Recommencez l'activation.");
        }

        String empreinte = sha256Hex(r.cle().getEncoded());
        String appareil = hacherAppareil(req.getAndroidId());

        // Un téléphone, un enseignant : deux comptes sur un même téléphone ne sont pas deux personnes.
        if (appareil != null) {
            List<TelephoneConfiance> autres = telephones.autresAvecAppareil(appareil, ens.getId(), EN_COURS);
            if (!autres.isEmpty()) {
                journaliser(TypeEvenement.TELEPHONE_PARTAGE, ens, CHEMIN, "Téléphone déjà enregistré pour l'enseignant "
                        + autres.get(0).getEnseignant().getMatricule());
                throw new MetierException("TELEPHONE_DEJA_UTILISE",
                        "Ce téléphone est déjà le téléphone de confiance d'un autre enseignant de "
                                + "l'établissement : chacun émarge avec le sien.");
            }
        }

        // Même clé, déjà présentée ou validée : rien à refaire.
        Optional<TelephoneConfiance> deja = telephones
                .findFirstByEnseignantIdAndEmpreinteCleAndStatutIn(ens.getId(), empreinte, EN_COURS);
        if (deja.isPresent()) return vue(deja.get());

        LocalDateTime maintenant = LocalDateTime.now();
        TelephoneConfiance actif = telephones
                .findFirstByEnseignantIdAndStatut(ens.getId(), StatutTelephone.ACTIF).orElse(null);
        MotifTelephone motif = actif == null ? MotifTelephone.PREMIER
                : appareil != null && appareil.equals(actif.getAppareilHache())
                ? MotifTelephone.CLE_RENOUVELEE : MotifTelephone.CHANGEMENT;

        // Une seule demande en attente : la plus récente remplace la précédente.
        telephones.findFirstByEnseignantIdAndStatut(ens.getId(), StatutTelephone.EN_ATTENTE).ifPresent(ancienne -> {
            ancienne.setStatut(StatutTelephone.REMPLACE);
            ancienne.setDecideLe(maintenant);
            ancienne.setDecidePar("Nouvelle demande");
            telephones.saveAndFlush(ancienne);
        });

        boolean revoque = r.chaineGoogle() && revocation.estRevoque(chaine);
        List<String> raisons = new ArrayList<>(r.raisons());
        if (revoque) raisons.add(0, "certificat révoqué par Google");
        boolean certifie = r.certifie() && !revoque;

        TelephoneConfiance t = telephones.save(TelephoneConfiance.builder()
                .enseignant(ens)
                .clePublique(Base64.getEncoder().encodeToString(r.cle().getEncoded()))
                .empreinteCle(empreinte)
                .appareilHache(appareil)
                .fabricant(tronquer(req.getFabricant(), 80))
                .modele(tronquer(req.getModele(), 80))
                .versionAndroid(tronquer(req.getVersionAndroid(), 20))
                .statut(StatutTelephone.EN_ATTENTE)
                .motif(motif)
                .biometrie(r.biometrie() && !revoque)
                .codeAppareil(r.code() && !revoque)
                .certifie(certifie)
                .niveauSecurite(r.niveau() == null ? null : r.niveau().name())
                .demarrageVerifie(r.demarrageVerifie())
                .appliOfficielle(r.appliOfficielle())
                .raisonNonCertifie(certifie ? null : tronquer(String.join(" ; ", raisons), 255))
                .demandeLe(maintenant)
                .etablissementId(etabId)
                .build());
        log.info("Téléphone de confiance demandé : enseignant {} ({}, certifié={}, vérification={})",
                ens.getId(), motif, certifie, t.getVerification());
        return vue(t);
    }

    // ─── Émargement ─────────────────────────────────────────────────────────────

    /**
     * Contrôle la signature du téléphone de confiance jointe à un émargement.
     *
     * <p>Établissement qui l'exige : sans signature valide du téléphone actif, l'émargement est
     * refusé, et le refus consigné. Sinon : une signature valide est retenue, une signature
     * absente ou fausse est ignorée.
     *
     * @return le téléphone qui a signé, ou null
     */
    @Transactional
    public Long verifierEmargement(Enseignant enseignant, Etablissement etab, Long seanceId, String qrToken,
                                   ZoneEmargement.Position position, PreuveTelephone preuve) {
        boolean exige = etab != null && etab.isTelephoneExige();
        TelephoneConfiance actif = telephones
                .findFirstByEnseignantIdAndStatut(enseignant.getId(), StatutTelephone.ACTIF).orElse(null);

        String echec;
        if (preuve == null || preuve.getCharge() == null || preuve.getSignature() == null) {
            echec = "sans signature du téléphone";
        } else if (actif == null) {
            echec = "aucun téléphone actif";
        } else if (!signatureValide(cle(actif), preuve)) {
            echec = "signée par une autre clé que celle du téléphone actif";
        } else if (!chargeEmargement(preuve.getCharge(), seanceId, qrToken, position)) {
            echec = "signature d'une autre demande";
        } else {
            actif.setDerniereUtilisation(LocalDateTime.now());
            return actif.getId();
        }

        if (!exige) return null;
        if (actif == null) {
            boolean enAttente = telephones
                    .findFirstByEnseignantIdAndStatut(enseignant.getId(), StatutTelephone.EN_ATTENTE).isPresent();
            if (enAttente) {
                throw new MetierException("TELEPHONE_EN_ATTENTE",
                        "Votre téléphone attend la validation de l'administration : montrez-lui le code "
                                + "affiché dans Profil, Téléphone de confiance.");
            }
            throw new MetierException("TELEPHONE_NON_ACTIVE",
                    "Votre établissement exige un téléphone de confiance : activez ce téléphone dans "
                            + "Profil, Téléphone de confiance.");
        }
        journaliser(TypeEvenement.TELEPHONE_NON_RECONNU, enseignant, "/api/emargements", "Émargement refusé : " + echec);
        throw new MetierException("TELEPHONE_NON_RECONNU",
                "Ce téléphone n'est pas votre téléphone de confiance (" + actif.getNomAppareil()
                        + "). Émargez avec celui-ci, ou faites valider ce téléphone par l'administration.");
    }

    // ─── Console de l'établissement ─────────────────────────────────────────────

    /** Une ligne de la console : un enseignant, son téléphone actif et sa demande en attente. */
    public record LigneEnseignant(Enseignant enseignant, TelephoneConfiance actif, TelephoneConfiance enAttente) {}

    /** Ce que la page Téléphones affiche, en trois requêtes. */
    public record Tableau(Etablissement etablissement, List<TelephoneConfiance> demandes,
                          List<LigneEnseignant> enseignants, long actifs, long completsAValider) {}

    @Transactional(readOnly = true)
    public Tableau tableau() {
        Etablissement etab = courant();
        List<TelephoneConfiance> enCours = telephones.listerParStatuts(EN_COURS);
        Map<Long, TelephoneConfiance> actifs = new HashMap<>();
        Map<Long, TelephoneConfiance> attentes = new HashMap<>();
        List<TelephoneConfiance> demandes = new ArrayList<>();
        for (TelephoneConfiance t : enCours) {
            if (t.getStatut() == StatutTelephone.ACTIF) {
                actifs.put(t.getEnseignant().getId(), t);
            } else {
                attentes.put(t.getEnseignant().getId(), t);
                demandes.add(t);
            }
        }
        List<LigneEnseignant> lignes = enseignants.findAll().stream()
                .filter(e -> e.getStatut() != StatutEnseignant.ARCHIVE && e.getStatut() != StatutEnseignant.REJECTED)
                .sorted(Comparator.comparing((Enseignant e) -> e.getNom().toLowerCase(Locale.ROOT))
                        .thenComparing(e -> e.getPrenom().toLowerCase(Locale.ROOT)))
                .map(e -> new LigneEnseignant(e, actifs.get(e.getId()), attentes.get(e.getId())))
                .toList();
        long complets = demandes.stream().filter(TelephoneConfianceService::validableEnLot).count();
        long equipes = lignes.stream().filter(l -> l.actif() != null).count();
        return new Tableau(etab, demandes, lignes, equipes, complets);
    }

    /** Valide une demande : le téléphone devient celui de l'enseignant, l'ancien est remplacé. */
    @Transactional
    public TelephoneConfiance valider(Long id, String auteur) {
        TelephoneConfiance t = demandeEnAttente(id);
        LocalDateTime maintenant = LocalDateTime.now();
        telephones.findFirstByEnseignantIdAndStatut(t.getEnseignant().getId(), StatutTelephone.ACTIF).ifPresent(a -> {
            a.setStatut(StatutTelephone.REMPLACE);
            a.setDecideLe(maintenant);
            a.setDecidePar(auteur);
            telephones.saveAndFlush(a);
        });
        t.setStatut(StatutTelephone.ACTIF);
        t.setDecideLe(maintenant);
        t.setDecidePar(auteur);
        return telephones.save(t);
    }

    /**
     * Valide d'un coup les premiers téléphones qui apportent toutes les garanties : clé certifiée
     * et empreinte exigée. Un changement de téléphone, ou une clé renouvelée, se valide un par un.
     */
    @Transactional
    public int validerCertifies(String auteur) {
        int n = 0;
        for (TelephoneConfiance t : telephones.listerParStatuts(List.of(StatutTelephone.EN_ATTENTE))) {
            if (validableEnLot(t)) {
                valider(t.getId(), auteur);
                n++;
            }
        }
        return n;
    }

    @Transactional
    public TelephoneConfiance refuser(Long id, String auteur) {
        TelephoneConfiance t = demandeEnAttente(id);
        t.setStatut(StatutTelephone.REFUSE);
        t.setDecideLe(LocalDateTime.now());
        t.setDecidePar(auteur);
        return telephones.save(t);
    }

    /** Retire un téléphone actif : perdu, changé, ou douteux. L'enseignant devra en activer un. */
    @Transactional
    public TelephoneConfiance retirer(Long id, String auteur) {
        TelephoneConfiance t = telephones.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Téléphone", "id", id));
        if (t.getStatut() != StatutTelephone.ACTIF) {
            throw new MetierException("ETAT_INVALIDE", "Ce téléphone n'est plus actif.");
        }
        t.setStatut(StatutTelephone.RETIRE);
        t.setDecideLe(LocalDateTime.now());
        t.setDecidePar(auteur);
        return telephones.save(t);
    }

    /**
     * Exige, ou non, le téléphone de confiance. L'exiger suppose une zone d'émargement : le
     * téléphone dit qui émarge, la zone dit qu'il est sur place.
     */
    @Transactional
    public void exiger(boolean exige, String auteur) {
        Etablissement e = courant();
        if (exige && !e.isZoneDefinie()) {
            throw new MetierException("ZONE_REQUISE",
                    "Définissez d'abord la zone d'émargement (page Écran d'émargement) : le téléphone "
                            + "prouve qui émarge, la zone prouve qu'il est sur place.");
        }
        e.setTelephoneExige(exige);
        e.setTelephoneExigeLe(LocalDateTime.now());
        e.setTelephoneExigePar(auteur);
        etablissements.save(e);
    }

    // ─── Outils ─────────────────────────────────────────────────────────────────

    static boolean validableEnLot(TelephoneConfiance t) {
        return t.getStatut() == StatutTelephone.EN_ATTENTE && t.isComplet() && t.getMotif() == MotifTelephone.PREMIER;
    }

    private TelephoneConfiance demandeEnAttente(Long id) {
        TelephoneConfiance t = telephones.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Téléphone", "id", id));
        if (t.getStatut() != StatutTelephone.EN_ATTENTE) {
            throw new MetierException("ETAT_INVALIDE", "Cette demande a déjà été traitée.");
        }
        return t;
    }

    private Enseignant fiche(Long userId) {
        return enseignants.findByUserId(userId).orElseThrow(() -> new MetierException("COMPTE_ENSEIGNANT",
                "Seul un compte enseignant rattaché à cet établissement a un téléphone de confiance."));
    }

    private Etablissement etablissementDe(Enseignant ens) {
        return ens.getEtablissementId() == null ? null
                : etablissements.findById(ens.getEtablissementId()).orElse(null);
    }

    private Etablissement courant() {
        Etablissement e = etablissementCourant.courant();
        if (e == null) throw new MetierException("INDISPONIBLE", "Aucun établissement rattaché à ce compte.");
        return e;
    }

    TelephoneResponse vue(TelephoneConfiance t) {
        return new TelephoneResponse(t.getId(), t.getStatut().name(), t.getStatut().getLibelle(), t.getCode(),
                t.getNomAppareil(), t.isBiometrie(), t.isCodeAppareil(), t.isCertifie(), t.getDemandeLe(),
                t.getDecideLe());
    }

    private static PublicKey cle(TelephoneConfiance t) {
        try {
            byte[] der = Base64.getDecoder().decode(t.getClePublique());
            return KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
        } catch (Exception e) {
            return null;
        }
    }

    static boolean signatureValide(PublicKey cle, PreuveTelephone preuve) {
        if (cle == null || preuve == null || preuve.getCharge() == null || preuve.getSignature() == null) return false;
        try {
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initVerify(cle);
            s.update(preuve.getCharge().getBytes(StandardCharsets.UTF_8));
            return s.verify(Base64.getDecoder().decode(preuve.getSignature().trim()));
        } catch (Exception e) {
            return false;
        }
    }

    private boolean chargeActivation(String charge, String defi) {
        JsonNode n = lire(charge);
        return n != null
                && n.path("v").asInt(0) == 1
                && USAGE_ACTIVATION.equals(n.path("usage").asString(""))
                && defi.equals(n.path("defi").asString(""));
    }

    /** La charge signée décrit exactement cette demande : séance, QR et position. */
    private boolean chargeEmargement(String charge, Long seanceId, String qrToken, ZoneEmargement.Position position) {
        JsonNode n = lire(charge);
        if (n == null
                || n.path("v").asInt(0) != 1
                || !USAGE_EMARGEMENT.equals(n.path("usage").asString(""))
                || n.path("seanceId").asLong(-1) != seanceId
                || qrToken == null
                || !sha256Hex(qrToken.getBytes(StandardCharsets.UTF_8)).equals(n.path("qr").asString(""))) {
            return false;
        }
        ZoneEmargement.Position p = position == null ? new ZoneEmargement.Position(null, null, null, null) : position;
        return Objects.equals(nombre(n, "latitude"), p.latitude())
                && Objects.equals(nombre(n, "longitude"), p.longitude())
                && Objects.equals(nombre(n, "precisionMetres"), p.precisionMetres())
                && Objects.equals(booleen(n, "positionSimulee"), p.simulee());
    }

    private JsonNode lire(String charge) {
        if (charge == null || charge.length() > 2048) return null;
        try {
            JsonNode n = json.readTree(charge);
            return n != null && n.isObject() ? n : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static Double nombre(JsonNode n, String champ) {
        JsonNode v = n.path(champ);
        return v.isMissingNode() || v.isNull() || !v.isNumber() ? null : v.asDouble();
    }

    private static Boolean booleen(JsonNode n, String champ) {
        JsonNode v = n.path(champ);
        return v.isMissingNode() || v.isNull() || !v.isBoolean() ? null : v.asBoolean();
    }

    private static List<byte[]> decoder(List<String> chaine) throws AttestationAndroid.AttestationInvalideException {
        List<byte[]> der = new ArrayList<>();
        try {
            for (String c : chaine) der.add(Base64.getMimeDecoder().decode(c));
        } catch (IllegalArgumentException e) {
            throw new AttestationAndroid.AttestationInvalideException("certificat mal encodé");
        }
        return der;
    }

    private static String normaliserEmpreinte(String e) {
        if (e == null) return null;
        String v = e.trim().toLowerCase(Locale.ROOT);
        return v.matches("[0-9a-f]{64}") ? v : null;
    }

    private static String hacherAppareil(String androidId) {
        if (androidId == null || androidId.isBlank()) return null;
        return sha256Hex(("sigep-appareil:" + androidId.trim()).getBytes(StandardCharsets.UTF_8));
    }

    static String sha256Hex(byte[] donnees) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(donnees));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 indisponible", e);
        }
    }

    private static String tronquer(String v, int max) {
        if (v == null) return null;
        String s = v.trim();
        if (s.isEmpty()) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }

    private void journaliser(TypeEvenement type, Enseignant enseignant, String chemin, String details) {
        journal.enregistrer(type, SeveriteEvenement.ALERTE, null,
                enseignant == null ? null : enseignant.getMatricule(),
                chemin, details,
                enseignant == null ? null : enseignant.getEtablissementId());
    }
}
