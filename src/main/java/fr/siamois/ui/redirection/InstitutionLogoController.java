package fr.siamois.ui.redirection;

import fr.siamois.domain.models.institution.InstitutionLogo;
import fr.siamois.domain.services.InstitutionService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.time.Duration;

/** Serves the logo of an organisation (signed-in users only: the route is not whitelisted in the security config). */
@Controller
public class InstitutionLogoController {

    private final InstitutionService institutionService;

    public InstitutionLogoController(InstitutionService institutionService) {
        this.institutionService = institutionService;
    }

    /** The {@code v} query parameter is the logo version: it only busts the cache, so the response can be cached long. */
    @GetMapping("/institution-logo/{id}")
    public ResponseEntity<byte[]> logo(@PathVariable Long id) {
        return institutionService.findLogo(id)
                .map(this::toResponse)
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    private ResponseEntity<byte[]> toResponse(InstitutionLogo logo) {
        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(logo.getContentType()))
                .cacheControl(CacheControl.maxAge(Duration.ofDays(30)).cachePrivate())
                .body(logo.getContent());
    }
}
