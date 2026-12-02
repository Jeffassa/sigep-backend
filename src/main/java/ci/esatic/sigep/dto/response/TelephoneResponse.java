package ci.esatic.sigep.dto.response;

import java.time.LocalDateTime;

/** Un téléphone de confiance, tel que l'application le montre à l'enseignant. */
public record TelephoneResponse(
        Long id,
        String statut,
        String statutLibelle,
        String code,
        String appareil,
        boolean biometrie,
        boolean codeAppareil,
        boolean certifie,
        LocalDateTime demandeLe,
        LocalDateTime decideLe) {
}
