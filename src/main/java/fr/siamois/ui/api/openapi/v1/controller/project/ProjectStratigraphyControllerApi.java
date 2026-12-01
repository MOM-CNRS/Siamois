package fr.siamois.ui.api.openapi.v1.controller.project;

import fr.siamois.ui.api.openapi.v1.OpenApiTags;
import fr.siamois.ui.api.openapi.v1.resource.project.ProjectStratigraphyResource;
import fr.siamois.ui.api.openapi.v1.service.ProjectApiCaller;
import fr.siamois.ui.api.openapi.v1.service.ProjectApiService;
import fr.siamois.ui.api.openapi.v1.service.ProjectStratigraphyService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

/** La stratigraphie d'un projet entier, pour son diagramme de Harris. */
@RestController
@RequestMapping("/api/v1/projects/{id}/stratigraphy")
@Tag(name = OpenApiTags.PROJECT)
@RequiredArgsConstructor
public class ProjectStratigraphyControllerApi {

    private final ProjectApiService projectApiService;
    private final ProjectStratigraphyService stratigraphyService;

    @GetMapping
    @Operation(summary = "Stratigraphie d'un projet",
            description = "Toutes les relations stratigraphiques (antériorité, synchronisme) entre les UE du projet, "
                    + "les UE qu'elles relient avec leur type et leur lieu, les UE qui les contiennent (en remontant la "
                    + "hiérarchie) et les lieux de ces UE avec les lieux au-dessus : de quoi les ranger en colonnes par "
                    + "type de lieu et en boîtes par type d'UE parente. Clé de projet : identique à GET /api/v1/projects/{id}.")
    @ApiResponses(value = {
            @ApiResponse(responseCode = "200", description = "Ok"),
            @ApiResponse(responseCode = "401", description = "Non authentifié"),
            @ApiResponse(responseCode = "404", description = "Projet introuvable ou non accessible"),
            @ApiResponse(responseCode = "500", description = "Erreur interne")
    })
    public ResponseEntity<ProjectStratigraphyResource> getStratigraphy(
            @Parameter(description = "Project id or key", required = true)
            @PathVariable("id") String id,
            @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage) {
        ProjectApiCaller caller = projectApiService.requireCaller();
        long projectId = projectApiService.requireAccessibleProject(caller, id).actionUnit().getId();
        return ResponseEntity.ok(stratigraphyService.stratigraphyOf(projectId, ProjectApiService.primaryAcceptLanguage(acceptLanguage)));
    }
}
