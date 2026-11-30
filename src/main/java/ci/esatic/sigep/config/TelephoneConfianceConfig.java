package ci.esatic.sigep.config;

import ci.esatic.sigep.service.telephone.AttestationAndroid;
import ci.esatic.sigep.service.telephone.RacinesGoogle;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

/**
 * Téléphone de confiance : racines de Google embarquées, identifiant et certificat de signature
 * de l'application officielle.
 *
 * <p>{@code app.telephone.certificats-appli} : SHA-256 des certificats qui signent l'APK, séparés
 * par des virgules. Une application signée autrement n'est pas reconnue comme officielle.
 */
@Configuration
public class TelephoneConfianceConfig {

    @Bean
    public AttestationAndroid attestationAndroid(
            @Value("${app.telephone.paquet:ci.esatic.sigep}") String paquet,
            @Value("${app.telephone.certificats-appli:}") List<String> certificats) {
        return new AttestationAndroid(RacinesGoogle.charger(), paquet, certificats);
    }
}
