package ci.esatic.sigep.service.telephone;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Lecteur DER minimal : juste ce qu'il faut pour lire la description de clé qu'Android place
 * dans son certificat d'attestation.
 *
 * <p>Les données lues viennent du téléphone, donc de l'extérieur : chaque longueur est bornée
 * par ce qui reste à lire, et toute incohérence lève {@link IllegalArgumentException}.
 */
final class LecteurDer {

    static final int CLASSE_UNIVERSELLE = 0;
    static final int CLASSE_CONTEXTE = 2;

    static final int BOOLEEN = 1;
    static final int ENTIER = 2;
    static final int OCTETS = 4;
    static final int NUL = 5;
    static final int ENUMERE = 10;
    static final int SEQUENCE = 16;
    static final int ENSEMBLE = 17;

    /** Un élément lu : sa classe, sa nature (construit ou non), son numéro et son contenu brut. */
    record Element(int classe, boolean construit, int numero, byte[] contenu) {

        boolean universel(int n) {
            return classe == CLASSE_UNIVERSELLE && numero == n;
        }

        BigInteger entier() {
            if (!universel(ENTIER) && !universel(ENUMERE)) {
                throw new IllegalArgumentException("entier attendu");
            }
            if (contenu.length == 0 || contenu.length > 16) throw new IllegalArgumentException("entier mal formé");
            return new BigInteger(contenu);
        }

        boolean booleen() {
            if (!universel(BOOLEEN) || contenu.length != 1) throw new IllegalArgumentException("booléen attendu");
            return contenu[0] != 0;
        }

        byte[] octets() {
            if (!universel(OCTETS)) throw new IllegalArgumentException("chaîne d'octets attendue");
            return contenu;
        }

        /** Les éléments contenus, pour une séquence, un ensemble ou une étiquette explicite. */
        List<Element> enfants() {
            if (!construit) throw new IllegalArgumentException("élément construit attendu");
            List<Element> liste = new ArrayList<>();
            LecteurDer l = new LecteurDer(contenu);
            while (l.reste()) {
                liste.add(l.lire());
                if (liste.size() > 512) throw new IllegalArgumentException("trop d'éléments");
            }
            return liste;
        }

        /** Le seul élément enveloppé par une étiquette explicite [n]. */
        Element explicite() {
            List<Element> e = enfants();
            if (e.size() != 1) throw new IllegalArgumentException("étiquette explicite mal formée");
            return e.get(0);
        }
    }

    private final byte[] donnees;
    private int position;

    LecteurDer(byte[] donnees) {
        this.donnees = donnees == null ? new byte[0] : donnees;
    }

    boolean reste() {
        return position < donnees.length;
    }

    Element lire() {
        int premier = octet();
        int classe = premier >> 6;
        boolean construit = (premier & 0x20) != 0;
        int numero = premier & 0x1f;
        if (numero == 0x1f) {
            // Numéro long (étiquettes 704, 709… de la description de clé) : base 128.
            numero = 0;
            int suite;
            int n = 0;
            do {
                suite = octet();
                numero = (numero << 7) | (suite & 0x7f);
                if (++n > 4) throw new IllegalArgumentException("étiquette trop longue");
            } while ((suite & 0x80) != 0);
        }
        int longueur = octet();
        if (longueur >= 0x80) {
            int nb = longueur & 0x7f;
            if (nb == 0 || nb > 3) throw new IllegalArgumentException("longueur non prise en charge");
            longueur = 0;
            for (int i = 0; i < nb; i++) longueur = (longueur << 8) | octet();
        }
        if (longueur > donnees.length - position) throw new IllegalArgumentException("longueur hors des données");
        byte[] contenu = Arrays.copyOfRange(donnees, position, position + longueur);
        position += longueur;
        return new Element(classe, construit, numero, contenu);
    }

    private int octet() {
        if (position >= donnees.length) throw new IllegalArgumentException("fin des données");
        return donnees[position++] & 0xff;
    }
}
