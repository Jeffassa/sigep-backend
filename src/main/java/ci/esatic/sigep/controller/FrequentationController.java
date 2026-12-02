package ci.esatic.sigep.controller;

import ci.esatic.sigep.service.frequentation.FrequentationService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Le signal d'une page vue sur le site public, envoyé par {@code frequentation.js}.
 *
 * <p>Ouvert sans connexion, puisque les visiteurs n'en ont pas. La réponse est toujours la même,
 * vide, que le signal soit compté ou écarté : un appel forgé n'apprend rien de ce qui est retenu.
 */
@RestController
@RequiredArgsConstructor
public class FrequentationController {

    public static final String CHEMIN = "/frequentation";

    private final FrequentationService service;

    @PostMapping(CHEMIN)
    public ResponseEntity<Void> pageVue(HttpServletRequest requete) throws IOException {
        // Lu à la main, et borné : un corps démesuré n'est jamais chargé en mémoire.
        byte[] corps = requete.getInputStream().readNBytes(FrequentationService.TAILLE_MAX + 1);
        if (corps.length <= FrequentationService.TAILLE_MAX) {
            service.pageVue(requete, new String(corps, StandardCharsets.UTF_8));
        }
        return ResponseEntity.noContent().build();
    }
}
