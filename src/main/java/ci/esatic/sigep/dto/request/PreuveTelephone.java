package ci.esatic.sigep.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Ce que le téléphone de confiance a signé : un court texte JSON (la charge) et sa signature
 * ECDSA, faite par la clé de la puce. Le serveur vérifie la signature avec la clé publique
 * enregistrée, puis que la charge décrit bien la demande qui l'accompagne.
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class PreuveTelephone {

    @NotBlank
    @Size(max = 2048)
    private String charge;

    /** Signature ECDSA P-256 (SHA-256) au format DER, en base64. */
    @NotBlank
    @Size(max = 256)
    private String signature;
}
