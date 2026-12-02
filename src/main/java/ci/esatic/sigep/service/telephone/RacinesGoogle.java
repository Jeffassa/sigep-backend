package ci.esatic.sigep.service.telephone;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Racines de l'attestation de clé Android, embarquées avec l'application. */
public final class RacinesGoogle {

    static final String RESSOURCE = "attestation/racines-google.pem";

    private static final Pattern BLOC = Pattern.compile(
            "-----BEGIN CERTIFICATE-----(.*?)-----END CERTIFICATE-----", Pattern.DOTALL);

    private RacinesGoogle() {}

    /** Les clés publiques des racines ; lève une erreur si la ressource manque. */
    public static List<PublicKey> charger() {
        try (InputStream in = RacinesGoogle.class.getClassLoader().getResourceAsStream(RESSOURCE)) {
            if (in == null) throw new IllegalStateException("Ressource absente : " + RESSOURCE);
            return lire(new String(in.readAllBytes(), StandardCharsets.US_ASCII));
        } catch (IOException e) {
            throw new IllegalStateException("Racines d'attestation illisibles", e);
        }
    }

    static List<PublicKey> lire(String pem) {
        List<PublicKey> cles = new ArrayList<>();
        try {
            CertificateFactory fabrique = CertificateFactory.getInstance("X.509");
            Matcher m = BLOC.matcher(pem);
            while (m.find()) {
                byte[] der = Base64.getMimeDecoder().decode(m.group(1));
                X509Certificate c = (X509Certificate) fabrique.generateCertificate(new ByteArrayInputStream(der));
                cles.add(c.getPublicKey());
            }
        } catch (Exception e) {
            throw new IllegalStateException("Racines d'attestation illisibles", e);
        }
        if (cles.isEmpty()) throw new IllegalStateException("Aucune racine d'attestation");
        return cles;
    }
}
