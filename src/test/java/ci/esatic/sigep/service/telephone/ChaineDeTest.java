package ci.esatic.sigep.service.telephone;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.ECGenParameterSpec;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HexFormat;
import java.util.List;

/**
 * Fabrique, pour les tests, une chaîne d'attestation au format d'Android : une racine, un
 * intermédiaire, et le certificat de la clé, qui porte la description de clé.
 *
 * <p>Les certificats sont écrits octet par octet (DER), sans bibliothèque : la description de
 * clé est exactement celle que lit {@link AttestationAndroid}, champ par champ.
 */
public final class ChaineDeTest {

    public static final String PAQUET = "ci.esatic.sigep";
    public static final byte[] SIGNATURE_APPLI = sha256("certificat de l'APK officiel".getBytes(StandardCharsets.UTF_8));

    /** Ce que la puce affirme dans la description de clé. Par défaut : tout est en ordre. */
    public static final class Options {
        public int niveau = 1;                 // 0 logiciel, 1 TEE, 2 StrongBox
        public Long typeAuth = 2L;             // 2 : biométrie seule
        public boolean sansAuth = false;
        public Long delai = null;              // délai d'authentification, en secondes
        public boolean verrouille = true;
        public int etatDemarrage = 0;          // 0 : vérifié
        public String paquet = PAQUET;
        public byte[] signatureAppli = SIGNATURE_APPLI;
        public boolean description = true;     // false : pas d'attestation du tout
        public boolean rsa = false;            // clé RSA au lieu d'EC P-256
    }

    public final KeyPair racine;
    public final KeyPair feuille;
    public final List<X509Certificate> chaine;

    private ChaineDeTest(KeyPair racine, KeyPair feuille, List<X509Certificate> chaine) {
        this.racine = racine;
        this.feuille = feuille;
        this.chaine = chaine;
    }

    public static ChaineDeTest creer() {
        return creer(new Options());
    }

    public static ChaineDeTest creer(Options o) {
        try {
            KeyPair racine = ec();
            KeyPair intermediaire = ec();
            KeyPair feuille = o.rsa ? rsa() : ec();
            X509Certificate cRacine = certificat(racine.getPublic(), "Racine de test", "Racine de test",
                    racine.getPrivate(), null);
            X509Certificate cInter = certificat(intermediaire.getPublic(), "Intermediaire de test",
                    "Racine de test", racine.getPrivate(), null);
            X509Certificate cFeuille = certificat(feuille.getPublic(), "Android Keystore Key",
                    "Intermediaire de test", intermediaire.getPrivate(), o.description ? description(o) : null);
            return new ChaineDeTest(racine, feuille, List.of(cFeuille, cInter, cRacine));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** La chaîne telle que l'application l'envoie : DER en base64. */
    public List<String> base64() {
        List<String> l = new ArrayList<>();
        for (X509Certificate c : chaine) {
            try {
                l.add(Base64.getEncoder().encodeToString(c.getEncoded()));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }
        return l;
    }

    /** Signature ECDSA (DER, base64) d'un texte, avec la clé de la feuille, comme le fait la puce. */
    public String signer(String texte) {
        return signer(feuille.getPrivate(), texte);
    }

    public static String signer(PrivateKey cle, String texte) {
        try {
            Signature s = Signature.getInstance("SHA256withECDSA");
            s.initSign(cle);
            s.update(texte.getBytes(StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(s.sign());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public String empreinte() {
        return HexFormat.of().formatHex(sha256(feuille.getPublic().getEncoded()));
    }

    public static KeyPair ec() throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("EC");
        g.initialize(new ECGenParameterSpec("secp256r1"));
        return g.generateKeyPair();
    }

    private static KeyPair rsa() throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        return g.generateKeyPair();
    }

    // ─── Description de clé (KeyDescription) ───────────────────────────────────

    static byte[] description(Options o) {
        List<byte[]> puce = new ArrayList<>();
        puce.add(explicite(1, ensemble(entier(2))));          // usage : signer
        puce.add(explicite(2, entier(3)));                     // algorithme : EC
        puce.add(explicite(10, entier(1)));                    // courbe : P-256
        if (o.sansAuth) puce.add(explicite(503, nul()));
        if (o.typeAuth != null) puce.add(explicite(504, entier(o.typeAuth)));
        if (o.delai != null) puce.add(explicite(505, entier(o.delai)));
        puce.add(explicite(704, sequence(octets(new byte[32]), booleen(o.verrouille),
                enumere(o.etatDemarrage), octets(new byte[32]))));

        byte[] application = sequence(
                ensemble(sequence(octets(o.paquet.getBytes(StandardCharsets.UTF_8)), entier(1))),
                ensemble(octets(o.signatureAppli)));
        List<byte[]> systeme = new ArrayList<>();
        systeme.add(explicite(701, entier(1_700_000_000_000L)));
        systeme.add(explicite(709, octets(application)));

        return sequence(
                entier(200), enumere(o.niveau), entier(200), enumere(o.niveau),
                octets("defi".getBytes(StandardCharsets.UTF_8)), octets(new byte[0]),
                sequence(systeme.toArray(new byte[0][])), sequence(puce.toArray(new byte[0][])));
    }

    // ─── Certificat X.509 ───────────────────────────────────────────────────────

    static X509Certificate certificat(PublicKey cle, String sujet, String emetteur, PrivateKey cleEmetteur,
                                      byte[] descriptionCle) throws Exception {
        byte[] algorithme = sequence(oid("1.2.840.10045.4.3.2")); // ecdsa-with-SHA256
        ZonedDateTime maintenant = ZonedDateTime.now(ZoneOffset.UTC);
        List<byte[]> tbs = new ArrayList<>();
        tbs.add(explicite(0, entier(2)));
        tbs.add(entier(new BigInteger(62, new SecureRandom())));
        tbs.add(algorithme);
        tbs.add(nom(emetteur));
        tbs.add(sequence(temps(maintenant.minusDays(1)), temps(maintenant.plusYears(5))));
        tbs.add(nom(sujet));
        tbs.add(cle.getEncoded());
        if (descriptionCle != null) {
            tbs.add(explicite(3, sequence(sequence(oid(AttestationAndroid.OID_DESCRIPTION_CLE),
                    octets(descriptionCle)))));
        }
        byte[] corps = sequence(tbs.toArray(new byte[0][]));
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(cleEmetteur);
        s.update(corps);
        byte[] der = sequence(corps, algorithme, chaineBits(s.sign()));
        return (X509Certificate) CertificateFactory.getInstance("X.509")
                .generateCertificate(new ByteArrayInputStream(der));
    }

    // ─── Encodage DER ───────────────────────────────────────────────────────────

    static byte[] tlv(int etiquette, byte[] contenu) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(etiquette);
        longueur(o, contenu.length);
        o.writeBytes(contenu);
        return o.toByteArray();
    }

    private static void longueur(ByteArrayOutputStream o, int n) {
        if (n < 0x80) {
            o.write(n);
        } else if (n < 0x100) {
            o.write(0x81);
            o.write(n);
        } else {
            o.write(0x82);
            o.write(n >> 8);
            o.write(n & 0xff);
        }
    }

    static byte[] concat(byte[]... parties) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        for (byte[] p : parties) o.writeBytes(p);
        return o.toByteArray();
    }

    static byte[] sequence(byte[]... e) { return tlv(0x30, concat(e)); }
    static byte[] ensemble(byte[]... e) { return tlv(0x31, concat(e)); }
    static byte[] entier(long v) { return entier(BigInteger.valueOf(v)); }
    static byte[] entier(BigInteger v) { return tlv(0x02, v.toByteArray()); }
    static byte[] enumere(int v) { return tlv(0x0a, BigInteger.valueOf(v).toByteArray()); }
    static byte[] octets(byte[] b) { return tlv(0x04, b); }
    static byte[] booleen(boolean b) { return tlv(0x01, new byte[]{(byte) (b ? 0xff : 0)}); }
    static byte[] nul() { return tlv(0x05, new byte[0]); }
    static byte[] chaineBits(byte[] b) { return tlv(0x03, concat(new byte[]{0}, b)); }

    /** Étiquette explicite [n] de classe contexte, numéro long au-delà de 30. */
    static byte[] explicite(int numero, byte[] contenu) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        if (numero < 31) {
            o.write(0xa0 | numero);
        } else {
            o.write(0xbf);
            List<Integer> chiffres = new ArrayList<>();
            int n = numero;
            do {
                chiffres.add(0, n & 0x7f);
                n >>= 7;
            } while (n > 0);
            for (int i = 0; i < chiffres.size(); i++) {
                o.write(chiffres.get(i) | (i < chiffres.size() - 1 ? 0x80 : 0));
            }
        }
        longueur(o, contenu.length);
        o.writeBytes(contenu);
        return o.toByteArray();
    }

    static byte[] oid(String pointe) {
        String[] p = pointe.split("\\.");
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(Integer.parseInt(p[0]) * 40 + Integer.parseInt(p[1]));
        for (int i = 2; i < p.length; i++) {
            long v = Long.parseLong(p[i]);
            List<Integer> chiffres = new ArrayList<>();
            do {
                chiffres.add(0, (int) (v & 0x7f));
                v >>= 7;
            } while (v > 0);
            for (int j = 0; j < chiffres.size(); j++) {
                o.write(chiffres.get(j) | (j < chiffres.size() - 1 ? 0x80 : 0));
            }
        }
        return tlv(0x06, o.toByteArray());
    }

    private static byte[] nom(String cn) {
        return sequence(ensemble(sequence(oid("2.5.4.3"), tlv(0x0c, cn.getBytes(StandardCharsets.UTF_8)))));
    }

    private static byte[] temps(ZonedDateTime t) {
        return tlv(0x17, t.format(DateTimeFormatter.ofPattern("yyMMddHHmmss'Z'")).getBytes(StandardCharsets.US_ASCII));
    }

    static byte[] sha256(byte[] b) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(b);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
