package ci.esatic.sigep.controller;

import ci.esatic.sigep.dto.request.ActivationTelephoneRequest;
import ci.esatic.sigep.dto.response.ApiResponse;
import ci.esatic.sigep.dto.response.EtatTelephoneResponse;
import ci.esatic.sigep.dto.response.TelephoneResponse;
import ci.esatic.sigep.entity.User;
import ci.esatic.sigep.service.TelephoneConfianceService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Téléphone de confiance, côté application : état, défi, activation.
 *
 * <p>Tout se rapporte à l'établissement de travail du compte connecté. La validation, elle, se
 * fait dans la console de l'établissement.
 */
@RestController
@RequestMapping("/api/telephone")
@RequiredArgsConstructor
public class TelephoneConfianceController {

    private final TelephoneConfianceService service;

    /** @param empreinte SHA-256 de la clé publique de CE téléphone, s'il en a une */
    @GetMapping
    public ResponseEntity<ApiResponse<EtatTelephoneResponse>> etat(
            @AuthenticationPrincipal User user,
            @RequestParam(required = false) String empreinte) {
        return ResponseEntity.ok(ApiResponse.success("Téléphone de confiance", service.etat(user.getId(), empreinte)));
    }

    @PostMapping("/defi")
    public ResponseEntity<ApiResponse<Map<String, String>>> defi(@AuthenticationPrincipal User user) {
        return ResponseEntity.ok(ApiResponse.success("Défi", Map.of("defi", service.defi(user.getId()))));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<TelephoneResponse>> activer(
            @AuthenticationPrincipal User user,
            @Valid @RequestBody ActivationTelephoneRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                "Téléphone enregistré : l'administration doit le valider", service.activer(user.getId(), request)));
    }
}
