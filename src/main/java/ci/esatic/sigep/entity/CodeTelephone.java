package ci.esatic.sigep.entity;

/**
 * Code à six chiffres tiré de l'empreinte d'une clé de téléphone.
 *
 * <p>L'application le calcule de son côté à partir de sa propre clé. Quand l'administration
 * valide un téléphone, elle compare le code affiché par l'application à celui de la console :
 * s'ils diffèrent, la demande ne vient pas du téléphone qu'on lui présente.
 */
public final class CodeTelephone {

    private CodeTelephone() {}

    /** « 482 913 » à partir d'une empreinte SHA-256 en hexadécimal ; « — » si elle manque. */
    public static String depuisEmpreinte(String empreinteHex) {
        if (empreinteHex == null || empreinteHex.length() < 6) return "—";
        int valeur;
        try {
            valeur = Integer.parseInt(empreinteHex.substring(0, 6), 16) % 1_000_000;
        } catch (NumberFormatException e) {
            return "—";
        }
        String six = String.format("%06d", valeur);
        return six.substring(0, 3) + " " + six.substring(3);
    }
}
