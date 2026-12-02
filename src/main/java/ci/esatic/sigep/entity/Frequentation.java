package ci.esatic.sigep.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;
import java.time.LocalDateTime;

/**
 * Une page vue sur le site public, ou un téléchargement de l'application Android.
 *
 * <p>Les lignes sont écrites par lots, sans passer par cette entité (voir
 * {@code FrequentationService}) ; elle décrit la table, que la migration V47 crée. Aucune
 * adresse IP n'y figure : {@link #visiteur} est une empreinte faite avec une clé effacée le
 * lendemain.
 */
@Entity
@Table(name = "frequentation", indexes = @Index(name = "idx_frequentation_jour", columnList = "jour"))
@Getter
@Setter
@NoArgsConstructor
public class Frequentation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private LocalDateTime horodatage;

    @Column(nullable = false)
    private LocalDate jour;

    /** PAGE ou APK. */
    @Column(nullable = false, length = 8)
    private String nature;

    @Column(nullable = false, length = 120)
    private String chemin;

    /** Le site ou l'application d'où vient le visiteur : « Google », « WhatsApp », « Accès direct »… */
    @Column(nullable = false, length = 60)
    private String source;

    /** Le paramètre utm_campaign d'un lien de campagne, s'il y en a un. */
    @Column(length = 60)
    private String campagne;

    /** Mobile, Ordinateur ou Tablette. */
    @Column(nullable = false, length = 12)
    private String appareil;

    @Column(nullable = false, length = 32)
    private String visiteur;

    /** Première page d'une visite : le visiteur arrive de l'extérieur du site. */
    @Column(nullable = false)
    private boolean entree;
}
