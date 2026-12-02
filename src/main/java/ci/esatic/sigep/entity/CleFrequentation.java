package ci.esatic.sigep.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDate;

/**
 * La clé avec laquelle sont faites les empreintes des visiteurs d'une journée.
 *
 * <p>Gardée en base pour qu'un redémarrage du serveur en cours de journée ne compte pas deux fois
 * le même visiteur ; effacée la nuit suivante, pour que les empreintes ne puissent plus être
 * rapprochées d'une adresse.
 */
@Entity
@Table(name = "frequentation_cle")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CleFrequentation {

    @Id
    private LocalDate jour;

    @Column(nullable = false, length = 64)
    private String cle;
}
