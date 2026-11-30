package ci.esatic.sigep.service.telephone;

import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class DefiTelephoneTest {

    private static final String SECRET = "secret-de-test-pour-les-defis";

    @Test
    void unDefiFrais_estAccepte_pourSonCompteEtSonEtablissement() {
        DefiTelephone d = new DefiTelephone(SECRET);
        String defi = d.emettre(5L, 7L);
        assertThat(d.verifier(defi, 5L, 7L)).isTrue();
        assertThat(d.verifier(defi, 6L, 7L)).isFalse();
        assertThat(d.verifier(defi, 5L, 8L)).isFalse();
    }

    @Test
    void unDefiEchu_estRefuse() {
        Instant t0 = Instant.parse("2026-11-30T08:00:00Z");
        String defi = new DefiTelephone(SECRET, Clock.fixed(t0, ZoneOffset.UTC)).emettre(5L, 7L);
        Instant plusTard = t0.plus(Duration.ofSeconds(DefiTelephone.VALIDITE_SECONDES + 1));
        assertThat(new DefiTelephone(SECRET, Clock.fixed(plusTard, ZoneOffset.UTC)).verifier(defi, 5L, 7L)).isFalse();
    }

    @Test
    void unDefiAltere_ouScelleAvecUnAutreSecret_estRefuse() {
        DefiTelephone d = new DefiTelephone(SECRET);
        String defi = d.emettre(5L, 7L);
        char c = defi.charAt(3);
        String altere = defi.substring(0, 3) + (c == 'A' ? 'B' : 'A') + defi.substring(4);
        assertThat(d.verifier(altere, 5L, 7L)).isFalse();
        assertThat(new DefiTelephone("autre-secret").verifier(defi, 5L, 7L)).isFalse();
        assertThat(d.verifier("n'importe quoi", 5L, 7L)).isFalse();
        assertThat(d.verifier(null, 5L, 7L)).isFalse();
    }
}
