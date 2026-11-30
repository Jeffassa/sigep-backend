package ci.esatic.sigep.service.telephone;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.util.Base64;

/**
 * Défi d'activation d'un téléphone : une valeur fraîche que le téléphone signe avec sa nouvelle
 * clé, pour prouver qu'il la détient au moment de la demande.
 *
 * <p>Sans état : le défi porte le compte, l'établissement et son échéance, scellés par un HMAC.
 * La clé du HMAC est dérivée du secret des jetons, pour un usage distinct.
 */
@Component
public class DefiTelephone {

    static final long VALIDITE_SECONDES = 600;

    private static final Base64.Encoder B64 = Base64.getUrlEncoder().withoutPadding();
    private static final Base64.Decoder B64D = Base64.getUrlDecoder();

    private final byte[] cle;
    private final SecureRandom alea = new SecureRandom();
    private final Clock horloge;

    @org.springframework.beans.factory.annotation.Autowired
    public DefiTelephone(@Value("${app.jwt.secret}") String secret) {
        this(secret, Clock.systemUTC());
    }

    DefiTelephone(String secret, Clock horloge) {
        this.cle = hmac(secret.getBytes(StandardCharsets.UTF_8),
                "sigep:defi-telephone:v1".getBytes(StandardCharsets.UTF_8));
        this.horloge = horloge;
    }

    public String emettre(Long userId, Long etablissementId) {
        byte[] hasard = new byte[16];
        alea.nextBytes(hasard);
        ByteBuffer b = ByteBuffer.allocate(40);
        b.putLong(userId);
        b.putLong(etablissementId == null ? 0L : etablissementId);
        b.putLong(horloge.instant().getEpochSecond() + VALIDITE_SECONDES);
        b.put(hasard);
        byte[] corps = b.array();
        return B64.encodeToString(corps) + "." + B64.encodeToString(hmac(cle, corps));
    }

    /** Défi intact, non échu, émis pour ce compte dans cet établissement. */
    public boolean verifier(String defi, Long userId, Long etablissementId) {
        if (defi == null || defi.length() > 200) return false;
        int point = defi.indexOf('.');
        if (point <= 0) return false;
        try {
            byte[] corps = B64D.decode(defi.substring(0, point));
            byte[] sceau = B64D.decode(defi.substring(point + 1));
            if (corps.length != 40 || !MessageDigest.isEqual(sceau, hmac(cle, corps))) return false;
            ByteBuffer b = ByteBuffer.wrap(corps);
            long compte = b.getLong();
            long etab = b.getLong();
            long echeance = b.getLong();
            return compte == userId
                    && etab == (etablissementId == null ? 0L : etablissementId)
                    && horloge.instant().getEpochSecond() <= echeance;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static byte[] hmac(byte[] cle, byte[] donnees) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(cle, "HmacSHA256"));
            return mac.doFinal(donnees);
        } catch (Exception e) {
            throw new IllegalStateException("HMAC indisponible", e);
        }
    }
}
