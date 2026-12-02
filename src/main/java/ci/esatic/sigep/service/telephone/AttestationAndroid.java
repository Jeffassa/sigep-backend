package ci.esatic.sigep.service.telephone;

import java.io.ByteArrayInputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.interfaces.ECPublicKey;
import java.util.*;

/**
 * Vérifie le certificat d'attestation d'une clé créée par un téléphone Android.
 *
 * <p>Quand une application crée une clé dans la puce de sécurité, Android peut fournir une
 * chaîne de certificats qui remonte jusqu'à Google. Le premier certificat porte la clé publique
 * et une description signée par la puce elle-même : où vit la clé, ce qui est exigé pour s'en
 * servir, dans quel état est le système, et quelle application l'a créée. Rien de cela ne
 * dépend de ce que l'application affirme.
 *
 * <p>Ce qu'on en retient :
 * <ul>
 *   <li>la chaîne remonte à une racine de Google ;</li>
 *   <li>la clé vit dans la puce (TEE ou StrongBox), pas dans le système ;</li>
 *   <li>la puce exige l'empreinte (ou le visage) à chaque usage, sans repli sur le code PIN ;</li>
 *   <li>à défaut, elle exige le code de verrouillage du téléphone à chaque usage ;</li>
 *   <li>le téléphone a démarré sur son système d'origine, chargeur verrouillé ;</li>
 *   <li>la clé a été créée par l'application SIGEP, signée avec le certificat attendu.</li>
 * </ul>
 *
 * <p>Format de la description : « Key and ID attestation », documentation Android (schéma
 * {@code KeyDescription}, extension {@value #OID_DESCRIPTION_CLE}).
 */
public final class AttestationAndroid {

    static final String OID_DESCRIPTION_CLE = "1.3.6.1.4.1.11129.2.1.17";

    private static final int TAG_SANS_AUTHENTIFICATION = 503;
    private static final int TAG_TYPE_AUTHENTIFICATION = 504;
    private static final int TAG_DELAI_AUTHENTIFICATION = 505;
    private static final int TAG_RACINE_DE_CONFIANCE = 704;
    private static final int TAG_APPLICATION = 709;

    /** Bits de {@code HardwareAuthenticatorType}. */
    private static final long AUTH_CODE = 1;
    private static final long AUTH_BIOMETRIE = 2;

    /**
     * Délai maximal pour compter le code du téléphone comme exigé « à chaque émargement ». Sur
     * Android 10, une clé protégée par le code s'ouvre quelques secondes après sa saisie : la
     * signature suit immédiatement.
     */
    private static final long DELAI_CODE_MAX_SECONDES = 30;

    /** Démarrage vérifié : l'état « Verified » de {@code VerifiedBootState}. */
    private static final int DEMARRAGE_VERIFIE = 0;

    private static final BigInteger ORDRE_P256 = new BigInteger(
            "FFFFFFFF00000000FFFFFFFFFFFFFFFFBCE6FAADA7179E84F3B9CAC2FC632551", 16);

    private static final int CERTIFICATS_MAX = 10;
    private static final int TAILLE_CERTIFICAT_MAX = 16_384;

    /** Où vit la clé, selon la puce. */
    public enum Niveau { LOGICIEL, TEE, STRONGBOX }

    /**
     * Ce que l'attestation établit.
     *
     * @param biometrie empreinte (ou visage de classe forte) exigée à chaque usage, sans repli sur le code
     * @param code      à défaut, code de verrouillage du téléphone exigé à chaque usage
     * @param raisons   ce qui manque pour que le téléphone soit certifié, en clair, pour la console
     */
    public record Resultat(PublicKey cle, boolean chaineGoogle, Niveau niveau, boolean biometrie, boolean code,
                           boolean demarrageVerifie, boolean appliOfficielle, List<String> raisons) {

        /** Clé dans une vraie puce, système d'origine verrouillé, application officielle. */
        public boolean certifie() {
            return chaineGoogle && niveau != null && niveau != Niveau.LOGICIEL
                    && demarrageVerifie && appliOfficielle;
        }
    }

    /** La chaîne ne contient pas de clé utilisable : la demande est rejetée. */
    public static final class AttestationInvalideException extends Exception {
        public AttestationInvalideException(String message) {
            super(message);
        }
    }

    private final List<PublicKey> racines;
    private final String paquetAttendu;
    private final Set<String> signaturesAttendues;

    /**
     * @param racines             clés publiques des racines de Google
     * @param paquetAttendu       identifiant de l'application ({@code ci.esatic.sigep})
     * @param signaturesAttendues SHA-256 des certificats qui signent l'application officielle
     */
    public AttestationAndroid(List<PublicKey> racines, String paquetAttendu, Collection<String> signaturesAttendues) {
        this.racines = List.copyOf(racines);
        this.paquetAttendu = paquetAttendu == null ? "" : paquetAttendu.trim();
        Set<String> s = new HashSet<>();
        if (signaturesAttendues != null) {
            for (String v : signaturesAttendues) {
                if (v == null) continue;
                String propre = v.replace(":", "").trim().toLowerCase(Locale.ROOT);
                if (!propre.isEmpty()) s.add(propre);
            }
        }
        this.signaturesAttendues = Set.copyOf(s);
    }

    /** Lit la chaîne envoyée par le téléphone (certificats DER, du premier à la racine). */
    public static List<X509Certificate> lireChaine(List<byte[]> der) throws AttestationInvalideException {
        if (der == null || der.isEmpty() || der.size() > CERTIFICATS_MAX) {
            throw new AttestationInvalideException("chaîne de certificats absente ou trop longue");
        }
        try {
            CertificateFactory fabrique = CertificateFactory.getInstance("X.509");
            List<X509Certificate> chaine = new ArrayList<>();
            for (byte[] b : der) {
                if (b == null || b.length == 0 || b.length > TAILLE_CERTIFICAT_MAX) {
                    throw new AttestationInvalideException("certificat vide ou trop grand");
                }
                chaine.add((X509Certificate) fabrique.generateCertificate(new ByteArrayInputStream(b)));
            }
            return chaine;
        } catch (AttestationInvalideException e) {
            throw e;
        } catch (Exception e) {
            throw new AttestationInvalideException("certificat illisible");
        }
    }

    public Resultat analyser(List<X509Certificate> chaine) throws AttestationInvalideException {
        if (chaine == null || chaine.isEmpty()) throw new AttestationInvalideException("chaîne vide");
        X509Certificate feuille = chaine.get(0);
        PublicKey cle = feuille.getPublicKey();
        if (!(cle instanceof ECPublicKey ec) || !estP256(ec)) {
            throw new AttestationInvalideException("la clé n'est pas une clé EC P-256");
        }

        List<String> raisons = new ArrayList<>();
        byte[] extension = feuille.getExtensionValue(OID_DESCRIPTION_CLE);
        if (extension == null) {
            raisons.add("aucune attestation fournie par le téléphone");
            return new Resultat(cle, false, null, false, false, false, false, raisons);
        }
        // Une description que Google n'a pas garantie peut dire n'importe quoi : on n'en lit rien.
        if (!chaineSigneeParGoogle(chaine)) {
            raisons.add("certificat non émis par Google");
            return new Resultat(cle, false, null, false, false, false, false, raisons);
        }

        Description d;
        try {
            d = Description.lire(extension);
        } catch (RuntimeException e) {
            raisons.add("attestation illisible");
            return new Resultat(cle, true, null, false, false, false, false, raisons);
        }

        Niveau niveau = switch (d.niveau) {
            case 1 -> Niveau.TEE;
            case 2 -> Niveau.STRONGBOX;
            default -> Niveau.LOGICIEL;
        };
        if (niveau == Niveau.LOGICIEL) raisons.add("clé gardée par le système, hors de la puce de sécurité");

        // Seules les règles appliquées par la puce comptent : celles du système ne prouvent rien.
        Map<Integer, LecteurDer.Element> puce = d.materiel;
        boolean biometrie = niveau != Niveau.LOGICIEL && biometrieAChaqueUsage(puce);
        boolean code = niveau != Niveau.LOGICIEL && !biometrie && codeAChaqueUsage(puce);
        boolean demarrage = niveau != Niveau.LOGICIEL && demarrageVerifie(puce);
        if (!demarrage) raisons.add("système modifié ou chargeur de démarrage déverrouillé");

        boolean appli = applicationOfficielle(d.logiciel.getOrDefault(TAG_APPLICATION, puce.get(TAG_APPLICATION)));
        if (!appli) raisons.add("application autre que SIGEP officielle");

        return new Resultat(cle, true, niveau, biometrie, code, demarrage, appli, raisons);
    }

    private boolean chaineSigneeParGoogle(List<X509Certificate> chaine) {
        for (int i = 0; i < chaine.size() - 1; i++) {
            try {
                chaine.get(i).verify(chaine.get(i + 1).getPublicKey());
            } catch (Exception e) {
                return false;
            }
        }
        X509Certificate sommet = chaine.get(chaine.size() - 1);
        for (PublicKey racine : racines) {
            try {
                sommet.verify(racine);
                return true;
            } catch (Exception ignoree) {
                // Essayer la racine suivante.
            }
        }
        return false;
    }

    /** Empreinte ou visage exigé à chaque usage, sans délai et sans repli sur le code. */
    private static boolean biometrieAChaqueUsage(Map<Integer, LecteurDer.Element> puce) {
        if (puce.containsKey(TAG_SANS_AUTHENTIFICATION)) return false;
        LecteurDer.Element type = puce.get(TAG_TYPE_AUTHENTIFICATION);
        if (type == null) return false;
        long bits = type.entier().longValue();
        if ((bits & AUTH_BIOMETRIE) == 0 || (bits & AUTH_CODE) != 0) return false;
        LecteurDer.Element delai = puce.get(TAG_DELAI_AUTHENTIFICATION);
        return delai == null || delai.entier().signum() == 0;
    }

    /**
     * Code de verrouillage du téléphone (code, schéma ou mot de passe) exigé à chaque usage, ou
     * dans les secondes qui suivent sa saisie : la protection des téléphones sans lecteur
     * d'empreinte, que la console distingue de l'empreinte.
     */
    private static boolean codeAChaqueUsage(Map<Integer, LecteurDer.Element> puce) {
        if (puce.containsKey(TAG_SANS_AUTHENTIFICATION)) return false;
        LecteurDer.Element type = puce.get(TAG_TYPE_AUTHENTIFICATION);
        if (type == null || (type.entier().longValue() & AUTH_CODE) == 0) return false;
        LecteurDer.Element delai = puce.get(TAG_DELAI_AUTHENTIFICATION);
        return delai == null || delai.entier().longValue() <= DELAI_CODE_MAX_SECONDES;
    }

    private static boolean demarrageVerifie(Map<Integer, LecteurDer.Element> puce) {
        LecteurDer.Element racine = puce.get(TAG_RACINE_DE_CONFIANCE);
        if (racine == null) return false;
        List<LecteurDer.Element> champs = racine.enfants();
        if (champs.size() < 3) return false;
        boolean verrouille = champs.get(1).booleen();
        int etat = champs.get(2).entier().intValue();
        return verrouille && etat == DEMARRAGE_VERIFIE;
    }

    private boolean applicationOfficielle(LecteurDer.Element application) {
        if (application == null || paquetAttendu.isEmpty() || signaturesAttendues.isEmpty()) return false;
        try {
            LecteurDer.Element id = new LecteurDer(application.octets()).lire();
            List<LecteurDer.Element> parties = id.enfants();
            if (parties.size() < 2) return false;
            boolean paquet = false;
            for (LecteurDer.Element info : parties.get(0).enfants()) {
                List<LecteurDer.Element> champs = info.enfants();
                if (!champs.isEmpty()
                        && paquetAttendu.equals(new String(champs.get(0).octets(), StandardCharsets.UTF_8))) {
                    paquet = true;
                }
            }
            if (!paquet) return false;
            for (LecteurDer.Element signature : parties.get(1).enfants()) {
                if (signaturesAttendues.contains(HexFormat.of().formatHex(signature.octets()))) return true;
            }
            return false;
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static boolean estP256(ECPublicKey cle) {
        var p = cle.getParams();
        return p.getCurve().getField().getFieldSize() == 256 && ORDRE_P256.equals(p.getOrder());
    }

    /** La description de clé, réduite à ce qu'on lit. */
    private record Description(int niveau, Map<Integer, LecteurDer.Element> logiciel,
                               Map<Integer, LecteurDer.Element> materiel) {

        static Description lire(byte[] extension) {
            // L'extension est une chaîne d'octets qui enveloppe la séquence KeyDescription.
            LecteurDer.Element enveloppe = new LecteurDer(extension).lire();
            LecteurDer.Element sequence = new LecteurDer(enveloppe.octets()).lire();
            if (!sequence.universel(LecteurDer.SEQUENCE)) throw new IllegalArgumentException("séquence attendue");
            List<LecteurDer.Element> champs = sequence.enfants();
            if (champs.size() < 8) throw new IllegalArgumentException("description incomplète");
            int niveau = champs.get(1).entier().intValue();
            return new Description(niveau, autorisations(champs.get(6)), autorisations(champs.get(7)));
        }

        /** {@code AuthorizationList} : chaque règle porte une étiquette explicite [n]. */
        private static Map<Integer, LecteurDer.Element> autorisations(LecteurDer.Element liste) {
            if (!liste.universel(LecteurDer.SEQUENCE)) throw new IllegalArgumentException("liste attendue");
            Map<Integer, LecteurDer.Element> regles = new HashMap<>();
            for (LecteurDer.Element e : liste.enfants()) {
                if (e.classe() == LecteurDer.CLASSE_CONTEXTE && e.construit()) {
                    regles.put(e.numero(), e.explicite());
                }
            }
            return regles;
        }
    }
}
