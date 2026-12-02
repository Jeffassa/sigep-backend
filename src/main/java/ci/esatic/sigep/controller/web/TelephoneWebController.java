package ci.esatic.sigep.controller.web;

import ci.esatic.sigep.entity.TelephoneConfiance;
import ci.esatic.sigep.entity.User;
import ci.esatic.sigep.exception.MetierException;
import ci.esatic.sigep.service.TelephoneConfianceService;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * Console : téléphones de confiance des enseignants.
 *
 * <p>Réservée à l'administrateur de l'établissement (règle par défaut de {@code /admin/**}) :
 * valider un téléphone, c'est décider avec quel appareil un enseignant peut émarger.
 */
@Controller
@RequiredArgsConstructor
public class TelephoneWebController {

    private static final String PAGE = "redirect:/admin/telephones";

    private final TelephoneConfianceService service;

    @GetMapping("/admin/telephones")
    public String page(Model model) {
        model.addAttribute("tableau", service.tableau());
        return "admin/telephones";
    }

    @PostMapping("/admin/telephones/exiger")
    public String exiger(@RequestParam boolean actif, @AuthenticationPrincipal User admin, RedirectAttributes ra) {
        try {
            service.exiger(actif, admin.getEmail());
            ra.addFlashAttribute("success", actif
                    ? "Téléphone de confiance exigé : seuls les émargements signés par le téléphone validé sont acceptés."
                    : "Le téléphone de confiance n'est plus exigé.");
        } catch (MetierException e) {
            ra.addFlashAttribute("error", e.getMessage());
        }
        return PAGE;
    }

    @PostMapping("/admin/telephones/{id}/valider")
    public String valider(@PathVariable Long id, @AuthenticationPrincipal User admin, RedirectAttributes ra) {
        try {
            TelephoneConfiance t = service.valider(id, admin.getEmail());
            ra.addFlashAttribute("success", "Téléphone validé : " + nom(t) + " émarge désormais avec ce téléphone.");
        } catch (RuntimeException e) {
            ra.addFlashAttribute("error", raison(e));
        }
        return PAGE;
    }

    @PostMapping("/admin/telephones/valider-certifies")
    public String validerCertifies(@AuthenticationPrincipal User admin, RedirectAttributes ra) {
        int n = service.validerCertifies(admin.getEmail());
        ra.addFlashAttribute("success", n == 0 ? "Aucun téléphone à valider d'un coup."
                : n == 1 ? "1 téléphone validé." : n + " téléphones validés.");
        return PAGE;
    }

    @PostMapping("/admin/telephones/{id}/refuser")
    public String refuser(@PathVariable Long id, @AuthenticationPrincipal User admin, RedirectAttributes ra) {
        try {
            TelephoneConfiance t = service.refuser(id, admin.getEmail());
            ra.addFlashAttribute("success", "Demande refusée pour " + nom(t) + ".");
        } catch (RuntimeException e) {
            ra.addFlashAttribute("error", raison(e));
        }
        return PAGE;
    }

    @PostMapping("/admin/telephones/{id}/retirer")
    public String retirer(@PathVariable Long id, @AuthenticationPrincipal User admin, RedirectAttributes ra) {
        try {
            TelephoneConfiance t = service.retirer(id, admin.getEmail());
            ra.addFlashAttribute("success", "Téléphone retiré : " + nom(t)
                    + " devra activer un téléphone et le faire valider.");
        } catch (RuntimeException e) {
            ra.addFlashAttribute("error", raison(e));
        }
        return PAGE;
    }

    private static String nom(TelephoneConfiance t) {
        return t.getEnseignant().getPrenom() + " " + t.getEnseignant().getNom();
    }

    private static String raison(RuntimeException e) {
        return e instanceof MetierException ? e.getMessage() : "Téléphone introuvable.";
    }
}
