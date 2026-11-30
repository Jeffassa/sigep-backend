package ci.esatic.sigep.entity;

/** Où en est un téléphone de confiance. */
public enum StatutTelephone {

    /** Demandé depuis l'application, attend la décision de l'administration. */
    EN_ATTENTE("En attente"),

    /** Validé : c'est le téléphone avec lequel l'enseignant émarge. */
    ACTIF("Actif"),

    /** Demande écartée par l'administration. */
    REFUSE("Refusé"),

    /** Retiré par l'administration : téléphone perdu, changé, ou douteux. */
    RETIRE("Retiré"),

    /** Remplacé par un autre téléphone validé, ou par une demande plus récente. */
    REMPLACE("Remplacé");

    private final String libelle;

    StatutTelephone(String libelle) {
        this.libelle = libelle;
    }

    public String getLibelle() {
        return libelle;
    }
}
