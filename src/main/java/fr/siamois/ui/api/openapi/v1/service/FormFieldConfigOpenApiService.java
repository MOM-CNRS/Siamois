package fr.siamois.ui.api.openapi.v1.service;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.services.form.layout.FormLayoutService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.domain.services.settings.tableconfig.TableFieldConfigService;
import fr.siamois.dto.entity.ActionUnitDTO;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.NoSuchElementException;

/**
 * Edits, from a fiche, what the project's configuration of a field holds: for now whether the field is shown on
 * site. The right is the one the configuration screen asks: managing the project's settings.
 */
@Service
@RequiredArgsConstructor
public class FormFieldConfigOpenApiService {

    private final ProjectApiService projectApiService;
    private final ProfilePermissionService profilePermissionService;
    private final TableFieldConfigService tableFieldConfigService;
    private final FormLayoutService formLayoutService;

    /** Sets whether a field is shown on site under the form of a type of the project. */
    @Transactional
    public void setFieldwork(ProjectApiCaller caller, String projectIdOrKey, String table, long typeConceptId,
                             long fieldId, boolean fieldwork) {
        ActionUnitDTO project = projectApiService.requireAccessibleProject(caller, projectIdOrKey).actionUnit();
        boolean mayConfigure = project.getCreatedByInstitution() != null
                && profilePermissionService.hasProjectSettingsPermission(
                        new UserInfo(project.getCreatedByInstitution(), caller.person(), null), project.getId());
        if (!mayConfigure) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Configuration du projet non autorisée");
        }
        ConfigurableTable configurable = tableOf(table);
        String typeName = tableFieldConfigService.typeNameOf(project.getId(), configurable, typeConceptId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Type introuvable dans ce projet"));
        try {
            formLayoutService.saveFieldwork(project.getId(), configurable, typeName, fieldId, fieldwork);
        } catch (NoSuchElementException e) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Champ introuvable dans ce formulaire");
        }
        // A field the institution locks is left as it was: say so rather than report a change that did not happen.
        boolean now = formLayoutService.fieldworkOf(project.getId(), configurable, typeName, fieldId).orElse(true);
        if (now != fieldwork) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Champ verrouillé par l'institution");
        }
    }

    private static ConfigurableTable tableOf(String table) {
        try {
            return ConfigurableTable.valueOf(table);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Table inconnue : " + table);
        }
    }
}
