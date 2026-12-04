package fr.siamois.ui.bean.settings.importtemplate;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.events.LoginEvent;
import fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException;
import fr.siamois.domain.models.exporttemplate.InvalidExportTemplateException;
import fr.siamois.domain.models.importtemplate.DuplicateImportTemplateException;
import fr.siamois.domain.models.permissions.PermissionConstants;
import fr.siamois.domain.services.dataimport.ImportTemplateService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.dto.entity.ImportTemplateDTO;
import fr.siamois.ui.bean.LangBean;
import fr.siamois.ui.bean.RedirectBean;
import fr.siamois.ui.bean.SessionSettingsBean;
import fr.siamois.utils.MessageUtils;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import org.primefaces.PrimeFaces;
import org.primefaces.model.DefaultStreamedContent;
import org.primefaces.model.StreamedContent;
import org.springframework.context.annotation.Scope;
import org.springframework.context.annotation.ScopedProxyMode;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.NoSuchElementException;

/**
 * Écran des paramètres « Modèles d'import » : liste des modèles de l'institution courante, import / export du
 * JSON, copie, renommage, publication et suppression. Les modèles se corrigent et s'enregistrent depuis l'écran
 * d'import d'un projet, là où le fichier est sous les yeux : cet écran ne fait que les gérer.
 */
@Getter
@Setter
@Component
@Scope(value = "session", proxyMode = ScopedProxyMode.TARGET_CLASS)
@RequiredArgsConstructor
public class ImportTemplatesSettingsBean implements Serializable {

    private static final String ERROR_FORBIDDEN = "common.error.forbidden";
    private static final String ERROR_NOT_FOUND = "importTemplates.error.notFound";
    private static final String ERROR_DUPLICATE = "importTemplates.error.duplicateVersion";

    private static final String IMPORT_DIALOG = "importTemplateImportDialog";
    private static final String RENAME_DIALOG = "importTemplateRenameDialog";
    private static final String DELETE_DIALOG = "importTemplateDeleteDialog";
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd/MM/yyyy").withZone(ZoneId.systemDefault());

    private final transient ImportTemplateService importTemplateService;
    private final transient ProfilePermissionService profilePermissionService;
    private final SessionSettingsBean sessionSettingsBean;
    private final LangBean langBean;
    private final RedirectBean redirectBean;

    private List<ImportTemplateDTO> templates = new ArrayList<>();
    private List<ImportTemplateDTO> filteredTemplates = new ArrayList<>();
    private String filterText;

    /** Saisies des dialogues. */
    private String importedJson;
    private String newName;

    /** Modèle visé par le renommage ou la suppression en attente. */
    private ImportTemplateDTO templateToRename;
    private ImportTemplateDTO templateToDelete;

    // ------------------------------------------------------------------ accès

    private UserInfo userInfo() {
        return sessionSettingsBean.getUserInfo();
    }

    /** Garde de page : 404 si l'utilisateur ne peut pas voir les données de l'institution. */
    public void checkAccessOrRedirect() {
        if (!profilePermissionService.canViewInstitutionData(
                userInfo().getUser(), sessionSettingsBean.getSelectedInstitution())) {
            redirectBean.redirectTo(HttpStatus.NOT_FOUND);
        }
    }

    public boolean canManage() {
        return profilePermissionService.hasInstancePermission(
                userInfo().getUser(), PermissionConstants.INSTANCE_MANAGE_SETTINGS)
                || profilePermissionService.hasOrganizationPermission(
                userInfo(), PermissionConstants.ORGANIZATION_MANAGE_SETTINGS);
    }

    // ------------------------------------------------------------------ liste

    public void init() {
        filterText = null;
        templates = new ArrayList<>(importTemplateService.findAll(userInfo()));
        onFilterType();
    }

    public void onFilterType() {
        String needle = normalize(filterText);
        filteredTemplates = templates.stream()
                .filter(t -> needle.isEmpty() || normalize(t.name()).contains(needle))
                .toList();
    }

    public String getTemplateToDeleteName() {
        return templateToDelete == null ? "" : templateToDelete.name();
    }

    public String formatDate(Instant instant) {
        return instant == null ? "" : DATE_FORMAT.format(instant);
    }

    private static String normalize(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .trim();
    }

    // ------------------------------------------------------------------ import du JSON

    public void displayImportDialog() {
        importedJson = null;
        showDialog(IMPORT_DIALOG);
    }

    public void importJson() {
        if (blank(importedJson)) {
            MessageUtils.displayErrorMessage(langBean, "importTemplates.error.jsonRequired");
            return;
        }
        try {
            ImportTemplateDTO imported = importTemplateService.importJson(userInfo(), importedJson);
            MessageUtils.displayInfoMessage(langBean, "importTemplates.imported", imported.name());
        } catch (DuplicateImportTemplateException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_DUPLICATE, e.getTemplateName(), e.getTemplateVersion());
            return;
        } catch (InvalidExportTemplateException e) {
            MessageUtils.displayErrorMessage(langBean, "importTemplates.error.invalidJson", e.getMessage());
            return;
        } catch (ForbiddenOperationException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_FORBIDDEN);
            return;
        }
        hideDialog(IMPORT_DIALOG);
        init();
    }

    // ------------------------------------------------------------------ actions de ligne

    /** Copie le modèle sous un nouveau nom, modifiable et non publiée : c'est ainsi qu'on adapte un modèle publié. */
    public void duplicate(ImportTemplateDTO template) {
        try {
            ImportTemplateDTO copy = importTemplateService.duplicate(userInfo(), template.id(),
                    langBean.msg("importTemplates.copyName", template.name()));
            MessageUtils.displayInfoMessage(langBean, "importTemplates.duplicated", copy.name());
        } catch (ForbiddenOperationException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_FORBIDDEN);
            return;
        } catch (NoSuchElementException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_NOT_FOUND);
        }
        init();
    }

    /** Publie le modèle : il devient en lecture seule, et ne reste que duplicable. */
    public void publish(ImportTemplateDTO template) {
        try {
            importTemplateService.publish(userInfo(), template.id());
            MessageUtils.displayInfoMessage(langBean, "importTemplates.published", template.name());
        } catch (InvalidExportTemplateException e) {
            MessageUtils.displayErrorMessage(langBean, "importTemplates.error.cannotPublish", e.getMessage());
            return;
        } catch (ForbiddenOperationException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_FORBIDDEN);
            return;
        } catch (NoSuchElementException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_NOT_FOUND);
        }
        init();
    }

    public void askRename(ImportTemplateDTO template) {
        templateToRename = template;
        newName = template.name();
        showDialog(RENAME_DIALOG);
    }

    public void confirmRename() {
        if (templateToRename == null) {
            return;
        }
        if (blank(newName)) {
            MessageUtils.displayErrorMessage(langBean, "importTemplates.error.nameRequired");
            return;
        }
        try {
            importTemplateService.rename(userInfo(), templateToRename.id(), newName.trim());
            MessageUtils.displayInfoMessage(langBean, "importTemplates.renamed");
        } catch (DuplicateImportTemplateException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_DUPLICATE, e.getTemplateName(), e.getTemplateVersion());
            return;
        } catch (ForbiddenOperationException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_FORBIDDEN);
        } catch (NoSuchElementException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_NOT_FOUND);
        }
        templateToRename = null;
        hideDialog(RENAME_DIALOG);
        init();
    }

    public void askDelete(ImportTemplateDTO template) {
        templateToDelete = template;
        showDialog(DELETE_DIALOG);
    }

    public void confirmDelete() {
        if (templateToDelete == null) {
            return;
        }
        try {
            importTemplateService.delete(userInfo(), templateToDelete.id());
            MessageUtils.displayInfoMessage(langBean, "importTemplates.deleted", templateToDelete.name());
        } catch (ForbiddenOperationException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_FORBIDDEN);
        } catch (NoSuchElementException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_NOT_FOUND);
        }
        templateToDelete = null;
        hideDialog(DELETE_DIALOG);
        init();
    }

    /** Téléchargement du JSON partageable d'un modèle. */
    public StreamedContent downloadJson(ImportTemplateDTO template) {
        String json = importTemplateService.exportJson(userInfo(), template.id());
        return DefaultStreamedContent.builder()
                .name(fileName(template.name()) + ".json")
                .contentType("application/json")
                .stream(() -> new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)))
                .build();
    }

    private static String fileName(String name) {
        String ascii = normalize(name).replaceAll("[^a-z0-9]+", "-").replaceAll("^-", "").replaceAll("-$", "");
        return ascii.isEmpty() ? "import-template" : ascii;
    }

    // ------------------------------------------------------------------ utilitaires

    private static boolean blank(String s) {
        return s == null || s.isBlank();
    }

    private static void showDialog(String widgetVar) {
        PrimeFaces.current().ajax().update(widgetVar);
        PrimeFaces.current().executeScript("PF('" + widgetVar + "').show();");
    }

    private static void hideDialog(String widgetVar) {
        PrimeFaces.current().executeScript("PF('" + widgetVar + "').hide();");
    }

    @EventListener(LoginEvent.class)
    public void reset() {
        templates = new ArrayList<>();
        filteredTemplates = new ArrayList<>();
        filterText = null;
        importedJson = null;
        newName = null;
        templateToRename = null;
        templateToDelete = null;
    }
}
