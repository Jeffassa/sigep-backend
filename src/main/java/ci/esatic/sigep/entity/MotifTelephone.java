package ci.esatic.sigep.entity;

/** Pourquoi un téléphone est présenté à la validation : ce que l'administration doit regarder. */
public enum MotifTelephone {

    /** Premier téléphone de cet enseignant dans l'établissement. */
    PREMIER("Premier téléphone"),

    /** L'enseignant a déjà un téléphone actif et en présente un autre. */
    CHANGEMENT("Changement de téléphone"),

    /**
     * Même téléphone, nouvelle clé. Android détruit la clé quand une empreinte est ajoutée au
     * téléphone : il faut vérifier que l'empreinte ajoutée est bien celle du titulaire.
     */
    CLE_RENOUVELEE("Nouvelle clé sur le même téléphone");

    private final String libelle;

    MotifTelephone(String libelle) {
        this.libelle = libelle;
    }

    public String getLibelle() {
        return libelle;
    }
}
