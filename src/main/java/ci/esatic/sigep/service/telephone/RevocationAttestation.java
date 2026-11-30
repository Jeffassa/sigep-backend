package ci.esatic.sigep.service.telephone;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Liste des certificats d'attestation révoqués, publiée par Google.
 *
 * <p>Une puce dont la clé d'attestation a fuité peut faire passer n'importe quelle clé pour
 * authentique : Google publie les numéros de série concernés. La liste est relue au plus une
 * fois par jour. Si elle est injoignable, on garde la dernière connue : son absence ne bloque
 * aucune activation, l'administration valide de toute façon chaque téléphone.
 */
@Component
@Slf4j
public class RevocationAttestation {

    private static final Duration FRAICHEUR = Duration.ofHours(24);
    private static final Duration NOUVEL_ESSAI = Duration.ofHours(1);

    private final String url;
    private final boolean active;

    private volatile Set<String> revoques = Set.of();
    private volatile Instant prochaineLecture = Instant.EPOCH;
    private RestClient client;

    public RevocationAttestation(
            @Value("${app.telephone.revocation-url:https://android.googleapis.com/attestation/status}") String url,
            @Value("${app.telephone.revocation-active:true}") boolean active) {
        this.url = url;
        this.active = active;
    }

    /** Un des certificats de la chaîne figure-t-il dans la liste de Google ? */
    public boolean estRevoque(List<X509Certificate> chaine) {
        if (!active) return false;
        rafraichirSiBesoin();
        Set<String> liste = revoques;
        for (X509Certificate c : chaine) {
            if (liste.contains(c.getSerialNumber().toString(16).toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }

    private synchronized void rafraichirSiBesoin() {
        if (Instant.now().isBefore(prochaineLecture)) return;
        try {
            Map<?, ?> corps = client().get().uri(url).retrieve().body(Map.class);
            Object entrees = corps == null ? null : corps.get("entries");
            if (!(entrees instanceof Map<?, ?> m)) throw new IllegalStateException("réponse inattendue");
            Set<String> lus = new HashSet<>();
            for (Map.Entry<?, ?> e : m.entrySet()) {
                lus.add(String.valueOf(e.getKey()).toLowerCase(Locale.ROOT));
            }
            revoques = Set.copyOf(lus);
            prochaineLecture = Instant.now().plus(FRAICHEUR);
            log.info("Attestation Android : {} certificat(s) révoqué(s) dans la liste de Google", lus.size());
        } catch (Exception e) {
            prochaineLecture = Instant.now().plus(NOUVEL_ESSAI);
            log.warn("Attestation Android : liste de révocation injoignable ({}), dernière liste gardée",
                    e.getMessage());
        }
    }

    private RestClient client() {
        if (client == null) {
            var http = java.net.http.HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
            var fabrique = new JdkClientHttpRequestFactory(http);
            fabrique.setReadTimeout(Duration.ofSeconds(8));
            client = RestClient.builder().requestFactory(fabrique).build();
        }
        return client;
    }
}
