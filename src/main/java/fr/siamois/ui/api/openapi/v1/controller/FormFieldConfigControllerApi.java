package fr.siamois.ui.api.openapi.v1.controller;

import fr.siamois.ui.api.openapi.v1.OpenApiTags;
import fr.siamois.ui.api.openapi.v1.request.FieldworkRequest;
import fr.siamois.ui.api.openapi.v1.service.FormFieldConfigOpenApiService;
import fr.siamois.ui.api.openapi.v1.service.ProjectApiService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** The configuration of a project's forms, edited from the fiches themselves. */
@RestController
@RequestMapping("/api/v1/projects/{projectId}/form-config/{table}/types/{typeId}/fields/{fieldId}")
@Tag(name = OpenApiTags.FORM_CONFIG, description = "Configuration des champs d'un formulaire de projet")
@RequiredArgsConstructor
public class FormFieldConfigControllerApi {

    private final ProjectApiService projectApiService;
    private final FormFieldConfigOpenApiService formFieldConfigService;

    @PutMapping(value = "/fieldwork", consumes = MediaType.APPLICATION_JSON_VALUE)
    @Operation(summary = "Afficher ou masquer un champ sur le terrain",
            description = "Pour le formulaire d'un type d'un projet : le champ reste stocké et synchronisé, seul son "
                    + "affichage sur le terrain (appli mobile, mode terrain) change. Réservé à qui configure le projet. "
                    + "`table` : UE, MOBILIER, PHASE, CONTENANT, DOCUMENT ou STUDY ; `typeId` : le concept du type.")
    @ApiResponse(responseCode = "204", description = "Enregistré")
    @ApiResponse(responseCode = "400", description = "Table inconnue ou corps invalide")
    @ApiResponse(responseCode = "401", description = "Non authentifié")
    @ApiResponse(responseCode = "403", description = "Pas le droit de configurer le projet")
    @ApiResponse(responseCode = "404", description = "Projet, type ou champ introuvable")
    @ApiResponse(responseCode = "409", description = "Champ verrouillé par l'institution")
    public ResponseEntity<Void> setFieldwork(@PathVariable("projectId") String projectId,
                                             @PathVariable("table") String table,
                                             @PathVariable("typeId") Long typeId,
                                             @PathVariable("fieldId") Long fieldId,
                                             @RequestHeader(value = HttpHeaders.ACCEPT_LANGUAGE, required = false) String acceptLanguage,
                                             @RequestBody FieldworkRequest body) {
        if (body == null || body.fieldwork() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "fieldwork est obligatoire");
        }
        formFieldConfigService.setFieldwork(projectApiService.requireCaller(), projectId, table, typeId, fieldId,
                body.fieldwork(), ProjectApiService.primaryAcceptLanguage(acceptLanguage));
        return ResponseEntity.noContent().build();
    }
}
