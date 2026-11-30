package ci.esatic.sigep.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * Demande d'activation d'un téléphone de confiance, envoyée par l'application.
 *
 * <p>{@code chaine} : les certificats d'attestation de la clé, du premier à la racine (DER en
 * base64). {@code preuve} : la signature, par cette clé, d'une charge qui reprend le défi.
 */
@Data
public class ActivationTelephoneRequest {

    @NotBlank
    @Size(max = 200)
    private String defi;

    @NotEmpty
    @Size(max = 10)
    private List<@NotBlank @Size(max = 24_000) String> chaine;

    @NotNull
    @Valid
    private PreuveTelephone preuve;

    @Size(max = 64)
    private String androidId;

    @Size(max = 80)
    private String fabricant;

    @Size(max = 80)
    private String modele;

    @Size(max = 20)
    private String versionAndroid;
}
