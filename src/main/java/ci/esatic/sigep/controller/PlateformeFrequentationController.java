package ci.esatic.sigep.controller;

import ci.esatic.sigep.service.frequentation.StatistiquesFrequentationService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * Les chiffres du bloc « Fréquentation du site » du tableau de bord de la plateforme.
 *
 * <p>Servis à part, et lus par la page une fois affichée : le tableau de bord ne gagne aucune
 * requête, et changer de période ne recalcule que ce bloc.
 */
@RestController
@RequiredArgsConstructor
@PreAuthorize("hasRole('SUPER_ADMIN')")
@RequestMapping("/plateforme/frequentation")
public class PlateformeFrequentationController {

    private final StatistiquesFrequentationService statistiques;

    @GetMapping
    public StatistiquesFrequentationService.Rapport rapport(@RequestParam(defaultValue = "30") int jours) {
        int periode = jours <= 7 ? 7 : (jours <= 30 ? 30 : 90);
        return statistiques.rapport(periode, LocalDate.now());
    }
}
