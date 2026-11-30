package ci.esatic.sigep.repository;

import ci.esatic.sigep.entity.StatutTelephone;
import ci.esatic.sigep.entity.TelephoneConfiance;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface TelephoneConfianceRepository extends JpaRepository<TelephoneConfiance, Long> {

    Optional<TelephoneConfiance> findFirstByEnseignantIdAndStatut(Long enseignantId, StatutTelephone statut);

    Optional<TelephoneConfiance> findFirstByEnseignantIdAndEmpreinteCleOrderByIdDesc(Long enseignantId, String empreinteCle);

    Optional<TelephoneConfiance> findFirstByEnseignantIdAndEmpreinteCleAndStatutIn(
            Long enseignantId, String empreinteCle, Collection<StatutTelephone> statuts);

    /** Ce téléphone, enregistré pour un AUTRE enseignant de l'établissement. */
    @Query("SELECT t FROM TelephoneConfiance t JOIN FETCH t.enseignant e "
            + "WHERE t.appareilHache = :appareil AND e.id <> :enseignantId AND t.statut IN :statuts")
    List<TelephoneConfiance> autresAvecAppareil(@Param("appareil") String appareilHache,
                                                @Param("enseignantId") Long enseignantId,
                                                @Param("statuts") Collection<StatutTelephone> statuts);

    /** Téléphones actifs et demandes en attente, avec leur enseignant : une requête pour la console. */
    @Query("SELECT t FROM TelephoneConfiance t JOIN FETCH t.enseignant e "
            + "WHERE t.statut IN :statuts ORDER BY t.demandeLe ASC")
    List<TelephoneConfiance> listerParStatuts(@Param("statuts") Collection<StatutTelephone> statuts);

    long countByStatut(StatutTelephone statut);
}
