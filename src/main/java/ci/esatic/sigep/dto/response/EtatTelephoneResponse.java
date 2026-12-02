package ci.esatic.sigep.dto.response;

/**
 * Où en est le téléphone de confiance de l'enseignant connecté, dans son établissement de travail.
 *
 * @param exige               l'établissement n'accepte que les émargements signés par le téléphone de confiance
 * @param zoneDefinie         l'établissement vérifie la position à l'émargement
 * @param telephone           la demande ou le téléphone qui porte la clé de CE téléphone ; null s'il n'est pas connu
 * @param autreTelephoneActif un autre téléphone est le téléphone de confiance de ce compte
 * @param autreAppareil       le modèle de cet autre téléphone, pour que l'enseignant le reconnaisse
 */
public record EtatTelephoneResponse(
        boolean exige,
        boolean zoneDefinie,
        TelephoneResponse telephone,
        boolean autreTelephoneActif,
        String autreAppareil) {
}
