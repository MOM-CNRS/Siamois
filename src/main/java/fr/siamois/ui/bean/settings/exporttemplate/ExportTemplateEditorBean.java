package fr.siamois.ui.bean.settings.exporttemplate;

import fr.siamois.domain.models.events.LoginEvent;
import fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException;
import fr.siamois.domain.models.exporttemplate.*;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.ConceptRef;
import fr.siamois.domain.models.spatialunit.SpatialUnit;
import fr.siamois.infrastructure.database.repositories.vocabulary.dto.ConceptAutocompleteDTO;
import org.springframework.lang.Nullable;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.EntityKind;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.OutputType;
import fr.siamois.domain.models.exporttemplate.ExportTemplateJson;
import fr.siamois.domain.models.exporttemplate.DuplicateExportTemplateException;
import fr.siamois.domain.models.exporttemplate.InvalidExportTemplateException;
import fr.siamois.domain.models.permissions.PermissionConstants;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.actionunit.ActionUnitService;
import fr.siamois.domain.services.exporttemplate.*;
import fr.siamois.domain.services.exporttemplate.ExportFieldResolver.FieldOption;
import fr.siamois.domain.services.exporttemplate.ExportNavigations;
import fr.siamois.domain.services.exporttemplate.ExportTemplateChecker;
import fr.siamois.domain.services.exporttemplate.ExportEngine;
import fr.siamois.domain.services.exporttemplate.ExportService;
import fr.siamois.domain.services.exporttemplate.ExportSourceReader;
import fr.siamois.domain.services.exporttemplate.ExportSourceReader.SourceCounts;
import fr.siamois.domain.services.exporttemplate.ExportTemplateService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.domain.services.settings.tableconfig.TableFieldConfigService;
import fr.siamois.dto.entity.ActionUnitDTO;
import fr.siamois.dto.entity.ExportTemplateDTO;
import fr.siamois.dto.entity.InstitutionDTO;
import fr.siamois.ui.bean.LabelBean;
import fr.siamois.ui.bean.LangBean;
import fr.siamois.ui.bean.RedirectBean;
import fr.siamois.ui.bean.SessionSettingsBean;
import fr.siamois.ui.bean.settings.exporttemplate.ExportTemplateEditModel.*;
import fr.siamois.utils.MessageUtils;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Scope;
import org.springframework.context.annotation.ScopedProxyMode;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.io.Serializable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import jakarta.faces.model.SelectItem;
import jakarta.faces.model.SelectItemGroup;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;

/**
 * Éditeur de mapping d'un modèle d'export (paramètres, JSF) : feuilles, sources, colonnes, règles.
 * Travaille sur une copie modifiable ({@link ExportTemplateEditModel}) ; l'enregistrement vérifie la
 * grammaire (codec) puis les registres ({@link ExportTemplateChecker}) avant d'écrire.
 */
@Slf4j
@Getter
@Setter
@Component
@Scope(value = "session", proxyMode = ScopedProxyMode.TARGET_CLASS)
@RequiredArgsConstructor
public class ExportTemplateEditorBean implements Serializable {

    private static final String ERR_NOT_FOUND = "exportTemplates.error.notFound";

    /** Option d'une liste déroulante : libellé affiché et valeur stockée. */
    public record Item(String label, String value) implements Serializable {
    }

    private final transient ExportTemplateService exportTemplateService;
    private final transient ExportService exportService;
    private final transient ExportFieldResolver exportFieldResolver;
    private final transient TableFieldConfigService tableFieldConfigService;
    private final transient ActionUnitService actionUnitService;
    private final transient ExportSourceReader exportSourceReader;
    private final transient ProfilePermissionService profilePermissionService;
    private final SessionSettingsBean sessionSettingsBean;
    private final LangBean langBean;
    private final LabelBean labelBean;
    private final RedirectBean redirectBean;

    private Long templateId;
    private String templateName;
    private ExportTemplateEditModel model;
    private int selectedSheetIndex;
    private EditColumn selectedColumn;
    /** Nom de la colonne sélectionnée tel qu'il était à la sélection, pour suivre un renommage dans le tri. */
    private String selectedColumnHeader;
    private Long referenceProjectId;
    /** Modèle publié : tout est en lecture seule (le service refuse aussi toute écriture). */
    @Setter(AccessLevel.NONE)
    private boolean published;
    private List<Item> projectItems = new ArrayList<>();

    private transient Map<ExportSubject, List<FieldOption>> fieldCache = new EnumMap<>(ExportSubject.class);
    private transient Map<ConfigurableTable, List<Item>> typeCache = new EnumMap<>(ConfigurableTable.class);
    /** Types des lieux (valeurs de leur catégorie) ; nul tant qu'ils ne sont pas chargés. */
    private transient List<Item> placeTypeCache;
    private transient Map<ExportSubject, SourceCounts> countCache = new EnumMap<>(ExportSubject.class);
    private transient Map<ExportTechnicalSource, Integer> technicalCountCache = new EnumMap<>(ExportTechnicalSource.class);

    // ------------------------------------------------------------------ ouverture

    /** Ouvre l'éditeur sur un modèle de l'institution ; retourne la navigation vers la page. */
    public String open(Long id) {
        if (!canManage()) {
            MessageUtils.displayErrorMessage(langBean, ERROR_FORBIDDEN);
            return null;
        }
        try {
            load(id);
        } catch (NoSuchElementException e) {
            MessageUtils.displayErrorMessage(langBean, ERR_NOT_FOUND);
            return null;
        } catch (InvalidExportTemplateException e) {
            // Modèle enregistré dans un ancien format ou corrompu : on le signale, la liste permet de le supprimer.
            log.warn("Export template {} cannot be read: {}", id, e.getMessage());
            MessageUtils.displayErrorMessage(langBean, "exportTemplates.error.unreadable", e.getMessage());
            return null;
        }
        return "/pages/settings/exportTemplateEditor.xhtml?faces-redirect=true";
    }

    /** Clic sur une ligne de la liste des modèles : ouvre l'éditeur sur ce modèle. */
    public void openFromRow(org.primefaces.event.SelectEvent<ExportTemplateDTO> event) throws java.io.IOException {
        String path = open(event.getObject().id());
        if (path == null) {
            return;
        }
        jakarta.faces.context.ExternalContext external = jakarta.faces.context.FacesContext.getCurrentInstance().getExternalContext();
        external.redirect(external.getRequestContextPath() + path.replace("?faces-redirect=true", ""));
    }

    /** Ligne sélectionnée de la liste ; remise à vide aussitôt (le clic ouvre le modèle). */
    private transient ExportTemplateDTO selectedRow;

    public ExportTemplateDTO getSelectedRow() {
        return null;
    }

    public void setSelectedRow(ExportTemplateDTO row) {
        this.selectedRow = row;
    }

    private void load(Long id) {
        ExportTemplateDTO dto = exportTemplateService.find(userInfoUser(), id);
        templateId = dto.id();
        templateName = dto.name();
        referenceProjectId = dto.referenceProjectId();
        published = dto.published();
        model = ExportTemplateEditModel.from(exportTemplateService.getDefinition(userInfoUser(), id));
        selectedSheetIndex = 0;
        selectedColumn = null;
        sourceDialog.reset();
        clearCaches();
        loadProjects();
        alignTypeKeysWithProject();
        // L'aperçu est la vue par défaut ; sans projet de référence, il invite à en choisir un.
        previewOpen = false;
        preview = null;
        previewWarnings = new ArrayList<>();
        refreshPreview();
    }

    /**
     * Un modèle écrit à la main (ou par un autre outil) peut nommer un type sans son URI : la clé ne serait alors
     * jamais égale à celle du projet de référence et le type resterait « non résolu ». Les clés des sources sont
     * donc remplacées par celles du projet quand thésaurus et identifiant concordent. Seulement au chargement,
     * avant que les cibles des mappings ne s'y réfèrent.
     */
    void alignTypeKeysWithProject() {
        if (referenceProjectId == null) {
            return;
        }
        for (EditSheet sheet : model.getSheets()) {
            for (EditSource source : sheet.getSources()) {
                Optional<EntityKind> kind = entityOf(source);
                if (kind.isEmpty() || source.getTypeKeys().isEmpty()) {
                    continue;
                }
                List<Item> known = typeItemsFor(kind.get(), List.of());
                source.getTypeKeys().replaceAll(key -> known.stream()
                        .map(Item::value)
                        .filter(value -> sameType(value, key))
                        .findFirst().orElse(key));
            }
        }
    }

    private static boolean sameType(String a, String b) {
        String[] x = a.split("\\|", 3);
        String[] y = b.split("\\|", 3);
        return x.length >= 2 && y.length >= 2 && x[0].equalsIgnoreCase(y[0]) && x[1].equalsIgnoreCase(y[1]);
    }

    /** Choix du projet de référence depuis l'aperçu : écrit tout de suite, puis l'aperçu est recalculé. */
    public void onPreviewProjectChange() {
        onReferenceProjectChange();
        refreshPreview();
    }

    /** Vrai quand l'aperçu est affiché mais qu'aucun projet de référence ne permet de le calculer. */
    public boolean isPreviewNeedsProject() {
        return previewOpen && referenceProjectId == null;
    }

    private fr.siamois.domain.models.UserInfo userInfoUser() {
        return sessionSettingsBean.getUserInfo();
    }

    private void loadProjects() {
        InstitutionDTO institution = sessionSettingsBean.getSelectedInstitution();
        if (institution == null) {
            projectItems = List.of();
            return;
        }
        projectItems = actionUnitService.findAllByInstitution(institution).stream()
                .sorted(Comparator.comparing(a -> a.getFullIdentifier() == null ? "" : a.getFullIdentifier()))
                .map(a -> new Item(projectLabel(a), String.valueOf(a.getId())))
                .toList();
    }

    private static String projectLabel(ActionUnitDTO a) {
        String id = a.getFullIdentifier();
        return id == null || id.isBlank() ? a.getName() : id + " — " + a.getName();
    }

    public boolean canManage() {
        return profilePermissionService.hasInstancePermission(
                userInfoUser().getUser(), PermissionConstants.INSTANCE_MANAGE_SETTINGS)
                || profilePermissionService.hasOrganizationPermission(
                userInfoUser(), PermissionConstants.ORGANIZATION_MANAGE_SETTINGS);
    }

    /** Garde de page : retour à la liste sans modèle ouvert ou sans droit de gestion. */
    public void checkOrRedirect() {
        if (model == null || !canManage()) {
            redirectBean.redirectTo("/settings/export-templates");
        }
    }

    /** Retour à la liste des modèles (la liste se recharge à l'ouverture de la page). */
    public void backToList() {
        redirectBean.redirectTo("/settings/export-templates");
    }

    // ------------------------------------------------------------------ projet de référence

    /** Valeur texte du projet de référence, pour la liste déroulante (évite un convertisseur). */
    public String getReferenceProject() {
        return referenceProjectId == null ? "" : String.valueOf(referenceProjectId);
    }

    /** Libellé du projet de référence, ou un tiret s'il n'y en a pas. */
    public String getReferenceProjectLabel() {
        String value = getReferenceProject();
        return projectItems.stream().filter(i -> i.value().equals(value)).map(Item::label).findFirst().orElse("—");
    }

    public void setReferenceProject(String value) {
        referenceProjectId = value == null || value.isBlank() ? null : Long.valueOf(value);
    }

    public void onReferenceProjectChange() {
        try {
            exportTemplateService.setReferenceProject(userInfoUser(), templateId, referenceProjectId);
        } catch (ForbiddenOperationException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_FORBIDDEN);
        }
        clearCaches();
    }

    private void clearCaches() {
        fieldCache = new EnumMap<>(ExportSubject.class);
        typeCache = new EnumMap<>(ConfigurableTable.class);
        placeTypeCache = null;
        countCache = new EnumMap<>(ExportSubject.class);
        technicalCountCache = new EnumMap<>(ExportTechnicalSource.class);
        sample = null;
        sampleKey = null;
    }

    // ------------------------------------------------------------------ feuilles

    public EditSheet getSelectedSheet() {
        if (model == null || model.getSheets().isEmpty()) {
            return null;
        }
        selectedSheetIndex = Math.max(0, Math.min(selectedSheetIndex, model.getSheets().size() - 1));
        return model.getSheets().get(selectedSheetIndex);
    }

    /** Feuille sélectionnée, pour les actions qui n'ont de sens que sur une feuille. */
    private EditSheet requireSelectedSheet() {
        EditSheet sheet = getSelectedSheet();
        if (sheet == null) {
            throw new IllegalStateException("No sheet is selected");
        }
        return sheet;
    }

    public void selectSheet(EditSheet sheet) {
        selectedSheetIndex = model.getSheets().indexOf(sheet);
        selectedColumn = null;
        clearChecked();
        gapSource = -1;
        sourceDialog.reset();
        refreshPreviewIfStale();
    }

    public boolean isSelected(EditSheet sheet) {
        return sheet == getSelectedSheet();
    }

    /** Ajoute une feuille vide « Feuille N » et ouvre aussitôt le choix de sa source de donnée. */
    public void addSheet() {
        if (published) {
            return;
        }
        EditSheet sheet = new EditSheet();
        sheet.setName(nextSheetName());
        model.getSheets().add(sheet);
        selectedSheetIndex = model.getSheets().size() - 1;
        selectedColumn = null;
        clearChecked();
        gapSource = -1;
        sourceDialog.reset();
        refreshPreviewIfStale();
    }

    /** Recalcule l'aperçu quand la feuille affichée n'en fait pas partie (feuille ajoutée ou renommée depuis le dernier calcul). */
    private void refreshPreviewIfStale() {
        if (previewOpen && referenceProjectId != null && getPreviewOfSelectedSheet() == null) {
            refreshPreview();
        }
    }

    private String nextSheetName() {
        int n = model.getSheets().size() + 1;
        String name = langBean.msg("exportTemplates.editor.sheet.defaultName", String.valueOf(n));
        while (nameTaken(name)) {
            n++;
            name = langBean.msg("exportTemplates.editor.sheet.defaultName", String.valueOf(n));
        }
        return name;
    }

    private boolean nameTaken(String name) {
        return model.getSheets().stream().anyMatch(s -> name.equals(s.getName()));
    }

    public void removeSheet(EditSheet sheet) {
        if (published) {
            return;
        }
        model.getSheets().remove(sheet);
        selectedColumn = null;
        clearChecked();
    }

    public void moveSheet(EditSheet sheet, int delta) {
        if (published) {
            return;
        }
        move(model.getSheets(), sheet, delta);
    }

    // ------------------------------------------------------------------ sources

    /** Retire une source et recale les indices de source des règles ; une règle qui ne visait que elle disparaît. */
    public void removeSource(EditSource source) {
        if (published) {
            return;
        }
        EditSheet sheet = requireSelectedSheet();
        int removed = sheet.getSources().indexOf(source);
        if (removed < 0) {
            return;
        }
        sheet.getSources().remove(removed);
        gapSource = -1;
        for (EditColumn column : sheet.getColumns()) {
            column.getRules().removeIf(rule -> reindexAfterRemoval(rule, removed));
        }
    }

    /** Croix d'une puce : retire le type qu'elle montre, ou toute la source s'il n'en reste qu'un (ou si elle n'est pas filtrée). */
    public void removeChip(ExportSourceDialog.Chip chip) {
        if (published) {
            return;
        }
        EditSource source = chip.getSource();
        if (chip.getTypeKey() != null && source.getTypeKeys().size() > 1) {
            source.getTypeKeys().remove(chip.getTypeKey());
        } else {
            removeSource(source);
        }
    }

    /** @return true si la règle n'avait que la source retirée (elle doit être supprimée) */
    private static boolean reindexAfterRemoval(EditRule rule, int removed) {
        if (rule.getSources().isEmpty()) {
            return false;
        }
        List<String> reindexed = new ArrayList<>();
        for (String s : rule.getSources()) {
            int index = srcIndex(s);
            if (index != removed) {
                reindexed.add((index > removed ? index - 1 : index) + s.substring(s.indexOf(':') < 0 ? s.length() : s.indexOf(':')));
            }
        }
        rule.setSources(reindexed);
        return reindexed.isEmpty();
    }

    // ------------------------------------------------------------------ colonnes

    public void removeColumn(EditColumn column) {
        if (published) {
            return;
        }
        EditSheet sheet = requireSelectedSheet();
        sheet.getColumns().remove(column);
        sheet.getSortBy().remove(column.getHeader());
        if (selectedColumn == column) {
            selectedColumn = null;
        }
    }

    // ------------------------------------------------------------------ sélection de colonnes et suppressions confirmées

    private transient Set<EditColumn> checkedColumns;
    private String confirmKind = "";
    private transient EditColumn confirmColumn;
    private transient EditSheet confirmSheet;

    private Set<EditColumn> checked() {
        if (checkedColumns == null) {
            checkedColumns = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        }
        return checkedColumns;
    }

    public boolean isChecked(EditColumn column) {
        return checked().contains(column);
    }

    public void toggleChecked(EditColumn column) {
        if (published || column == null) {
            return;
        }
        if (!checked().remove(column)) {
            checked().add(column);
        }
    }

    /** Coche ou décoche la colonne à la position {@code ix} de la feuille (paramètre de requête). */
    public void toggleCheckedAt() {
        EditSheet sheet = getSelectedSheet();
        String ix = jakarta.faces.context.FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap().get("ix");
        if (sheet == null || ix == null) {
            return;
        }
        try {
            int at = Integer.parseInt(ix);
            if (at >= 0 && at < sheet.getColumns().size()) {
                toggleChecked(sheet.getColumns().get(at));
            }
        } catch (NumberFormatException e) {
            log.debug("Ignoring column index '{}'", ix);
        }
    }

    /** Position de la colonne dans la feuille affichée (-1 si absente). */
    public int columnIndex(EditColumn column) {
        EditSheet sheet = getSelectedSheet();
        return sheet == null ? -1 : sheet.getColumns().indexOf(column);
    }

    public boolean isCheckedAt(int index) {
        EditSheet sheet = getSelectedSheet();
        return sheet != null && index >= 0 && index < sheet.getColumns().size() && isChecked(sheet.getColumns().get(index));
    }

    public void clearChecked() {
        checked().clear();
    }

    /** Nombre de colonnes cochées de la feuille affichée. */
    public int getCheckedCount() {
        EditSheet sheet = getSelectedSheet();
        if (sheet == null) {
            return 0;
        }
        checked().removeIf(c -> !sheet.getColumns().contains(c));
        return checked().size();
    }

    public boolean isAllVisibleChecked() {
        List<EditColumn> visible = getVisibleColumns();
        return !visible.isEmpty() && visible.stream().allMatch(this::isChecked);
    }

    /** Coche toutes les colonnes visibles, ou les décoche si elles le sont déjà. */
    public void toggleCheckAllVisible() {
        if (published) {
            return;
        }
        List<EditColumn> visible = getVisibleColumns();
        if (isAllVisibleChecked()) {
            visible.forEach(checked()::remove);
        } else {
            checked().addAll(visible);
        }
    }

    public void askRemoveColumn(EditColumn column) {
        confirmKind = CONFIRM_COLUMN;
        confirmColumn = column;
    }

    public void askRemoveSheet(EditSheet sheet) {
        confirmKind = CONFIRM_SHEET;
        confirmSheet = sheet;
    }

    public void askRemoveChecked() {
        confirmKind = getCheckedCount() > 0 ? CONFIRM_BATCH : "";
    }

    public void askRemoveSelectedSheet() {
        askRemoveSheet(getSelectedSheet());
    }

    public String getConfirmMessage() {
        return switch (confirmKind) {
            case CONFIRM_COLUMN -> langBean.msg("exportTemplates.editor.confirm.column", confirmColumn == null ? "" : confirmColumn.getHeader());
            case CONFIRM_SHEET -> langBean.msg("exportTemplates.editor.confirm.sheet", confirmSheet == null ? "" : confirmSheet.getName(),
                    confirmSheet == null ? 0 : confirmSheet.getColumns().size());
            case CONFIRM_BATCH -> langBean.msg("exportTemplates.editor.confirm.batch", getCheckedCount());
            default -> "";
        };
    }

    public void cancelRemoval() {
        confirmKind = "";
        confirmColumn = null;
        confirmSheet = null;
    }

    /** Exécute la suppression demandée (colonne, feuille ou lot de colonnes cochées) après confirmation. */
    public void confirmRemoval() {
        if (published) {
            cancelRemoval();
            return;
        }
        switch (confirmKind) {
            case CONFIRM_COLUMN -> removeColumn(confirmColumn);
            case CONFIRM_SHEET -> {
                if (confirmSheet != null && model.getSheets().size() > 1) {
                    removeSheet(confirmSheet);
                }
            }
            case CONFIRM_BATCH -> {
                EditSheet sheet = requireSelectedSheet();
                List<EditColumn> doomed = sheet.getColumns().stream().filter(this::isChecked).toList();
                doomed.forEach(this::removeColumn);
                clearChecked();
            }
            default -> {
                // Aucune suppression en attente : rien à faire.
            }
        }
        if (previewOpen && referenceProjectId != null) {
            refreshPreview();
        }
        cancelRemoval();
    }

    public void moveColumn(EditColumn column, int delta) {
        if (published) {
            return;
        }
        move(requireSelectedSheet().getColumns(), column, delta);
    }

    public void selectColumn(EditColumn column) {
        selectedColumn = column;
        selectedColumnHeader = column == null ? null : column.getHeader();
    }

    public boolean isColumnSelected(EditColumn column) {
        return column == selectedColumn;
    }

    // ------------------------------------------------------------------ règles

    public void removeRule(EditRule rule) {
        if (published) {
            return;
        }
        selectedColumn.getRules().remove(rule);
    }

    public void addPart(EditRule rule) {
        if (published) {
            return;
        }
        rule.getParts().add(new EditPart());
    }

    public void addLiteralPart(EditRule rule) {
        if (published) {
            return;
        }
        EditPart part = new EditPart();
        part.setLiteralPart(true);
        part.setLiteral("");
        rule.getParts().add(part);
    }

    public void removePart(EditRule rule, EditPart part) {
        if (published) {
            return;
        }
        rule.getParts().remove(part);
    }

    private static <T> void move(List<T> list, T item, int delta) {
        int from = list.indexOf(item);
        int to = from + delta;
        if (from < 0 || to < 0 || to >= list.size()) {
            return;
        }
        list.remove(from);
        list.add(to, item);
    }

    // ------------------------------------------------------------------ aperçu

    /** Lignes lues par source dans l'aperçu. */
    static final int PREVIEW_ROWS = 20;

    private boolean previewOpen;
    private transient ExportEngine.Preview preview;
    private List<String> previewWarnings = new ArrayList<>();

    /** Ouvre ou ferme l'aperçu ; à l'ouverture, il est calculé sur le modèle en cours d'édition. */
    public void togglePreview() {
        if (previewOpen) {
            closePreview();
        } else {
            refreshPreview();
        }
    }

    public static final String VIEW_MAPPING = "MAPPING";
    public static final String VIEW_PREVIEW = "PREVIEW";

    /** Vue demandée par la bascule Mapping / Aperçu, appliquée par {@link #applyViewMode()}. */
    private String requestedView;

    /** Vue affichée : l'aperçu n'est « ouvert » que s'il a pu être calculé. */
    public String getViewMode() {
        return previewOpen ? VIEW_PREVIEW : VIEW_MAPPING;
    }

    public void setViewMode(String mode) {
        this.requestedView = mode;
    }

    public void applyViewMode() {
        if (VIEW_PREVIEW.equals(requestedView)) {
            refreshPreview();
        } else {
            closePreview();
        }
    }

    public void closePreview() {
        previewOpen = false;
        preview = null;
        previewWarnings = new ArrayList<>();
    }

    /**
     * Calcule l'aperçu sur le projet de référence avec le modèle en cours d'édition (même enregistré ou non) :
     * il passe par les mêmes contrôles que l'enregistrement, sans rien écrire.
     */
    public void refreshPreview() {
        if (model == null) {
            return;
        }
        if (referenceProjectId == null) {
            preview = null;
            previewWarnings = new ArrayList<>();
            previewOpen = true;
            return;
        }
        normalizeFieldKinds();
        try {
            ExportTemplateDefinition definition = ExportTemplateJson.parse(ExportTemplateJson.toJson(model.toPreviewDefinition()));
            preview = exportService.preview(userInfoUser(), definition, referenceProjectId, PREVIEW_ROWS);
            previewWarnings = preview.warnings().stream().map(w -> ExportWarningMessages.of(langBean, w)).toList();
            previewOpen = true;
        } catch (IllegalArgumentException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_INVALID, e.getMessage());
        } catch (ForbiddenOperationException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_FORBIDDEN);
        } catch (NoSuchElementException e) {
            MessageUtils.displayErrorMessage(langBean, ERR_NOT_FOUND);
        }
    }

    /** Aperçu de la feuille sélectionnée ; nul s'il n'est pas ouvert. */
    public ExportEngine.SheetPreview getPreviewOfSelectedSheet() {
        EditSheet selected = getSelectedSheet();
        if (!previewOpen || preview == null || selected == null) {
            return null;
        }
        return preview.sheets().stream().filter(s -> s.name().equals(selected.getName())).findFirst().orElse(null);
    }

    // ------------------------------------------------------------------ fenêtre de source et menus

    /** Popover « Réglages du modèle » et menu « Feuille » ; le nom, la version, le patron et le projet sont gardés pour « Annuler ». */
    private String modelNameBefore;
    private String modelVersionBefore;
    private String modelPatternBefore;
    private Long referenceProjectBefore;

    /** À l'ouverture du popover « Réglages du modèle » : garde les valeurs pour « Annuler ». */
    public void snapshotModelSettings() {
        modelNameBefore = model.getName();
        modelVersionBefore = model.getVersion();
        modelPatternBefore = model.getFileNamePattern();
        referenceProjectBefore = referenceProjectId;
    }

    /** « Annuler » : remet le nom, la version, le patron et le projet de référence tels qu'à l'ouverture. */
    public void cancelModelSettings() {
        model.setName(modelNameBefore);
        model.setVersion(modelVersionBefore);
        model.setFileNamePattern(modelPatternBefore);
        referenceProjectId = referenceProjectBefore;
    }

    /** « Enregistrer » : le nom ne peut pas être vide ; le projet de référence est une donnée locale, écrite tout de suite. */
    public void applyModelSettings() {
        if (published) {
            cancelModelSettings();
            return;
        }
        if (model.getName() == null || model.getName().isBlank()) {
            model.setName(modelNameBefore);
        }
        if (!Objects.equals(referenceProjectId, referenceProjectBefore)) {
            onReferenceProjectChange();
            if (previewOpen) {
                refreshPreview();
            }
        }
    }

    /** Première colonne de tri de la feuille ({@code ""} = aucun tri). */
    public String getSortColumn() {
        EditSheet sheet = getSelectedSheet();
        return sheet == null || sheet.getSortBy().isEmpty() ? "" : sheet.getSortBy().get(0);
    }

    public void setSortColumn(String header) {
        if (published) {
            return;
        }
        EditSheet sheet = requireSelectedSheet();
        sheet.getSortBy().clear();
        if (header != null && !header.isBlank()) {
            sheet.getSortBy().add(header);
        }
    }

    public void duplicateSheet() {
        if (published) {
            return;
        }
        EditSheet copy = ExportTemplateEditModel.copyOf(requireSelectedSheet());
        copy.setName(copy.getName() + langBean.msg("exportTemplates.editor.sheet.copySuffix"));
        model.getSheets().add(model.getSheets().indexOf(getSelectedSheet()) + 1, copy);
        selectedSheetIndex = model.getSheets().indexOf(copy);
        selectedColumn = null;
    }

    public void removeSelectedSheet() {
        if (published) {
            return;
        }
        removeSheet(getSelectedSheet());
    }


    // ------------------------------------------------------------------ sources : puces et fenêtre de choix

    private ExportSourceDialog sourceDialog = new ExportSourceDialog();
    /** Source de la feuille dont on affiche les colonnes non couvertes ; -1 = pas de filtre. */
    private int gapSource = -1;

    private record TableDef(String key, String label, ExportEntityStyle style, ExportSubject subject, EntityKind entity,
                            ExportTechnicalSource technical) {
    }

    /** Tables proposées : le projet, les entités, puis les tables techniques. */
    private List<TableDef> tableDefs() {
        List<TableDef> defs = new ArrayList<>();
        defs.add(new TableDef(ExportSourceDialog.TABLE_PROJECT, langBean.msg("exportTemplates.editor.source.PROJECT"),
                ExportEntityStyle.project(), ExportSubject.PROJECT, null, null));
        for (EntityKind kind : List.of(EntityKind.SPATIAL_UNIT, EntityKind.RECORDING_UNIT, EntityKind.SPECIMEN, EntityKind.PHASE,
                EntityKind.CONTAINER, EntityKind.DOCUMENT, EntityKind.STUDY)) {
            defs.add(new TableDef(kind.name(), langBean.msg(ENTITY_LABEL_PREFIX + kind.name()),
                    ExportEntityStyle.of(kind), ExportSubject.of(kind), kind, null));
        }
        for (ExportTechnicalSource technical : ExportTechnicalSource.values()) {
            defs.add(new TableDef(ExportSourceDialog.TABLE_TECHNICAL_PREFIX + technical.key(),
                    langBean.msg("exportTemplates.editor.technical." + technical.name()),
                    ExportEntityStyle.neutral(), null, null, technical));
        }
        return defs;
    }

    private Optional<TableDef> tableDef(String key) {
        return tableDefs().stream().filter(d -> d.key().equals(key)).findFirst();
    }

    /** Clé de table d'une source ; nulle pour une table du cœur commun, que cette fenêtre ne sait pas modifier. */
    private static String tableKeyOf(EditSource source) {
        return switch (source.getKind()) {
            case ExportTemplateEditModel.KIND_ENTITY -> entityOf(source).map(Enum::name).orElse(null);
            case ExportTemplateEditModel.KIND_TECHNICAL -> source.getTechnicalKey() == null ? null
                    : ExportSourceDialog.TABLE_TECHNICAL_PREFIX + source.getTechnicalKey();
            case ExportTemplateEditModel.KIND_TABLE -> null;
            default -> ExportSourceDialog.TABLE_PROJECT;
        };
    }

    private SourceCounts countsOf(ExportSubject subject) {
        if (referenceProjectId == null || subject == null) {
            return null;
        }
        if (countCache == null) {
            clearCaches();
        }
        try {
            return countCache.computeIfAbsent(subject, s -> exportSourceReader.count(s, referenceProjectId));
        } catch (NoSuchElementException e) {
            return null;
        }
    }

    private Integer technicalCountOf(ExportTechnicalSource technical) {
        if (referenceProjectId == null) {
            return null;
        }
        if (technicalCountCache == null) {
            clearCaches();
        }
        try {
            return technicalCountCache.computeIfAbsent(technical, t -> exportSourceReader.countTechnical(t, referenceProjectId));
        } catch (NoSuchElementException e) {
            return null;
        }
    }

    private static ConceptRef conceptRefOf(String typeKey) {
        String[] p = typeKey.split("\\|", 3);
        return new ConceptRef(p[0], p.length > 1 ? p[1] : "", p.length > 2 ? p[2] : null);
    }

    private static String countKeyOf(String typeKey) {
        return ExportSourceReader.countKey(conceptRefOf(typeKey));
    }

    private String recordsLabel(int n) {
        return langBean.msg("exportTemplates.editor.source.records", String.valueOf(n));
    }

    /** Les sources de la feuille, en puces : table, types, lignes du projet de référence et couverture des colonnes. */
    public List<ExportSourceDialog.Chip> getSourceChips() {
        EditSheet sheet = getSelectedSheet();
        if (sheet == null) {
            return List.of();
        }
        List<ExportSourceDialog.Chip> chips = new ArrayList<>();
        for (int i = 0; i < sheet.getSources().size(); i++) {
            EditSource source = sheet.getSources().get(i);
            String key = tableKeyOf(source);
            Optional<TableDef> def = key == null ? Optional.empty() : tableDef(key);
            ExportEntityStyle style = def.map(TableDef::style).orElse(ExportEntityStyle.neutral());
            int covered = coveredColumns(sheet, i);
            List<String> typeKeys = ExportTemplateEditModel.KIND_ENTITY.equals(source.getKind()) ? source.getTypeKeys() : List.of();
            if (typeKeys.isEmpty()) {
                chips.add(chipOf(sheet, source, i, describe(source), null, style, covered, key != null));
                continue;
            }
            List<Item> items = typeItems(source);
            for (String typeKey : typeKeys) {
                String label = items.stream().filter(it -> it.value().equals(typeKey)).map(Item::label).findFirst().orElse(typeKey);
                chips.add(chipOf(sheet, source, i, label, typeKey, style, covered, key != null));
            }
        }
        return chips;
    }

    private ExportSourceDialog.Chip chipOf(EditSheet sheet, EditSource source, int index, String label, String typeKey,
                                           ExportEntityStyle style, int covered, boolean editable) {
        ExportSourceDialog.Chip chip = new ExportSourceDialog.Chip(source, index, label, typeKey, style);
        chip.setCovered(covered);
        chip.setTotal(sheet.getColumns().size());
        chip.setEditable(editable);
        chip.setGapActive(gapSource == index);
        return chip;
    }

    private int coveredColumns(EditSheet sheet, int sourceIndex) {
        return (int) sheet.getColumns().stream().filter(c -> ruleAt(c, sourceIndex).isPresent()).count();
    }

    /** Pas de source : la recherche et le tableau restent grisés. */
    public boolean isNoSources() {
        EditSheet sheet = getSelectedSheet();
        return sheet == null || sheet.getSources().isEmpty();
    }

    /** Badge de couverture : passe en Mapping et ne garde que les colonnes que la source ne couvre pas (un second clic retire le filtre). */
    public void showGaps(int sourceIndex) {
        closePreview();
        gapSource = gapSource == sourceIndex ? -1 : sourceIndex;
    }

    public void clearGap() {
        gapSource = -1;
    }

    public boolean isGapFilter() {
        EditSheet sheet = getSelectedSheet();
        return sheet != null && gapSource >= 0 && gapSource < sheet.getSources().size();
    }

    public String getGapLabel() {
        EditSheet sheet = getSelectedSheet();
        if (!isGapFilter()) {
            return "";
        }
        EditSource source = sheet.getSources().get(gapSource);
        String types = sourceTypes(source);
        return describe(source) + (types.isBlank() ? "" : " / " + types);
    }

    // ------------------------------------------------------------------ fenêtre « source de donnée »

    /** Ouvre la fenêtre pour une nouvelle source. */
    public void openSourceDialog() {
        if (published) {
            return;
        }
        sourceDialog.reset();
        sourceDialog.setExpanded(null);
    }

    /** Ouvre la fenêtre sur une source existante. */
    public void editSource(EditSource source) {
        if (published) {
            return;
        }
        sourceDialog.reset();
        sourceDialog.setEditIndex(requireSelectedSheet().getSources().indexOf(source));
        String key = tableKeyOf(source);
        if (key == null) {
            return;
        }
        sourceDialog.setTable(key);
        tableDef(key).map(TableDef::entity).ifPresent(kind -> {
            if (source.getTypeKeys().isEmpty()) {
                typeItemsFor(kind, List.of()).forEach(i -> sourceDialog.getTypes().add(i.value()));
            } else {
                sourceDialog.getTypes().addAll(source.getTypeKeys());
            }
        });
        rebuildFieldRows();
    }

    /** « Suivant » : passe au choix des champs de la table choisie. */
    public void goToFieldsStep() {
        if (sourceDialog.isPicked()) {
            sourceDialog.setStep(2);
        }
    }

    public void goToTreeStep() {
        sourceDialog.setStep(1);
    }

    private List<String> typeKeysOf(String tableKey) {
        return tableDef(tableKey).map(TableDef::entity)
                .map(kind -> typeItemsFor(kind, tableKey.equals(sourceDialog.getTable()) ? sourceDialog.getTypes() : List.<String>of()).stream().map(Item::value).toList())
                .orElse(List.of());
    }

    /** L'arbre de la fenêtre : tables dépliables, types à cocher, nombre d'enregistrements du projet de référence. */
    public List<ExportSourceDialog.Table> getSourceTree() {
        String q = sourceDialog.getQuery() == null ? "" : sourceDialog.getQuery().trim().toLowerCase();
        List<ExportSourceDialog.Table> tree = new ArrayList<>();
        for (TableDef def : tableDefs()) {
            sourceTreeNode(def, q).ifPresent(tree::add);
        }
        return tree;
    }

    private Optional<ExportSourceDialog.Table> sourceTreeNode(TableDef def, String q) {
        boolean tableMatch = q.isEmpty() || def.label().toLowerCase().contains(q);
        boolean current = def.key().equals(sourceDialog.getTable());
        List<Item> items = def.entity() == null ? List.of() : typeItemsFor(def.entity(), current ? sourceDialog.getTypes() : List.of());
        SourceCounts counts = countsOf(def.subject());
        List<ExportSourceDialog.Type> types = items.stream()
                .filter(i -> tableMatch || i.label().toLowerCase().contains(q))
                .map(i -> typeNode(i, current, counts))
                .toList();
        if (!tableMatch && types.isEmpty()) {
            return Optional.empty();
        }
        String expandedKey = sourceDialog.getExpanded();
        boolean expanded = !types.isEmpty() && (!q.isEmpty() || def.key().equals(expandedKey) || (expandedKey == null && current));
        return Optional.of(new ExportSourceDialog.Table(def.key(), def.label(), def.style(), totalLabel(def, counts), expanded,
                tableState(current, items), types));
    }

    /** État de la case d'une table : rien si ce n'est pas la table choisie, sinon tout ou une partie de ses types. */
    private String tableState(boolean current, List<Item> items) {
        if (!current) {
            return ExportSourceDialog.STATE_NONE;
        }
        boolean all = items.isEmpty() || sourceDialog.getTypes().containsAll(items.stream().map(Item::value).toList());
        return all ? ExportSourceDialog.STATE_ALL : ExportSourceDialog.STATE_SOME;
    }

    private ExportSourceDialog.Type typeNode(Item item, boolean tablePicked, SourceCounts counts) {
        boolean picked = tablePicked && sourceDialog.getTypes().contains(item.value());
        if (counts == null) {
            return new ExportSourceDialog.Type(item.value(), item.label(), "", false, picked);
        }
        int n = counts.byType().getOrDefault(countKeyOf(item.value()), 0);
        return new ExportSourceDialog.Type(item.value(), item.label(),
                n == 0 ? langBean.msg("exportTemplates.editor.source.empty") : recordsLabel(n), n == 0, picked);
    }

    private String totalLabel(TableDef def, SourceCounts counts) {
        if (def.technical() != null) {
            Integer n = technicalCountOf(def.technical());
            return n == null ? "" : recordsLabel(n);
        }
        return counts == null ? "" : recordsLabel(counts.total());
    }

    public void toggleExpand(ExportSourceDialog.Table table) {
        sourceDialog.setExpanded(table.isExpanded() ? "" : table.getKey());
    }

    /** Case d'une table : tout cocher, ou tout décocher si tout l'est déjà. */
    public void toggleTable(ExportSourceDialog.Table table) {
        if (referenceProjectId != null && !table.isAll() && isTypedTable(table.getKey()) && typeKeysOf(table.getKey()).isEmpty()) {
            // Une table d'entités se choisit par ses types : sans type configuré dans le projet de référence, il n'y a rien à cocher.
            // (Sans projet de référence, les types sont inconnus : le choix est repris au chargement, une fois un projet choisi.)
            return;
        }
        boolean changed = !table.getKey().equals(sourceDialog.getTable());
        if (table.isAll()) {
            sourceDialog.setTable(null);
            sourceDialog.getTypes().clear();
        } else {
            sourceDialog.setTable(table.getKey());
            sourceDialog.setTypes(new java.util.LinkedHashSet<>(typeKeysOf(table.getKey())));
            sourceDialog.setExpanded(table.getKey());
        }
        rebuildFieldRowsIf(changed || sourceDialog.getTable() == null);
    }

    private boolean isTypedTable(String tableKey) {
        return tableDef(tableKey).map(TableDef::entity).isPresent();
    }

    /** Case d'un type : choisir un type d'une autre table remplace le choix (une source = une table). */
    public void toggleType(String tableKey, String typeKey) {
        if (!tableKey.equals(sourceDialog.getTable())) {
            sourceDialog.setTable(tableKey);
            sourceDialog.setTypes(new java.util.LinkedHashSet<>(List.of(typeKey)));
            rebuildFieldRows();
            return;
        }
        if (!sourceDialog.getTypes().remove(typeKey)) {
            sourceDialog.getTypes().add(typeKey);
        }
        if (sourceDialog.getTypes().isEmpty()) {
            sourceDialog.setTable(null);
            rebuildFieldRows();
        }
    }

    private void rebuildFieldRowsIf(boolean rebuild) {
        if (rebuild) {
            rebuildFieldRows();
        }
    }

    /** Un champ que la source peut fournir : sa nature (concept ou colonne), sa clé et son libellé. */
    private record FieldCandidate(String kind, String key, String label) {
    }

    private List<FieldCandidate> candidatesOf(TableDef def) {
        List<FieldCandidate> out = new ArrayList<>();
        if (def.technical() != null) {
            def.technical().valueNames().stream().sorted()
                    .forEach(name -> out.add(new FieldCandidate(ExportTemplateEditModel.FIELD_COLUMN, name, name)));
        } else {
            for (FieldOption o : fieldsOf(def.subject())) {
                out.add(new FieldCandidate(ExportTemplateEditModel.FIELD_CONCEPT, ExportTemplateEditModel.keyOf(o.concept()),
                        o.system() ? langBean.msg(o.label()) : o.label()));
            }
        }
        return out;
    }

    /** Champs de la table choisie, tous décochés ; la colonne cible est celle qui lit déjà ce champ, sinon une nouvelle. */
    private void rebuildFieldRows() {
        List<ExportSourceDialog.FieldRow> rows = new ArrayList<>();
        Optional<TableDef> def = sourceDialog.getTable() == null ? Optional.empty() : tableDef(sourceDialog.getTable());
        if (def.isPresent()) {
            for (FieldCandidate f : candidatesOf(def.get())) {
                rows.add(new ExportSourceDialog.FieldRow(f.kind(), f.key(), f.label(), existingTargetOf(f.kind(), f.key())));
            }
        }
        sourceDialog.setFieldRows(rows);
        sourceDialog.setFieldQuery("");
    }

    private String existingTargetOf(String kind, String key) {
        EditSheet sheet = getSelectedSheet();
        if (sheet == null) {
            return "";
        }
        return sheet.getColumns().stream()
                .filter(c -> c.getRules().stream().anyMatch(r -> ExportTemplateEditModel.RULE_DIRECT.equals(r.getType())
                        && (r.getPath() == null || r.getPath().isEmpty())
                        && kind.equals(r.getField().getKind()) && key.equals(r.getField().getKey())))
                .map(EditColumn::getHeader).findFirst().orElse("");
    }

    /** Champs visibles après la recherche de la fenêtre. */
    public List<ExportSourceDialog.FieldRow> getVisibleFieldRows() {
        String q = sourceDialog.getFieldQuery() == null ? "" : sourceDialog.getFieldQuery().trim().toLowerCase();
        return sourceDialog.getFieldRows().stream()
                .filter(r -> q.isEmpty() || r.getLabel().toLowerCase().contains(q) || r.getKey().toLowerCase().contains(q))
                .toList();
    }

    public boolean isHasFieldRows() {
        return !sourceDialog.getFieldRows().isEmpty();
    }

    public long getCheckedFieldCount() {
        return getVisibleFieldRows().stream().filter(ExportSourceDialog.FieldRow::isChecked).count();
    }

    /** Case globale à trois états : tout, rien, ou une partie des champs visibles. */
    public String getFieldsSelectionState() {
        long checked = getCheckedFieldCount();
        int total = getVisibleFieldRows().size();
        if (checked == 0) {
            return ExportSourceDialog.STATE_NONE;
        }
        return checked == total ? ExportSourceDialog.STATE_ALL : ExportSourceDialog.STATE_SOME;
    }

    public void toggleAllFields() {
        boolean all = ExportSourceDialog.STATE_ALL.equals(getFieldsSelectionState());
        getVisibleFieldRows().forEach(r -> r.setChecked(!all));
    }

    /** Colonnes cibles possibles d'un champ : une nouvelle colonne, ou une colonne de la feuille. */
    public List<Item> getTargetColumnItems() {
        List<Item> items = new ArrayList<>();
        items.add(new Item(langBean.msg("exportTemplates.editor.source.newColumn"), ""));
        EditSheet sheet = getSelectedSheet();
        if (sheet != null) {
            sheet.getColumns().forEach(c -> items.add(new Item(c.getHeader(), c.getHeader())));
        }
        return items;
    }

    public boolean isSourceDialogConfirmable() {
        return sourceDialog.isPicked();
    }

    /** « Ajouter » / « Enregistrer » : crée ou met à jour la source, puis crée les colonnes des seuls champs cochés. */
    public void confirmSourceDialog() {
        if (published || !sourceDialog.isPicked()) {
            return;
        }
        EditSheet sheet = requireSelectedSheet();
        int index = sourceDialog.getEditIndex();
        EditSource source;
        if (index >= 0 && index < sheet.getSources().size()) {
            source = sheet.getSources().get(index);
        } else {
            source = new EditSource();
            sheet.getSources().add(source);
            index = sheet.getSources().size() - 1;
        }
        applyTable(source);
        importFields(sheet, index);
        normalizeTargets();
        sourceDialog.reset();
        selectedColumn = null;
        if (previewOpen && referenceProjectId != null) {
            refreshPreview();
        }
    }

    private void applyTable(EditSource source) {
        String key = sourceDialog.getTable();
        source.getTypeKeys().clear();
        source.setEntity(null);
        source.setTechnicalKey(null);
        if (ExportSourceDialog.TABLE_PROJECT.equals(key)) {
            source.setKind(ExportTemplateEditModel.KIND_PROJECT);
        } else if (key.startsWith(ExportSourceDialog.TABLE_TECHNICAL_PREFIX)) {
            source.setKind(ExportTemplateEditModel.KIND_TECHNICAL);
            source.setTechnicalKey(key.substring(ExportSourceDialog.TABLE_TECHNICAL_PREFIX.length()));
        } else {
            source.setKind(ExportTemplateEditModel.KIND_ENTITY);
            source.setEntity(key);
            // La source se règle toujours par type : la case d'une table n'est que le raccourci « tous ses types »,
            // et une table d'entités n'est jamais prise sans type.
            source.getTypeKeys().addAll(sourceDialog.getTypes().isEmpty() ? typeKeysOf(key) : sourceDialog.getTypes());
        }
    }

    private void importFields(EditSheet sheet, int sourceIndex) {
        sourceDialog.getFieldRows().stream().filter(ExportSourceDialog.FieldRow::isChecked)
                .forEach(row -> importField(sheet, sourceIndex, row));
    }

    private void importField(EditSheet sheet, int sourceIndex, ExportSourceDialog.FieldRow row) {
        Optional<EditColumn> existing = row.getTarget() == null || row.getTarget().isEmpty() ? Optional.empty()
                : sheet.getColumns().stream().filter(c -> row.getTarget().equals(c.getHeader())).findFirst();
        EditColumn column = existing.orElseGet(() -> newColumn(sheet, row.getLabel()));
        if (ruleAt(column, sourceIndex).isPresent()) {
            return;
        }
        EditRule rule = new EditRule();
        rule.setType(ExportTemplateEditModel.RULE_DIRECT);
        rule.setSources(new ArrayList<>(List.of(String.valueOf(sourceIndex))));
        rule.getField().setKind(row.getKind());
        rule.getField().setKey(row.getKey());
        column.getRules().add(rule);
    }

    private EditColumn newColumn(EditSheet sheet, String wanted) {
        String header = wanted;
        int n = 2;
        while (headerTaken(sheet, header)) {
            header = wanted + " " + n++;
        }
        EditColumn column = new EditColumn();
        column.setHeader(header);
        sheet.getColumns().add(column);
        return column;
    }

    private static boolean headerTaken(EditSheet sheet, String header) {
        return sheet.getColumns().stream().anyMatch(c -> header.equals(c.getHeader()));
    }


    // ------------------------------------------------------------------ recherche commune aux deux modes

    private String needle() {
        return columnSearch == null ? "" : columnSearch.trim().toLowerCase();
    }

    /** Texte cherché pour une colonne : son nom, ses champs, les tables de ses sources et ses constantes. */
    private String haystack(EditSheet sheet, EditColumn column) {
        StringBuilder text = new StringBuilder(column.getHeader() == null ? "" : column.getHeader());
        for (EditRule rule : column.getRules()) {
            appendRuleText(text, sheet, rule);
        }
        return text.toString().toLowerCase();
    }

    private void appendRuleText(StringBuilder text, EditSheet sheet, EditRule rule) {
        text.append(' ').append(describeRule(rule));
        if (rule.getField() != null && rule.getField().getKey() != null) {
            text.append(' ').append(rule.getField().getKey());
        }
        if (rule.getConstantValue() != null) {
            text.append(' ').append(rule.getConstantValue());
        }
        for (EditPart part : rule.getParts()) {
            text.append(' ').append(Objects.toString(part.getLabel(), ""))
                    .append(' ').append(Objects.toString(part.getLiteral(), ""))
                    .append(' ').append(part.isLiteralPart() ? "" : choiceLabel(rule.getSources(), part.getFieldChoice()));
        }
        ruleSourceIndexes(sheet, rule).forEach(i -> text.append(' ').append(describe(sheet.getSources().get(i))));
    }

    private static List<Integer> ruleSourceIndexes(EditSheet sheet, EditRule rule) {
        if (rule.getSources().isEmpty()) {
            return java.util.stream.IntStream.range(0, sheet.getSources().size()).boxed().toList();
        }
        return rule.getSources().stream().map(ExportTemplateEditorBean::srcIndex).filter(i -> i < sheet.getSources().size()).distinct().toList();
    }

    /** Une ligne du menu de suggestions de la recherche. */
    public record Suggestion(String label, String sub, EditColumn column, String fieldKind, String fieldKey) implements Serializable {
        // EL 5 (Tomcat 10) ne lit pas les accesseurs de record : getters explicites
        public String getLabel() { return label; }
        public String getSub() { return sub; }
    }

    private static final int SUGGEST_COLUMNS = 5;
    private static final int SUGGEST_FIELDS = 6;

    /** Colonnes dont le nom correspond (les premières, tant que rien n'est tapé). */
    public List<Suggestion> getSuggestedColumns() {
        EditSheet sheet = getSelectedSheet();
        String needle = needle();
        if (sheet == null) {
            return List.of();
        }
        return sheet.getColumns().stream()
                .filter(c -> needle.isEmpty() || (c.getHeader() != null && c.getHeader().toLowerCase().contains(needle)))
                .limit(SUGGEST_COLUMNS)
                .map(c -> new Suggestion(c.getHeader(), mappingSummary(c), c, null, null))
                .toList();
    }

    /** Colonnes dont le nom ne correspond pas mais qui sont mappées sur le champ (ou la table, ou la constante) cherché. */
    public List<Suggestion> getSuggestedMappedColumns() {
        EditSheet sheet = getSelectedSheet();
        String needle = needle();
        if (sheet == null || needle.isEmpty()) {
            return List.of();
        }
        return sheet.getColumns().stream()
                .filter(c -> c.getHeader() == null || !c.getHeader().toLowerCase().contains(needle))
                .filter(c -> haystack(sheet, c).contains(needle))
                .limit(SUGGEST_COLUMNS)
                .map(c -> new Suggestion(c.getHeader(), "← " + mappingSummary(c), c, null, null))
                .toList();
    }

    private String mappingSummary(EditColumn column) {
        String text = mappingText(column);
        return text.isEmpty() ? langBean.msg("exportTemplates.editor.status.NONE") : text;
    }

    /** Champs des sources de la feuille à partir desquels créer une colonne mappée en direct. */
    public List<Suggestion> getSuggestedFields() {
        EditSheet sheet = getSelectedSheet();
        if (published || sheet == null) {
            return List.of();
        }
        String needle = needle();
        Map<String, Suggestion> found = new java.util.LinkedHashMap<>();
        for (EditSource source : sheet.getSources()) {
            String key = tableKeyOf(source);
            Optional<TableDef> def = key == null ? Optional.empty() : tableDef(key);
            def.ifPresent(d -> candidatesOf(d).stream()
                    .filter(f -> needle.isEmpty() || f.label().toLowerCase().contains(needle) || f.key().toLowerCase().contains(needle))
                    .forEach(f -> found.putIfAbsent(f.kind() + "\u0000" + f.key(), new Suggestion(f.label(), d.label(), null, f.kind(), f.key()))));
        }
        return found.values().stream().limit(SUGGEST_FIELDS).toList();
    }

    /** Un résultat de la recherche (liste standard groupée) : une colonne à ouvrir, ou un champ dont créer une colonne. */
    public record SearchHit(String group, String text, int columnIndex, String fieldKind, String fieldKey, String label) implements Serializable {
        public String getGroup() { return group; }
        public String getText() { return text; }

        private static final String SEP = "\u2016"; // printable: a control character is not valid in the XML ajax response

        public String encoded() {
            return String.join(SEP, group, text, String.valueOf(columnIndex), fieldKind == null ? "" : fieldKind,
                    fieldKey == null ? "" : fieldKey, label);
        }

        /** Nulle si la valeur n'est pas un résultat encodé (texte tapé librement). */
        public static SearchHit decode(String value) {
            if (value == null) {
                return null;
            }
            String[] p = value.split(SEP, -1);
            if (p.length != 6) {
                return null;
            }
            return new SearchHit(p[0], p[1], Integer.parseInt(p[2]), p[3].isEmpty() ? null : p[3], p[4].isEmpty() ? null : p[4], p[5]);
        }
    }

    /** Incrémenté à chaque choix dans la recherche : la page défile alors vers la colonne même si elle était déjà ouverte. */
    private int scrollTick;

    /** Résultat choisi dans la recherche ; l'action est faite aussitôt puis la valeur est vidée. */
    private SearchHit searchPick;

    public SearchHit getSearchPick() {
        return null;
    }

    public void setSearchPick(SearchHit hit) {
        this.searchPick = hit;
    }

    /** Résultats de la recherche : colonnes, colonnes mappées sur le texte cherché, puis champs pour créer un mapping. */
    public List<SearchHit> completeSearch(String query) {
        // La recherche ne filtre pas la liste : le texte tapé ne sert qu'à construire les suggestions.
        String previous = columnSearch;
        columnSearch = query == null ? "" : query;
        try {
            return searchHits();
        } finally {
            columnSearch = previous;
        }
    }

    private List<SearchHit> searchHits() {
        EditSheet sheet = getSelectedSheet();
        List<SearchHit> hits = new ArrayList<>();
        String columns = langBean.msg("exportTemplates.editor.suggest.columns");
        String mapped = langBean.msg("exportTemplates.editor.suggest.mapped");
        String fields = langBean.msg("exportTemplates.editor.suggest.fields");
        for (Suggestion sg : getSuggestedColumns()) {
            hits.add(new SearchHit(columns, sg.label() + " · " + sg.sub(), sheet.getColumns().indexOf(sg.column()), null, null, sg.label()));
        }
        for (Suggestion sg : getSuggestedMappedColumns()) {
            hits.add(new SearchHit(mapped, sg.label() + " · " + sg.sub(), sheet.getColumns().indexOf(sg.column()), null, null, sg.label()));
        }
        for (Suggestion sg : getSuggestedFields()) {
            hits.add(new SearchHit(fields, sg.label() + " · " + sg.sub(), -1, sg.fieldKind(), sg.fieldKey(), sg.label()));
        }
        return hits;
    }

    /** Choix d'un résultat : ouvre la colonne, ou crée une colonne mappée sur le champ. */
    public void onSearchPick() {
        SearchHit hit = searchPick;
        searchPick = null;
        scrollTick++;
        EditSheet sheet = getSelectedSheet();
        if (hit == null || sheet == null) {
            return;
        }
        if (hit.columnIndex() >= 0 && hit.columnIndex() < sheet.getColumns().size()) {
            columnSearch = "";
            selectColumn(sheet.getColumns().get(hit.columnIndex()));
        } else if (hit.fieldKind() != null) {
            createFromSuggestedField(new Suggestion(hit.label(), "", null, hit.fieldKind(), hit.fieldKey()));
        }
    }

    public boolean isNoSuggestion() {
        return getSuggestedColumns().isEmpty() && getSuggestedMappedColumns().isEmpty() && getSuggestedFields().isEmpty();
    }

    /** Choix d'une colonne dans le menu : elle est sélectionnée et son détail s'ouvre. */
    public void pickSuggestedColumn(Suggestion suggestion) {
        selectColumn(suggestion.column());
    }

    /** « + Nouveau » : crée une colonne nommée comme le champ, mappée en direct sur les sources qui le fournissent. */
    public void createFromSuggestedField(Suggestion suggestion) {
        EditSheet sheet = getSelectedSheet();
        if (published || sheet == null) {
            return;
        }
        List<String> sources = new ArrayList<>();
        for (int i = 0; i < sheet.getSources().size(); i++) {
            String key = tableKeyOf(sheet.getSources().get(i));
            Optional<TableDef> def = key == null ? Optional.empty() : tableDef(key);
            if (def.isPresent() && candidatesOf(def.get()).stream()
                    .anyMatch(f -> f.kind().equals(suggestion.fieldKind()) && f.key().equals(suggestion.fieldKey()))) {
                sources.add(String.valueOf(i));
            }
        }
        EditColumn column = newColumn(sheet, suggestion.label());
        EditRule rule = new EditRule();
        rule.setType(ExportTemplateEditModel.RULE_DIRECT);
        rule.setSources(sources);
        rule.getField().setKind(suggestion.fieldKind());
        rule.getField().setKey(suggestion.fieldKey());
        column.getRules().add(rule);
        columnSearch = "";
        columnFilter = FILTER_ALL;
        gapSource = -1;
        selectColumn(column);
        if (previewOpen && referenceProjectId != null) {
            refreshPreview();
        }
    }

    /** Positions, dans la feuille, des colonnes que la recherche et les filtres laissent visibles (pour l'aperçu). */
    public List<Integer> getPreviewColumnIndexes() {
        EditSheet sheet = getSelectedSheet();
        return sheet == null ? List.of() : getVisibleColumns().stream().map(c -> sheet.getColumns().indexOf(c)).toList();
    }

    /** Nom de la colonne tel que saisi dans le modèle : il s'affiche même si l'aperçu est périmé ou la colonne pas encore mappée. */
    public String previewHeader(int index) {
        EditSheet sheet = getSelectedSheet();
        if (sheet == null || index < 0 || index >= sheet.getColumns().size()) {
            return "";
        }
        String header = sheet.getColumns().get(index).getHeader();
        return header == null ? "" : header;
    }

    /** Champ mappé de la colonne, affiché sous son nom dans l'en-tête de l'aperçu (vide tant qu'aucun mapping n'est défini). */
    public String previewFieldText(int index) {
        EditSheet sheet = getSelectedSheet();
        if (sheet == null || index < 0 || index >= sheet.getColumns().size()) {
            return "";
        }
        EditColumn column = sheet.getColumns().get(index);
        return previewColumnStatus(index).equals("NONE") ? "" : mappingSummary(column);
    }

    /** Statut (OK, CHECK, NONE) de la colonne à cette position, pour le chip d'alerte de l'en-tête de l'aperçu. */
    public String previewColumnStatus(int index) {
        EditSheet sheet = getSelectedSheet();
        if (sheet == null || index < 0 || index >= sheet.getColumns().size()) {
            return "OK";
        }
        EditColumn column = sheet.getColumns().get(index);
        String status = columnStatus(column);
        // un mapping sans champ choisi (« ? ») compte comme non défini
        return !"NONE".equals(status) && mappingText(column).contains("?") ? "NONE" : status;
    }

    public String previewCell(List<String> row, int index) {
        return row == null || index < 0 || index >= row.size() || row.get(index) == null ? "" : row.get(index);
    }


    // ------------------------------------------------------------------ panneau de détail (commun aux deux modes)

    /** Le panneau est toujours là en mode Mapping ; en mode Aperçu, il s'ouvre avec une colonne et se ferme avec ✕. */
    public boolean isDetailVisible() {
        return !previewOpen || selectedColumn != null;
    }

    public void closeDetail() {
        selectColumn(null);
    }

    /** Clic sur un en-tête ou une cellule de l'aperçu : la colonne (position dans la feuille, paramètre {@code ix}) est sélectionnée. */
    public void selectColumnAt() {
        EditSheet sheet = getSelectedSheet();
        String ix = jakarta.faces.context.FacesContext.getCurrentInstance().getExternalContext().getRequestParameterMap().get("ix");
        if (sheet == null || ix == null) {
            return;
        }
        try {
            int at = Integer.parseInt(ix);
            if (at >= 0 && at < sheet.getColumns().size()) {
                selectColumn(sheet.getColumns().get(at));
            }
        } catch (NumberFormatException e) {
            log.debug("Ignoring column index '{}'", ix);
        }
    }

    /** Largeur de la zone du nom de colonne, qui suit le nom pour que le badge d'état reste collé derrière. */
    public String nameWidth(EditColumn column) {
        int length = column == null || column.getHeader() == null ? 0 : column.getHeader().length();
        return Math.max(6, length + 2) + "ch";
    }

    /** Pastille (icône et famille de couleur) de la table d'une source, pour ses puces dans le panneau. */
    public ExportEntityStyle entityStyleOf(EditSource source) {
        String key = tableKeyOf(source);
        return key == null ? ExportEntityStyle.neutral() : tableDef(key).map(TableDef::style).orElse(ExportEntityStyle.neutral());
    }

    /** Champ proposé par la saisie d'un mapping : libellé, choix ({@code chemin::clé::propriété}) et « relation » si le chemin traverse une jointure. */
    public record FieldSuggestion(String label, String choice, boolean relation) implements Serializable {

        public String getLabel() { return label; }
        public String getChoice() { return choice; }
        public boolean isRelation() { return relation; }

        private static final String SEPARATOR = "@@@";

        /** Valeur envoyée par le navigateur : le choix, puis le libellé à réafficher. */
        public String encoded() {
            return choice + SEPARATOR + label;
        }

        public static FieldSuggestion decode(String value) {
            if (value == null || value.isBlank()) {
                return null;
            }
            int at = value.indexOf(SEPARATOR);
            String choice = at < 0 ? value : value.substring(0, at);
            String label = at < 0 ? value : value.substring(at + SEPARATOR.length());
            return new FieldSuggestion(label, choice, !ExportTemplateEditModel.splitChoice(choice)[0].isEmpty());
        }
    }

    private static final int MAX_FIELD_SUGGESTIONS = 60;

    /**
     * Valeur de la saisie de champ d'une règle ({@code fieldItems[rule]}) : lue avec son libellé, écrite en changeant le choix de la règle.
     * Une saisie vidée retire le champ.
     */
    public Map<Object, FieldSuggestion> getFieldItems() {
        return new java.util.AbstractMap<>() {
            @Override
            public FieldSuggestion get(Object key) {
                if (!(key instanceof EditRule rule) || rule.getFieldChoice().isBlank()) {
                    return null;
                }
                return new FieldSuggestion(choiceLabel(rule.getSources(), rule.getFieldChoice()), rule.getFieldChoice(),
                        !ExportTemplateEditModel.splitChoice(rule.getFieldChoice())[0].isEmpty());
            }

            @Override
            public FieldSuggestion put(Object key, FieldSuggestion value) {
                if (published || !(key instanceof EditRule rule)) {
                    return null;
                }
                rule.setFieldChoice(value == null ? "" : value.choice());
                return value;
            }

            @Override
            public java.util.Set<Entry<Object, FieldSuggestion>> entrySet() {
                return java.util.Set.of();
            }
        };
    }

    /** Suggestions de champs pour une règle (attribut {@code rule} du composant), par libellé ou par clé. */
    public List<FieldSuggestion> completeField(String query) {
        jakarta.faces.component.UIComponent component = jakarta.faces.component.UIComponent
                .getCurrentComponent(jakarta.faces.context.FacesContext.getCurrentInstance());
        Object rule = component == null ? null : component.getAttributes().get("rule");
        if (!(rule instanceof EditRule editRule)) {
            return List.of();
        }
        String needle = query == null ? "" : query.trim().toLowerCase();
        List<FieldSuggestion> out = new ArrayList<>();
        for (SelectItem item : fieldChoices(editRule)) {
            if (item instanceof SelectItemGroup group) {
                for (SelectItem child : group.getSelectItems()) {
                    addSuggestion(out, child, needle);
                }
            } else {
                addSuggestion(out, item, needle);
            }
        }
        return out.size() > MAX_FIELD_SUGGESTIONS ? out.subList(0, MAX_FIELD_SUGGESTIONS) : out;
    }

    private static void addSuggestion(List<FieldSuggestion> out, SelectItem item, String needle) {
        String choice = String.valueOf(item.getValue());
        if (choice.isBlank()) {
            return;
        }
        boolean relation = !ExportTemplateEditModel.splitChoice(choice)[0].isEmpty();
        String label = item.getLabel();
        if (needle.isEmpty() || label.toLowerCase().contains(needle) || choice.toLowerCase().contains(needle)) {
            out.add(new FieldSuggestion(label, choice, relation));
        }
    }

    // ------------------------------------------------------------------ liste des colonnes

    public static final String FILTER_ALL = "ALL";
    public static final String FILTER_MAPPED = "MAPPED";
    public static final String FILTER_CHECK = "CHECK";
    private static final String ERROR_FORBIDDEN = "common.error.forbidden";
    private static final String CONFIRM_COLUMN = "COLUMN";
    private static final String CONFIRM_SHEET = "SHEET";
    private static final String CONFIRM_BATCH = "BATCH";
    private static final String ENTITY_LABEL_PREFIX = "exportTemplates.editor.entity.";
    private static final String ERROR_INVALID = "exportTemplates.editor.error.invalid";

    private String columnFilter = FILTER_ALL;
    private String columnSearch = "";

    public void selectColumnFilter(String filter) {
        columnFilter = filter;
    }

    /** Règle qui produit la valeur de la colonne pour la source donnée (une règle sans source vaut pour toutes). */
    public Optional<EditRule> ruleAt(EditColumn column, int sourceIndex) {
        return column.getRules().stream()
                .filter(r -> r.getSources().isEmpty() || r.getSources().stream().anyMatch(t -> srcIndex(t) == sourceIndex))
                .findFirst();
    }

    /** Colonne mappée : au moins une règle. */
    public boolean isMapped(EditColumn column) {
        return !column.getRules().isEmpty();
    }

    /** À vérifier : une source de la feuille n'a aucun mapping pour cette colonne. */
    public boolean needsCheck(EditColumn column) {
        EditSheet sheet = getSelectedSheet();
        for (int i = 0; sheet != null && i < sheet.getSources().size(); i++) {
            if (ruleAt(column, i).isEmpty()) {
                return true;
            }
        }
        return sheet == null || sheet.getSources().isEmpty();
    }

    /** Colonnes de la feuille après recherche et filtre. */
    public List<EditColumn> getVisibleColumns() {
        EditSheet sheet = getSelectedSheet();
        if (sheet == null) {
            return List.of();
        }
        String needle = needle();
        return sheet.getColumns().stream()
                .filter(c -> needle.isEmpty() || haystack(sheet, c).contains(needle))
                .filter(c -> gapSource < 0 || ruleAt(c, gapSource).isEmpty())
                .filter(c -> switch (columnFilter == null || published ? FILTER_ALL : columnFilter) {
                    case FILTER_MAPPED -> isMapped(c);
                    case FILTER_CHECK -> needsCheck(c);
                    default -> true;
                })
                .toList();
    }

    public long getMappedColumnCount() {
        EditSheet sheet = getSelectedSheet();
        return sheet == null ? 0 : sheet.getColumns().stream().filter(this::isMapped).count();
    }

    /** Statut d'une colonne : OK (mappée pour chaque source), CHECK (mappée en partie) ou NONE. */
    public String columnStatus(EditColumn column) {
        if (!isMapped(column)) {
            return "NONE";
        }
        return needsCheck(column) ? FILTER_CHECK : "OK";
    }

    /** Texte de mapping d'une ligne : le champ, ou le nombre de mappings s'il y en a plusieurs ; vide si non mappée. */
    public String mappingText(EditColumn column) {
        if (column.getRules().size() > 1) {
            return langBean.msg("exportTemplates.editor.mappings.count", column.getRules().size());
        }
        return column.getRules().isEmpty() ? "" : describeRule(column.getRules().get(0));
    }

    /** Première valeur non vide de la colonne, dans l'aperçu ouvert ou dans l'échantillon ; vide si le projet de référence ne donne rien. */
    public String previewValue(EditColumn column) {
        ExportEngine.SheetPreview sp = previewOpen ? getPreviewOfSelectedSheet() : sampleOfSelectedSheet();
        EditSheet sheet = getSelectedSheet();
        if (sp == null || sheet == null) {
            return "";
        }
        int at = sheet.getColumns().indexOf(column);
        for (List<String> row : sp.rows()) {
            if (at >= 0 && at < row.size() && row.get(at) != null && !row.get(at).isBlank()) {
                return row.get(at);
            }
        }
        return "";
    }

    /** Lignes lues par source pour l'échantillon de la liste. */
    private static final int SAMPLE_ROWS = 3;
    private static final String SAMPLE_DONE = "xe.sample.done";

    private transient ExportEngine.Preview sample;
    private transient String sampleKey;

    private ExportEngine.SheetPreview sampleOfSelectedSheet() {
        EditSheet selected = getSelectedSheet();
        ExportEngine.Preview current = sample();
        if (current == null || selected == null) {
            return null;
        }
        return current.sheets().stream().filter(s -> s.name().equals(selected.getName())).findFirst().orElse(null);
    }

    /**
     * Échantillon de valeurs pour la colonne « Aperçu » de la liste quand l'aperçu complet est fermé. Il est
     * recalculé quand le modèle change (comparaison du JSON), au plus une fois par requête, et reste nul si le
     * modèle en cours n'est pas valide ou si le projet de référence manque.
     */
    private ExportEngine.Preview sample() {
        if (model == null || referenceProjectId == null || isNoSources()) {
            return null;
        }
        jakarta.faces.context.FacesContext faces = jakarta.faces.context.FacesContext.getCurrentInstance();
        if (faces != null && faces.getAttributes().containsKey(SAMPLE_DONE)) {
            return sample;
        }
        try {
            normalizeFieldKinds();
            ExportTemplateDefinition definition = ExportTemplateJson.parse(ExportTemplateJson.toJson(model.toPreviewDefinition()));
            String key = referenceProjectId + ExportTemplateJson.toJson(definition);
            if (!key.equals(sampleKey)) {
                sample = exportService.preview(userInfoUser(), definition, referenceProjectId, SAMPLE_ROWS);
                sampleKey = key;
            }
        } catch (RuntimeException e) {
            // Modèle en cours d'édition invalide, projet disparu, droit manquant : pas d'échantillon.
            log.debug("No sample for the column list: {}", e.getMessage());
            sample = null;
            sampleKey = null;
        }
        if (faces != null) {
            faces.getAttributes().put(SAMPLE_DONE, Boolean.TRUE);
        }
        return sample;
    }

    /** Position, dans les colonnes de la feuille, de la colonne sélectionnée (-1 si aucune), pour surligner l'aperçu. */
    public int getPreviewSelectedIndex() {
        EditSheet sheet = getSelectedSheet();
        return sheet == null || selectedColumn == null ? -1 : sheet.getColumns().indexOf(selectedColumn);
    }

    /** Ajoute une colonne sans mapping, au nom générique « colonne_n », et l'ouvre dans le volet de détail. */
    public void addColumn() {
        if (published) {
            return;
        }
        EditSheet sheet = requireSelectedSheet();
        int n = sheet.getColumns().size() + 1;
        while (headerTaken(sheet, "colonne_" + n)) {
            n++;
        }
        EditColumn column = new EditColumn();
        column.setHeader("colonne_" + n);
        sheet.getColumns().add(column);
        selectColumn(column);
    }

    /** Le nom de la colonne sélectionnée a changé : l'ordre de tri de la feuille suit. */
    public void onColumnRenamed() {
        if (published) {
            return;
        }
        EditSheet sheet = getSelectedSheet();
        if (sheet != null && selectedColumn != null && selectedColumnHeader != null) {
            sheet.getSortBy().replaceAll(h -> h.equals(selectedColumnHeader) ? selectedColumn.getHeader() : h);
            selectedColumnHeader = selectedColumn.getHeader();
        }
    }

    // ------------------------------------------------------------------ mappings de la colonne sélectionnée

    public static final String TYPE_DIRECT = ExportTemplateEditModel.RULE_DIRECT;
    public static final String TYPE_CONSTANT = ExportTemplateEditModel.RULE_CONSTANT;
    public static final String TYPE_CONCAT = ExportTemplateEditModel.RULE_CONCAT;

    /** Ajoute un mapping à la colonne sélectionnée ; il vise d'abord les sources qui n'en ont pas encore. */
    public void addRuleToSelected() {
        if (published) {
            return;
        }
        EditRule rule = new EditRule();
        List<String> open = unassignedIndexes(selectedColumn);
        rule.setSources(open.size() == requireSelectedSheet().getSources().size() ? new ArrayList<>() : new ArrayList<>(open));
        selectedColumn.getRules().add(rule);
    }

    /** Ensemble « liste des champs + détail du mapping » : déplié par défaut, repliable. */
    private boolean paneOpen = true;

    public void togglePane() {
        paneOpen = !paneOpen;
    }

    /** Section « Mappings » du détail : dépliée par défaut, repliable. */
    private boolean mappingsOpen = true;

    public void toggleMappings() {
        mappingsOpen = !mappingsOpen;
    }

    public void setRuleType(EditRule rule, String type) {
        if (published) {
            return;
        }
        rule.setType(type);
    }

    public boolean ruleCovers(EditRule rule, int sourceIndex) {
        return rule.getSources().isEmpty() || rule.getSources().stream().anyMatch(t -> srcIndex(t) == sourceIndex);
    }

    /** Cible ou retire une source pour un mapping (une règle sans source visait toutes les sources). */
    public void toggleRuleSource(EditRule rule, int sourceIndex) {
        if (published) {
            return;
        }
        List<String> now = new ArrayList<>();
        if (rule.getSources().isEmpty()) {
            for (int i = 0; i < requireSelectedSheet().getSources().size(); i++) {
                now.add(String.valueOf(i));
            }
        } else {
            now.addAll(rule.getSources());
        }
        String index = String.valueOf(sourceIndex);
        if (!now.remove(index)) {
            now.add(index);
        }
        now.sort(Comparator.comparingInt(ExportTemplateEditorBean::srcIndex));
        rule.setSources(now);
    }

    private List<String> unassignedIndexes(EditColumn column) {
        EditSheet sheet = getSelectedSheet();
        List<String> out = new ArrayList<>();
        for (int i = 0; sheet != null && i < sheet.getSources().size(); i++) {
            if (ruleAt(column, i).isEmpty()) {
                out.add(String.valueOf(i));
            }
        }
        return out;
    }

    /** Libellés des sources de la feuille sans mapping pour la colonne (vide si toutes en ont un). */
    public String unassignedSources(EditColumn column) {
        if (column == null || column.getRules().isEmpty()) {
            return "";
        }
        EditSheet sheet = getSelectedSheet();
        return unassignedIndexes(column).stream()
                .map(i -> sourceLabel(sheet.getSources().get(Integer.parseInt(i))))
                .reduce((a, b) -> a + ", " + b).orElse("");
    }

    /**
     * Exemple d'un mapping : la valeur réelle de la colonne quand elle n'a que ce mapping et que le projet de référence en
     * donne une, sinon un texte construit à partir du mapping avec des valeurs fictives pour les champs.
     */
    public String rulePreview(EditRule rule) {
        if (selectedColumn == null || rule == null) {
            return "";
        }
        if (selectedColumn.getRules().size() == 1) {
            String real = previewValue(selectedColumn);
            if (!real.isBlank()) {
                return real;
            }
        }
        return switch (rule.getType()) {
            case ExportTemplateEditModel.RULE_CONSTANT -> rule.getConstantValue() == null ? "" : rule.getConstantValue();
            case ExportTemplateEditModel.RULE_CONCAT -> concatPlaceholder(rule);
            default -> placeholderOf(rule.getSources(), rule.getFieldChoice());
        };
    }

    private String concatPlaceholder(EditRule rule) {
        String separator = rule.getSeparator() == null ? "" : rule.getSeparator();
        String labelSeparator = rule.getLabelSeparator() == null ? "" : rule.getLabelSeparator();
        List<String> pieces = new ArrayList<>();
        for (var part : rule.getParts()) {
            String value;
            if (part.isLiteralPart()) {
                value = part.getLiteral() == null ? "" : part.getLiteral();
            } else {
                value = placeholderOf(rule.getSources(), part.getFieldChoice());
            }
            String label = part.getLabel() == null ? "" : part.getLabel().trim();
            pieces.add(label.isEmpty() ? value : label + labelSeparator + value);
        }
        return String.join(separator, pieces);
    }

    /** Nature de la valeur de chaque choix de champ rencontré, pour fabriquer une valeur d'exemple. */
    private transient java.util.Map<String, ExportFieldResolver.SampleKind> choiceKinds = new java.util.HashMap<>();

    /** Valeur inventée pour un champ sans valeur d'exemple : un nombre, une date, « Oui » ou un texte selon son type. */
    private String placeholderOf(List<String> sourceChoices, String choice) {
        String label = choiceLabel(sourceChoices, choice);
        if ("?".equals(label)) {
            return langBean.msg("exportTemplates.editor.sample.text");
        }
        ExportFieldResolver.SampleKind kind = choiceKinds == null ? ExportFieldResolver.SampleKind.TEXT
                : choiceKinds.getOrDefault(choice, ExportFieldResolver.SampleKind.TEXT);
        return switch (kind) {
            case INTEGER -> "123";
            case DECIMAL -> "12.5";
            case DATE -> "2024-01-15";
            case BOOLEAN -> langBean.msg("exportTemplates.editor.sample.true");
            default -> langBean.msg("exportTemplates.editor.sample.text");
        };
    }

    /** Vrai si la règle lit une personne : son écriture se règle alors. */
    public boolean isPersonRule(EditRule rule) {
        return reads(rule, ExportFieldResolver.SampleKind.PERSON);
    }

    /** Vrai si la règle lit un booléen : sa table de correspondance se remplit alors. */
    public boolean isBooleanRule(EditRule rule) {
        return reads(rule, ExportFieldResolver.SampleKind.BOOLEAN);
    }

    private boolean reads(EditRule rule, ExportFieldResolver.SampleKind kind) {
        String choice = rule.getFieldChoice();
        // La nature des champs est relevée en listant les choix.
        fieldChoices(rule);
        return choiceKinds != null && choiceKinds.get(choice) == kind;
    }

    private String describeRule(EditRule rule) {
        return switch (rule.getType()) {
            case ExportTemplateEditModel.RULE_CONSTANT -> "\"" + (rule.getConstantValue() == null ? "" : rule.getConstantValue()) + "\"";
            case ExportTemplateEditModel.RULE_CONCAT -> langBean.msg("exportTemplates.editor.cell.concat", rule.getParts().size());
            default -> choiceLabel(rule.getSources(), rule.getFieldChoice());
        };
    }

    /** Libellé d'une source : « Table · types » pour une entité, sinon le libellé de sa nature. */
    public String sourceLabel(EditSource source) {
        return describe(source);
    }

    /** Libellé d'une source dans les puces d'une règle : ses types s'il y en a un filtre, sinon sa table. */
    public String sourceChipLabel(EditSource source) {
        String types = sourceTypes(source);
        return types.isBlank() ? describe(source) : types;
    }

    /** Vrai si la source est une entité, dont on peut choisir les types. */
    public boolean isTypedSource(EditSource source) {
        return ExportTemplateEditModel.KIND_ENTITY.equals(source.getKind());
    }

    /** Types d'une source, résumés pour le bandeau de sources ; vide s'il n'y a pas de filtre. */
    public String sourceTypes(EditSource source) {
        if (source.getTypeKeys().isEmpty()) {
            return "";
        }
        List<Item> items = typeItems(source);
        return source.getTypeKeys().stream()
                .map(k -> items.stream().filter(i -> i.value().equals(k)).map(Item::label).findFirst().orElse(k))
                .reduce((a, b) -> a + ", " + b).orElse("");
    }

    // ------------------------------------------------------------------ listes déroulantes

    /**
     * Cibles d'un mapping : une entrée par type de chaque source (valeur « i:type »), ou par source quand elle n'a pas
     * de types précis (valeur « i », libellé de sa table).
     */
    public List<Item> getSourceItems() {
        EditSheet sheet = getSelectedSheet();
        List<Item> items = new ArrayList<>();
        for (int i = 0; sheet != null && i < sheet.getSources().size(); i++) {
            EditSource source = sheet.getSources().get(i);
            List<Item> types = typeItems(source);
            if (source.getTypeKeys().isEmpty()) {
                items.add(new Item(describe(source), String.valueOf(i)));
                continue;
            }
            for (String key : source.getTypeKeys()) {
                String label = types.stream().filter(t -> t.value().equals(key)).map(Item::label).findFirst().orElse(key);
                items.add(new Item(label, source.getTypeKeys().size() == 1 ? String.valueOf(i) : i + ":" + key));
            }
        }
        return items;
    }

    public List<Item> getOutputItems() {
        return Arrays.stream(OutputType.values())
                .map(o -> new Item(langBean.msg("exportTemplates.editor.output." + o.name()), o.name()))
                .toList();
    }

    /** Entité d'une source ; vide si non choisie ou inconnue (une liste déroulante peut renvoyer une chaîne vide). */
    private static Optional<EntityKind> entityOf(EditSource source) {
        if (source.getEntity() == null || source.getEntity().isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(EntityKind.valueOf(source.getEntity()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private String describe(EditSource source) {
        return switch (source.getKind()) {
            case ExportTemplateEditModel.KIND_ENTITY -> entityOf(source)
                    .map(k -> langBean.msg(ENTITY_LABEL_PREFIX + k.name())).orElse("?");
            case ExportTemplateEditModel.KIND_TECHNICAL -> source.getTechnicalKey() == null ? "?"
                    : langBean.msg("exportTemplates.editor.technical." + source.getTechnicalKey());
            case ExportTemplateEditModel.KIND_TABLE -> source.getTableName();
            default -> langBean.msg("exportTemplates.editor.source.PROJECT");
        };
    }

    public List<Item> getColumnHeaderItems() {
        EditSheet sheet = getSelectedSheet();
        return sheet == null ? List.of() : sheet.getColumns().stream().map(c -> new Item(c.getHeader(), c.getHeader())).toList();
    }

    /** Types (concepts) configurés pour le projet de référence, pour filtrer une source d'entités. */
    public List<Item> typeItems(EditSource source) {
        return entityOf(source).map(kind -> typeItemsFor(kind, source.getTypeKeys())).orElse(List.of());
    }

    /** Types d'une entité ; les clés de {@code extraKeys} que le projet de référence ne connaît pas sont ajoutées comme « non résolues ». */
    private List<Item> typeItemsFor(EntityKind kind, java.util.Collection<String> extraKeys) {
        ConfigurableTable table = ExportSubject.of(kind).table();
        if (typeCache == null) {
            clearCaches();
        }
        List<Item> items = new ArrayList<>(referenceProjectId == null ? List.of() : knownTypes(kind, table));
        for (String key : extraKeys) {
            if (items.stream().noneMatch(i -> i.value().equals(key))) {
                items.add(new Item(langBean.msg("exportTemplates.editor.unresolved", key), key));
            }
        }
        return items;
    }

    /** Types connus du projet de référence : ceux configurés pour la table, ou, pour les lieux (sans configuration par type), les valeurs de leur catégorie. */
    private List<Item> knownTypes(EntityKind kind, @Nullable ConfigurableTable table) {
        if (table != null) {
            return typeCache.computeIfAbsent(table, this::loadTypes);
        }
        if (ExportSubject.of(kind) != ExportSubject.SPATIAL_UNIT) {
            return List.of();
        }
        if (placeTypeCache == null) {
            placeTypeCache = loadPlaceTypes();
        }
        return placeTypeCache;
    }

    private List<Item> loadPlaceTypes() {
        return tableFieldConfigService.measureConcepts(referenceProjectId, SpatialUnit.TYPE_FIELD_CODE, null).stream()
                .map(ConceptAutocompleteDTO::getConceptLabelToDisplay)
                .filter(label -> label != null && label.getConcept() != null && label.getConcept().getVocabulary() != null
                        && label.getConcept().getExternalId() != null)
                .map(label -> new Item(label.getLabel(), ExportTemplateEditModel.keyOf(new ConceptRef(
                        label.getConcept().getVocabulary().getExternalVocabularyId(), label.getConcept().getExternalId(), null))))
                .distinct()
                .toList();
    }

    private List<Item> loadTypes(ConfigurableTable table) {
        return tableFieldConfigService.listConfiguredTypeConcepts(referenceProjectId, table).stream()
                .filter(c -> c.getVocabulary() != null && c.getExternalId() != null)
                .map(c -> new Item(labelBean.findLabelOfConcept(c), ExportTemplateEditModel.keyOf(refOf(c))))
                .toList();
    }

    private static ConceptRef refOf(Concept c) {
        return new ConceptRef(c.getVocabulary().getExternalVocabularyId(), c.getExternalId(), c.getUri());
    }

    private List<FieldOption> fieldsOf(ExportSubject subject) {
        if (fieldCache == null) {
            clearCaches();
        }
        return fieldCache.computeIfAbsent(subject, s -> exportFieldResolver.listFields(s, referenceProjectId));
    }

    // ------------------------------------------------------------------ choix de champ (listes déroulantes groupées)

    /** Profondeur des navigations proposées depuis la source (ex. mobilier › unité d'enregistrement › projet). */
    private static final int NAVIGATION_DEPTH = 2;

    /** Champs que peut lire une règle, groupés par entité atteinte ; la valeur est {@code chemin::clé::propriété}. */
    public List<SelectItem> fieldChoices(EditRule rule) {
        return fieldChoices(rule.getSources(), rule.getFieldChoice());
    }

    /** Idem pour une partie de concaténation (même sources que sa règle). */
    public List<SelectItem> fieldChoices(EditRule rule, EditPart part) {
        return fieldChoices(rule.getSources(), part.getFieldChoice());
    }

    private List<SelectItem> fieldChoices(List<String> sourceChoices, String current) {
        List<SelectItem> out = new ArrayList<>();
        out.add(choice("", langBean.msg("exportTemplates.editor.choose")));
        Optional<ExportTechnicalSource> technical = technicalSourceOf(sourceChoices);
        if (technical.isPresent()) {
            SelectItem[] columns = technical.get().valueNames().stream().sorted()
                    .map(n -> choice(ExportTemplateEditModel.CHOICE_SEPARATOR + n + ExportTemplateEditModel.CHOICE_SEPARATOR, n))
                    .toArray(SelectItem[]::new);
            if (columns.length > 0) {
                out.add(new SelectItemGroup(langBean.msg("exportTemplates.editor.choices.columns"), "", false, columns));
            }
            java.util.Map<String, ExportSubject> ends = technical.get().ends();
            ends.entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).forEach(e -> {
                long sameTarget = ends.values().stream().filter(e.getValue()::equals).count();
                String label = subjectLabel(e.getValue()) + (sameTarget > 1 ? " (" + e.getKey() + ")" : "");
                addSubjectChoices(out, e.getValue(), List.of(e.getKey()), List.of(label), NAVIGATION_DEPTH - 1);
            });
        } else {
            firstSource(sourceChoices).flatMap(ExportTemplateEditorBean::subjectOf)
                    .ifPresent(subject -> addSubjectChoices(out, subject, List.of(), List.of(), NAVIGATION_DEPTH));
        }
        if (current != null && !current.isBlank() && !containsChoice(out, current)) {
            out.add(choice(current, langBean.msg("exportTemplates.editor.unresolved", current)));
        }
        return out;
    }

    /** Libellé d'une entité du modèle (projet, lieu, unité d'enregistrement…). */
    private String subjectLabel(ExportSubject subject) {
        return langBean.msg(ENTITY_LABEL_PREFIX + subject.name());
    }

    /** Libellé d'une navigation : son nom lisible, ou à défaut celui de l'entité qu'elle atteint. */
    private String navigationLabel(String name, ExportSubject target) {
        String key = "exportTemplates.editor.nav." + name;
        String label = langBean.msg(key);
        return label == null || label.isBlank() || label.equals(key) || label.contains(key) ? subjectLabel(target) : label;
    }

    /** Ajoute à plat les champs de l'entité, libellés « chemin › champ », puis ceux des entités atteignables. */
    private void addSubjectChoices(List<SelectItem> out, ExportSubject subject, List<String> path, List<String> labels, int depth) {
        String prefix = String.join(",", path);
        String labelPrefix = labels.isEmpty() ? "" : String.join(" › ", labels) + " › ";
        for (FieldOption o : fieldsOf(subject)) {
            String label = labelPrefix + (o.system() ? langBean.msg(o.label()) : o.label());
            String key = ExportTemplateEditModel.keyOf(o.concept());
            String sep = ExportTemplateEditModel.CHOICE_SEPARATOR;
            out.add(choice(prefix + sep + key + sep, label));
            if (choiceKinds == null) {
                choiceKinds = new java.util.HashMap<>();
            }
            choiceKinds.put(prefix + sep + key + sep, o.sample());
            if (o.measurement()) {
                for (String property : ExportTemplateDefinition.ConceptField.MEASUREMENT_PROPERTIES) {
                    out.add(choice(prefix + sep + key + sep + property,
                            label + " › " + langBean.msg("exportTemplates.editor.property." + property)));
                    choiceKinds.put(prefix + sep + key + sep + property, ExportFieldResolver.SampleKind.DECIMAL);
                }
            }
        }
        if (depth > 0) {
            ExportNavigations.names(subject).stream().sorted().forEach(nav -> {
                List<String> next = new ArrayList<>(path);
                next.add(nav);
                ExportSubject target = ExportNavigations.targetOf(subject, List.of(nav));
                List<String> nextLabels = new ArrayList<>(labels);
                nextLabels.add(navigationLabel(nav, target));
                addSubjectChoices(out, target, next, nextLabels, depth - 1);
            });
        }
    }

    private static SelectItem choice(String value, String label) {
        return new SelectItem(value, label);
    }

    private static boolean containsChoice(List<SelectItem> items, String value) {
        for (SelectItem item : items) {
            if (item instanceof SelectItemGroup group) {
                if (containsChoice(java.util.Arrays.asList(group.getSelectItems()), value)) {
                    return true;
                }
            } else if (value.equals(item.getValue())) {
                return true;
            }
        }
        return false;
    }

    /** Libellé lisible d'un choix de champ (chemin › champ › propriété), pour le résumé d'une ligne. */
    private String choiceLabel(List<String> sourceChoices, String choice) {
        if (choice == null || choice.isBlank()) {
            return "?";
        }
        for (SelectItem item : fieldChoices(sourceChoices, choice)) {
            Optional<String> label = labelOf(item, choice);
            if (label.isPresent()) {
                return label.get();
            }
        }
        return choice;
    }

    private Optional<String> labelOf(SelectItem item, String choice) {
        if (item instanceof SelectItemGroup group) {
            return groupedChoiceLabel(group, choice);
        }
        return choice.equals(item.getValue()) ? Optional.of(item.getLabel()) : Optional.empty();
    }

    private Optional<String> groupedChoiceLabel(SelectItemGroup group, String choice) {
        for (SelectItem inner : group.getSelectItems()) {
            if (choice.equals(inner.getValue())) {
                boolean own = group.getLabel().equals(langBean.msg("exportTemplates.editor.choices.own"));
                return Optional.of(own ? inner.getLabel() : group.getLabel() + " › " + inner.getLabel());
            }
        }
        return Optional.empty();
    }

    // ------------------------------------------------------------------ résolution du sujet d'une règle

    private List<Integer> sourceIndexes(List<String> choices, EditSheet sheet) {
        List<Integer> out = new ArrayList<>();
        if (sheet == null) {
            return out;
        }
        if (choices.isEmpty()) {
            for (int i = 0; i < sheet.getSources().size(); i++) out.add(i);
        } else {
            choices.stream().map(ExportTemplateEditorBean::srcIndex).filter(i -> i >= 0 && i < sheet.getSources().size()).distinct().sorted().forEach(out::add);
        }
        return out;
    }

    /** Aligne les cibles des mappings sur les types des sources (« i » pour une source à un seul type, « i:type » sinon). */
    public void normalizeTargets() {
        EditSheet sheet = getSelectedSheet();
        if (sheet == null) {
            return;
        }
        for (EditColumn column : sheet.getColumns()) {
            for (EditRule rule : column.getRules()) {
                rule.setSources(normalizedTargets(sheet, rule.getSources()));
            }
        }
    }

    private static List<String> normalizedTargets(EditSheet sheet, List<String> targets) {
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        for (String target : targets) {
            int index = srcIndex(target);
            if (index < 0 || index >= sheet.getSources().size()) {
                continue;
            }
            List<String> types = sheet.getSources().get(index).getTypeKeys();
            if (types.size() <= 1) {
                out.add(String.valueOf(index));
            } else if (target.indexOf(':') < 0) {
                types.forEach(k -> out.add(index + ":" + k));
            } else if (types.contains(target.substring(target.indexOf(':') + 1))) {
                out.add(target);
            }
        }
        return new ArrayList<>(out);
    }

    /** Position de la source visée par une cible de mapping (« i », ou « i:type » pour un type précis d'une source). */
    private static int srcIndex(String target) {
        int colon = target.indexOf(':');
        return Integer.parseInt(colon < 0 ? target : target.substring(0, colon));
    }

    private Optional<EditSource> firstSource(List<String> choices) {
        EditSheet sheet = getSelectedSheet();
        List<Integer> indexes = sourceIndexes(choices, sheet);
        return sheet == null || indexes.isEmpty() ? Optional.empty() : Optional.of(sheet.getSources().get(indexes.get(0)));
    }

    private Optional<ExportTechnicalSource> technicalSourceOf(List<String> choices) {
        return firstSource(choices)
                .filter(s -> ExportTemplateEditModel.KIND_TECHNICAL.equals(s.getKind()))
                .flatMap(s -> ExportTechnicalSource.ofKey(s.getTechnicalKey()));
    }

    private static Optional<ExportSubject> subjectOf(EditSource source) {
        return switch (source.getKind()) {
            case ExportTemplateEditModel.KIND_ENTITY -> entityOf(source).map(ExportSubject::of);
            case ExportTemplateEditModel.KIND_PROJECT -> Optional.of(ExportSubject.PROJECT);
            default -> Optional.empty();
        };
    }

    // ------------------------------------------------------------------ enregistrement

    /** Fixe, pour chaque règle, si son champ est un concept ou une colonne de table technique. */
    void normalizeFieldKinds() {
        for (EditSheet sheet : model.getSheets()) {
            for (EditColumn column : sheet.getColumns()) {
                for (EditRule rule : column.getRules()) {
                    normalize(rule.getField(), rule.getSources(), rule.getPath(), sheet);
                    rule.getParts().stream().filter(p -> !p.isLiteralPart())
                            .forEach(p -> normalize(p.getField(), rule.getSources(), p.getPath(), sheet));
                }
            }
        }
    }

    private void normalize(EditField field, List<String> sourceChoices, String path, EditSheet sheet) {
        if (ExportTemplateEditModel.FIELD_NAME.equals(field.getKind())) {
            return; // champ nommé du cœur commun : conservé tel quel
        }
        List<Integer> indexes = sourceIndexes(sourceChoices, sheet);
        boolean technicalColumn = sheet != null && !indexes.isEmpty()
                && ExportTemplateEditModel.KIND_TECHNICAL.equals(sheet.getSources().get(indexes.get(0)).getKind())
                && ExportTemplateEditModel.pathOf(path).isEmpty();
        field.setKind(technicalColumn ? ExportTemplateEditModel.FIELD_COLUMN : ExportTemplateEditModel.FIELD_CONCEPT);
    }

    public void save() {
        if (published) {
            MessageUtils.displayErrorMessage(langBean, "exportTemplates.editor.error.published");
            return;
        }
        persist(true);
    }

    /** Enregistre le brouillon, puis le publie : le modèle devient en lecture seule et ne reste que duplicable. */
    public void publish() {
        if (published || !persist(false)) {
            return;
        }
        try {
            exportTemplateService.publish(userInfoUser(), templateId);
            published = true;
            sourceDialog.reset();
            MessageUtils.displayInfoMessage(langBean, "exportTemplates.editor.publishedDone");
        } catch (ForbiddenOperationException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_FORBIDDEN);
        }
    }

    /** Copie modifiable d'un modèle publié, nommée « (copie) », ouverte aussitôt. */
    public String duplicateTemplate() {
        try {
            ExportTemplateDTO copy = exportTemplateService.duplicate(userInfoUser(), templateId,
                    langBean.msg("exportTemplates.copyName", templateName));
            load(copy.id());
            MessageUtils.displayInfoMessage(langBean, "exportTemplates.duplicated", templateName);
        } catch (ForbiddenOperationException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_FORBIDDEN);
        } catch (NoSuchElementException e) {
            MessageUtils.displayErrorMessage(langBean, ERR_NOT_FOUND);
        }
        return null;
    }

    /** Nouvelle version du modèle ouvert : même nom, nouvelle étiquette de version, ouverte aussitôt. */
    public String newVersionOfTemplate() {
        try {
            ExportTemplateDTO copy = exportTemplateService.newVersion(userInfoUser(), templateId);
            load(copy.id());
            MessageUtils.displayInfoMessage(langBean, "exportTemplates.newVersionDone", copy.name(), copy.version());
        } catch (ForbiddenOperationException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_FORBIDDEN);
        } catch (NoSuchElementException e) {
            MessageUtils.displayErrorMessage(langBean, ERR_NOT_FOUND);
        }
        return null;
    }

    /** @return vrai si le modèle a été enregistré */
    private boolean persist(boolean notify) {
        if (model == null) {
            return false;
        }
        normalizeFieldKinds();
        ExportTemplateDefinition definition;
        try {
            definition = model.toDefinition();
        } catch (IllegalArgumentException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_INVALID, e.getMessage());
            return false;
        }
        try {
            // Structure d'abord (codec), puis cohérence avec les registres du code.
            ExportTemplateDefinition checked = fr.siamois.domain.models.exporttemplate.ExportTemplateJson.parse(
                    fr.siamois.domain.models.exporttemplate.ExportTemplateJson.toJson(definition));
            List<String> problems = ExportTemplateChecker.check(checked);
            if (!problems.isEmpty()) {
                problems.forEach(p -> MessageUtils.displayErrorMessage(langBean, "exportTemplates.editor.error.problem", p));
                return false;
            }
            ExportTemplateDTO saved = exportTemplateService.updateDefinition(userInfoUser(), templateId, checked);
            templateName = saved.name();
            model = ExportTemplateEditModel.from(exportTemplateService.getDefinition(userInfoUser(), templateId));
            selectedColumn = null;
            sourceDialog.reset();
            if (notify) {
                MessageUtils.displayInfoMessage(langBean, "exportTemplates.editor.saved");
            }
            return true;
        } catch (DuplicateExportTemplateException e) {
            MessageUtils.displayErrorMessage(langBean, "exportTemplates.error.duplicateVersion", e.getTemplateName(), e.getTemplateVersion());
        } catch (InvalidExportTemplateException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_INVALID, e.getMessage());
        } catch (ForbiddenOperationException e) {
            MessageUtils.displayErrorMessage(langBean, ERROR_FORBIDDEN);
        }
        return false;
    }

    /** Abandonne les modifications non enregistrées. */
    public void reload() {
        load(templateId);
    }

    @EventListener(LoginEvent.class)
    public void reset() {
        templateId = null;
        templateName = null;
        model = null;
        selectedColumn = null;
        selectedSheetIndex = 0;
        sourceDialog.reset();
        closePreview();
        referenceProjectId = null;
        projectItems = new ArrayList<>();
        clearCaches();
    }
}
