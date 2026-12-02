package fr.siamois.ui.bean.dialog.document;

import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.models.ark.Ark;
import fr.siamois.domain.models.document.Document;
import fr.siamois.domain.models.document.DocumentImportDraft;
import fr.siamois.domain.models.document.DocumentImportItem;
import fr.siamois.domain.models.document.form.DocumentForm;
import fr.siamois.domain.models.exceptions.InvalidFileSizeException;
import fr.siamois.domain.models.exceptions.InvalidFileTypeException;
import fr.siamois.domain.models.settings.tableconfig.ConfigurableTable;
import fr.siamois.domain.models.vocabulary.Concept;
import fr.siamois.domain.services.actionunit.ActionUnitService;
import fr.siamois.domain.services.ark.ArkService;
import fr.siamois.domain.services.document.DocumentImportDraftService;
import fr.siamois.domain.services.document.DocumentService;
import fr.siamois.domain.services.permissions.ProfilePermissionService;
import fr.siamois.domain.services.recordingunit.RecordingUnitService;
import fr.siamois.domain.services.settings.tableconfig.TableFieldConfigService;
import fr.siamois.domain.services.spatialunit.SpatialUnitService;
import fr.siamois.domain.services.specimen.SpecimenService;
import fr.siamois.domain.models.exceptions.vocabulary.NoConfigForFieldException;
import fr.siamois.domain.services.vocabulary.ConceptDescriptionService;
import fr.siamois.domain.services.vocabulary.ConceptService;
import fr.siamois.domain.services.vocabulary.FieldConfigurationService;
import fr.siamois.domain.services.vocabulary.LabelService;
import fr.siamois.dto.entity.*;
import fr.siamois.infrastructure.database.repositories.vocabulary.dto.ConceptAutocompleteDTO;
import fr.siamois.mapper.*;
import fr.siamois.ui.bean.ActionFromBean;
import fr.siamois.ui.bean.LangBean;
import fr.siamois.ui.bean.SessionSettingsBean;
import fr.siamois.utils.DocumentUtils;
import fr.siamois.utils.MessageUtils;
import jakarta.faces.model.SelectItem;
import jakarta.servlet.ServletContext;
import lombok.Data;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.Setter;
import lombok.Value;
import lombok.extern.slf4j.Slf4j;
import org.primefaces.PrimeFaces;
import org.primefaces.event.FileUploadEvent;
import org.primefaces.event.SelectEvent;
import org.primefaces.model.file.UploadedFile;
import org.springframework.context.annotation.Scope;
import org.springframework.context.annotation.ScopedProxyMode;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeType;
import org.springframework.util.StringUtils;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Serializable;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.function.Function;
import java.util.function.ToLongFunction;
import java.util.stream.Collectors;

@Slf4j
@Component
@Getter
@Setter
@Scope(value = "session", proxyMode = ScopedProxyMode.TARGET_CLASS)
@RequiredArgsConstructor
public class DocumentBulkImportBean implements Serializable {

    public static final int MAX_ITEMS = DocumentImportDraftService.MAX_ITEMS;
    private static final int AUTOCOMPLETE_LIMIT = 20;
    private static final int TARGET_OPTIONS_LIMIT = 250;
    private static final DateTimeFormatter DRAFT_UPDATED_FMT =
            DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm");

    private final SessionSettingsBean sessionSettingsBean;
    private final transient DocumentService documentService;
    private final transient DocumentImportDraftService draftService;
    private final transient TableFieldConfigService tableFieldConfigService;
    private final transient ConceptDescriptionService conceptDescriptionService;
    private final transient FieldConfigurationService fieldConfigurationService;
    private final LangBean langBean;
    private final transient ServletContext servletContext;
    private final transient ConceptService conceptService;
    private final transient LabelService labelService;
    private final transient ConceptMapper conceptMapper;
    private final transient ArkService arkService;
    private final transient ActionUnitService actionUnitService;
    private final transient RecordingUnitService recordingUnitService;
    private final transient SpecimenService specimenService;
    private final transient SpatialUnitService spatialUnitService;
    private final transient ProfilePermissionService profilePermissionService;
    private final transient ActionUnitMapper actionUnitMapper;
    private final transient RecordingUnitSummaryMapper recordingUnitSummaryMapper;
    private final transient SpecimenSummaryMapper specimenSummaryMapper;
    private final transient SpatialUnitMapper spatialUnitMapper;

    private List<BulkDocumentRow> rows = new ArrayList<>();
    private List<String> reportLines = new ArrayList<>();
    private boolean reportVisible;
    private BulkDocumentRow selectedRow;
    private transient ActionFromBean actionOnComplete;
    /** Last draft update time, for the dialog header. */
    private OffsetDateTime draftUpdatedAt;
    /** True when metadata/targets were edited since the last explicit draft save. */
    private boolean draftDirty;

    /** Listes de choix pour les multi-sélections (UE / mobiliers / lieux). */
    private List<RecordingUnitSummaryDTO> recordingUnitOptions = new ArrayList<>();
    private List<SpecimenSummaryDTO> findOptions = new ArrayList<>();
    private List<SpatialUnitDTO> placeOptions = new ArrayList<>();

    /** The project every file of this import goes into; shown in the dialog title. */
    private ActionUnitDTO defaultProject;
    /** True when the dialog was opened from a project (or a record of one): the project cannot be changed. */
    private boolean projectFromContext;
    /** Filters and sort of the file list. */
    private BulkRowListState listState = new BulkRowListState();
    /** The field picked in the bulk editor above the table. */
    private String bulkField = FIELD_TYPE;
    /** What the bulk editor's widgets bind to: a row of no file, holding the value to give to the checked ones. */
    private BulkDocumentRow bulkValue = new BulkDocumentRow();
    /** Value posted by the header checkbox, applied by {@link #onHeaderCheck()}. */
    private boolean headerChecked;
    private RecordingUnitSummaryDTO defaultRecordingUnit;
    private SpecimenSummaryDTO defaultFind;
    private SpatialUnitDTO defaultPlace;

    public void init() {
        rows = new ArrayList<>();
        reportLines = new ArrayList<>();
        reportVisible = false;
        selectedRow = null;
        actionOnComplete = null;
        draftUpdatedAt = null;
        draftDirty = false;
        defaultProject = null;
        projectFromContext = false;
        listState = new BulkRowListState();
        bulkField = FIELD_TYPE;
        bulkValue = new BulkDocumentRow();
        defaultRecordingUnit = null;
        defaultFind = null;
        defaultPlace = null;
        recordingUnitOptions = new ArrayList<>();
        findOptions = new ArrayList<>();
        placeOptions = new ArrayList<>();
    }

    public void show() {
        loadTargetOptions();
        PrimeFaces.current().ajax().update("bulkDocumentImport");
        PrimeFaces.current().executeScript("PF('bulkDocumentImportDiag').show()");
    }

    /**
     * Ouverture depuis React ({@code siaOpenBulkDocumentImport({targetType, targetId})}).
     * Reprend le brouillon actif (user+org) s'il existe ; les defaults ne s'appliquent qu'aux
     * nouveaux fichiers uploadés pendant cette ouverture.
     */
    public void openFromRemote() {
        var params = jakarta.faces.context.FacesContext.getCurrentInstance()
                .getExternalContext()
                .getRequestParameterMap();
        String targetType = params.get("targetType");
        String targetId = params.get("targetId");
        init();
        applyRemoteDefault(targetType, targetId);
        projectFromContext = isProjectFieldLocked();
        reloadRowsFromDraft();
        rememberDefaultTarget(targetType, targetId);
        setActionOnComplete(() ->
                PrimeFaces.current().executeScript(
                        "window.dispatchEvent(new CustomEvent('sia-bulk-documents-done'));"));
        show();
    }

    private void rememberDefaultTarget(String targetType, String targetId) {
        Long personId = currentPersonId();
        Long institutionId = currentInstitutionId();
        if (personId == null || institutionId == null) {
            return;
        }
        Long id = null;
        if (StringUtils.hasText(targetId)) {
            try {
                id = Long.parseLong(targetId.trim());
            } catch (NumberFormatException ignored) {
                // keep null
            }
        }
        draftService.rememberDefaultTarget(personId, institutionId, targetType, id);
    }

    private void reloadRowsFromDraft() {
        Long personId = currentPersonId();
        Long institutionId = currentInstitutionId();
        if (personId == null || institutionId == null) {
            rows = new ArrayList<>();
            selectedRow = null;
            draftUpdatedAt = null;
            return;
        }
        DocumentImportDraft draft = draftService.loadDraftWithItems(personId, institutionId);
        draftUpdatedAt = draft.getUpdatedAt();
        rows = draft.getItems().stream().map(this::toRow).collect(Collectors.toCollection(ArrayList::new));
        if (isProjectFieldLocked()) {
            for (BulkDocumentRow row : rows) {
                ensureLockedProject(row);
            }
        }
        selectedRow = rows.isEmpty() ? null : rows.get(0);
        rows.forEach(this::assignFormatFromExtension);
        refreshIdentifiers();
        draftDirty = false;
    }

    private Long currentPersonId() {
        PersonDTO user = sessionSettingsBean.getUserInfo() != null
                ? sessionSettingsBean.getUserInfo().getUser() : null;
        return user != null ? user.getId() : null;
    }

    private Long currentInstitutionId() {
        InstitutionDTO institution = sessionSettingsBean.getSelectedInstitution();
        return institution != null ? institution.getId() : null;
    }

    public String draftStatusLabel() {
        if (rows.isEmpty()) {
            return langBean.msg("documents.bulk.draft.empty");
        }
        String when = draftUpdatedAt == null ? "" : DRAFT_UPDATED_FMT.format(draftUpdatedAt);
        return langBean.msg("documents.bulk.draft.status", rows.size(), when);
    }

    void applyRemoteDefault(String targetType, String targetId) {
        if (!StringUtils.hasText(targetType) || !StringUtils.hasText(targetId)) {
            return;
        }
        try {
            long id = Long.parseLong(targetId.trim());
            switch (targetType.trim().toLowerCase(java.util.Locale.ROOT)) {
                case "projects" -> setDefaultProject(actionUnitService.findById(id));
                case "recording-units" -> {
                    RecordingUnitDTO full = recordingUnitService.findById(id);
                    setDefaultRecordingUnit(new RecordingUnitSummaryDTO(full));
                    setDefaultProjectFromSummary(full.getActionUnit());
                }
                case "finds" -> {
                    SpecimenDTO specimen = specimenService.findById(id);
                    SpecimenSummaryDTO summary = new SpecimenSummaryDTO();
                    summary.setId(specimen.getId());
                    summary.setFullIdentifier(specimen.getFullIdentifier());
                    setDefaultFind(summary);
                    setDefaultProjectFromSummary(specimen.getActionUnit());
                }
                case "places" -> setDefaultPlace(spatialUnitService.findById(id));
                default -> log.warn("Unknown bulk document targetType: {}", targetType);
            }
        } catch (RuntimeException e) {
            log.warn("Unable to resolve bulk document default target {}/{}: {}", targetType, targetId, e.getMessage());
        }
    }

    private void setDefaultProjectFromSummary(ActionUnitSummaryDTO summary) {
        if (summary == null || summary.getId() == null) {
            return;
        }
        setDefaultProject(actionUnitService.findById(summary.getId()));
    }

    /** « Import en lot de fichiers dans le projet X », or without the project while none is chosen. */
    public String dialogTitle() {
        if (isProjectFieldLocked()) {
            String name = StringUtils.hasText(defaultProject.getName()) ? defaultProject.getName() : String.valueOf(defaultProject.getId());
            return langBean.msg("documents.bulk.titleInProject", name);
        }
        return langBean.msg("documents.bulk.title");
    }

    /** Opened without a project (organization-wide list, a place…): the dialog asks for one, once for every file. */
    public boolean isProjectChoiceNeeded() {
        return !projectFromContext;
    }

    /**
     * True once the import has its project (from the context or chosen in the dialog): every row goes into it.
     */
    public boolean isProjectFieldLocked() {
        return defaultProject != null && defaultProject.getId() != null;
    }

    /** Forces {@link #defaultProject} onto the row when the project field is locked. */
    void ensureLockedProject(BulkDocumentRow row) {
        if (row == null || !isProjectFieldLocked()) {
            return;
        }
        row.setProjects(new ArrayList<>(List.of(defaultProject)));
    }

    /**
     * Charge les listes de choix multi-sélection pour l'institution courante.
     */
    public void loadTargetOptions() {
        InstitutionDTO institution = sessionSettingsBean.getSelectedInstitution();
        if (institution == null) {
            recordingUnitOptions = new ArrayList<>();
            findOptions = new ArrayList<>();
            placeOptions = new ArrayList<>();
            return;
        }
        recordingUnitOptions = new ArrayList<>(
                recordingUnitService.findMatchingInInstitutionByFullIdentifier(institution, "", TARGET_OPTIONS_LIMIT));
        findOptions = new ArrayList<>(
                specimenService.findMatchingInInstitutionByFullIdentifier(institution, "", TARGET_OPTIONS_LIMIT));
        placeOptions = new ArrayList<>(
                spatialUnitService.findMatchingInInstitutionByName(institution, "", TARGET_OPTIONS_LIMIT));
        ensureDefaultInOptions();
    }

    private void ensureDefaultInOptions() {
        if (defaultRecordingUnit != null && defaultRecordingUnit.getId() != null
                && recordingUnitOptions.stream().noneMatch(o -> defaultRecordingUnit.getId().equals(o.getId()))) {
            recordingUnitOptions.add(0, defaultRecordingUnit);
        }
        if (defaultFind != null && defaultFind.getId() != null
                && findOptions.stream().noneMatch(o -> defaultFind.getId().equals(o.getId()))) {
            findOptions.add(0, defaultFind);
        }
        if (defaultPlace != null && defaultPlace.getId() != null
                && placeOptions.stream().noneMatch(o -> defaultPlace.getId().equals(o.getId()))) {
            placeOptions.add(0, defaultPlace);
        }
    }

    /**
     * One request per file (PrimeFaces). Synchronized because the bean is session-scoped and
     * multi-select / multi-drop used to fire parallel requests that raced on {@link #rows}.
     * Prefer {@code sequential="true"} on the widget so uploads run one after another.
     */
    public synchronized void handleFileUpload(FileUploadEvent event) {
        UploadedFile file = event.getFile();
        if (file == null) {
            return;
        }
        Long personId = currentPersonId();
        Long institutionId = currentInstitutionId();
        if (personId == null || institutionId == null) {
            MessageUtils.displayErrorMessage(langBean, "documents.nofileset");
            return;
        }
        if (rows.size() >= MAX_ITEMS) {
            MessageUtils.displayErrorMessage(langBean, "documents.bulk.maxItems", MAX_ITEMS);
            return;
        }
        try {
            DocumentImportDraftService.ItemDefaults defaults = currentUploadDefaults();
            DocumentImportItem item = draftService.addFile(
                    personId,
                    institutionId,
                    file.getFileName(),
                    file.getContentType(),
                    file.getInputStream(),
                    defaults);
            BulkDocumentRow row = toRow(item);
            ensureLockedProject(row);
            rows.add(row);
            selectedRow = row;
            assignFormatFromExtension(row);
            draftUpdatedAt = OffsetDateTime.now();
        } catch (IllegalStateException e) {
            if ("MAX_ITEMS".equals(e.getMessage())) {
                MessageUtils.displayErrorMessage(langBean, "documents.bulk.maxItems", MAX_ITEMS);
            } else {
                MessageUtils.displayErrorMessage(langBean, "documents.nofileset");
            }
        } catch (IllegalArgumentException e) {
            MessageUtils.displayErrorMessage(langBean, "documents.nofileset");
        } catch (IOException e) {
            log.error("Unable to store draft file {}", file.getFileName(), e);
            MessageUtils.displayErrorMessage(langBean, "documents.nofileset");
        }
    }

    private DocumentImportDraftService.ItemDefaults currentUploadDefaults() {
        Set<Long> projects = new HashSet<>();
        Set<Long> rus = new HashSet<>();
        Set<Long> finds = new HashSet<>();
        Set<Long> places = new HashSet<>();
        if (defaultProject != null && defaultProject.getId() != null) {
            projects.add(defaultProject.getId());
        }
        if (defaultRecordingUnit != null && defaultRecordingUnit.getId() != null) {
            rus.add(defaultRecordingUnit.getId());
        }
        if (defaultFind != null && defaultFind.getId() != null) {
            finds.add(defaultFind.getId());
        }
        if (defaultPlace != null && defaultPlace.getId() != null) {
            places.add(defaultPlace.getId());
        }
        return new DocumentImportDraftService.ItemDefaults(projects, rus, finds, places);
    }

    public void selectRow(BulkDocumentRow row) {
        selectedRow = row;
    }

    public void onRowSelect(SelectEvent<BulkDocumentRow> event) {
        selectedRow = event.getObject();
    }

    /** Number of rows checked for bulk apply (may include the focused row). */
    public long getMarkedCount() {
        return rows.stream().filter(BulkDocumentRow::isMarked).count();
    }

    // ---- Bulk editor: one field, one value, every checked row ----

    private static final String FIELD_TYPE = "type";
    private static final String FIELD_TITLE = "title";
    private static final String FIELD_NATURE = "nature";
    private static final String FIELD_FORMAT = "format";
    private static final String FIELD_DESCRIPTION = "description";
    private static final String FIELD_RECORDING_UNITS = "recordingUnits";
    private static final String FIELD_FINDS = "finds";
    private static final String FIELD_PLACES = "places";

    private static final List<String> BULK_FIELDS = List.of(FIELD_TYPE, FIELD_TITLE, FIELD_NATURE, FIELD_FORMAT,
            FIELD_DESCRIPTION, FIELD_RECORDING_UNITS, FIELD_FINDS, FIELD_PLACES);

    /** The rows the bulk editor writes to: those checked and on screen, the open one included. */
    private List<BulkDocumentRow> bulkEditTargets() {
        return getVisibleRows().stream().filter(BulkDocumentRow::isMarked).toList();
    }

    public boolean isBulkEditAvailable() {
        return !bulkEditTargets().isEmpty();
    }

    public String bulkEditCountLabel() {
        return langBean.msg("documents.bulk.edit.count", bulkEditTargets().size());
    }

    /** The identifier is not offered: it is unique to each document. */
    public List<SelectItem> getBulkFieldOptions() {
        return BULK_FIELDS.stream()
                .map(field -> new SelectItem(field, langBean.msg(bulkFieldLabelKey(field))))
                .toList();
    }

    private static String bulkFieldLabelKey(String field) {
        return FIELD_TITLE.equals(field) ? "documents.bulk.titleField" : "documents.bulk." + field;
    }

    /** Another field was picked: the value typed for the previous one is dropped. */
    public void onBulkFieldChange() {
        bulkValue = new BulkDocumentRow();
    }

    /** Nothing to do: the widget has already written its value into {@link #bulkValue}. */
    public void onBulkValueChange() {
        // The concept autocomplete requires a listener.
    }

    public List<ConceptAutocompleteDTO> autocompleteBulkType(String input) {
        return typesFor(bulkContext(), input);
    }

    public List<ConceptAutocompleteDTO> autocompleteBulkNature(String input) throws NoConfigForFieldException {
        return naturesFor(bulkContext(), input);
    }

    public List<ConceptAutocompleteDTO> autocompleteBulkFormat(String input) throws NoConfigForFieldException {
        return formatsFor(bulkContext(), input);
    }

    /**
     * What the bulk editor's lists are read for: the import's project and, when every checked row has the same
     * type, that type. With several types, the whole list is offered and each row is checked when applying.
     */
    private BulkDocumentRow bulkContext() {
        List<BulkDocumentRow> targets = bulkEditTargets();
        BulkDocumentRow context = new BulkDocumentRow();
        if (defaultProject != null) {
            context.getProjects().add(defaultProject);
        } else if (!targets.isEmpty()) {
            context.setProjects(copyList(targets.get(0).getProjects()));
        }
        if (targets.stream().map(DocumentBulkImportBean::typeKey).distinct().count() == 1) {
            context.setType(targets.get(0).getType());
        }
        return context;
    }

    /**
     * Gives every checked row the value entered: it replaces the field's value, except for attachments, which
     * are added to those the row already has.
     */
    public void applyBulkValue() {
        syncSelectedRowIntoList();
        // Taken before writing: a new value may take a row out of the filtered list.
        List<BulkDocumentRow> targets = bulkEditTargets();
        if (targets.isEmpty()) {
            MessageUtils.displayErrorMessage(langBean, "documents.bulk.applyDisabled");
            return;
        }
        sanitizeTargetLists(bulkValue);
        if (isBulkValueEmpty()) {
            MessageUtils.displayErrorMessage(langBean, "documents.bulk.edit.noValue");
            return;
        }
        int applied = 0;
        for (BulkDocumentRow target : targets) {
            if (applyBulkValueTo(target)) {
                applied++;
            }
        }
        if (FIELD_TYPE.equals(bulkField)) {
            refreshIdentifiers();
        }
        draftDirty = true;
        if (isBulkFieldAttachment()) {
            // The picker empties: what was added now shows among the attached ones.
            bulkValue = new BulkDocumentRow();
        }
        if (applied < targets.size()) {
            MessageUtils.displayWarnMessage(langBean, "documents.bulk.edit.appliedPartly",
                    applied, targets.size() - applied);
        } else {
            MessageUtils.displayInfoMessage(langBean, "documents.bulk.edit.applied", applied);
        }
    }

    private boolean isBulkValueEmpty() {
        return switch (bulkField) {
            case FIELD_TYPE -> bulkValue.getType() == null;
            case FIELD_TITLE -> !StringUtils.hasText(bulkValue.getTitle());
            case FIELD_NATURE -> bulkValue.getNature() == null;
            case FIELD_FORMAT -> bulkValue.getFormat() == null;
            case FIELD_DESCRIPTION -> !StringUtils.hasText(bulkValue.getDescription());
            case FIELD_RECORDING_UNITS -> bulkValue.getRecordingUnits().isEmpty();
            case FIELD_FINDS -> bulkValue.getFinds().isEmpty();
            case FIELD_PLACES -> bulkValue.getPlaces().isEmpty();
            default -> true;
        };
    }

    /** False when the row's type does not offer the nature or format: the row is then left as it was. */
    private boolean applyBulkValueTo(BulkDocumentRow target) {
        switch (bulkField) {
            case FIELD_TYPE -> {
                target.setType(bulkValue.getType());
                clearNatureOutsideList(target);
                reassignFormat(target);
            }
            case FIELD_TITLE -> target.setTitle(bulkValue.getTitle().trim());
            case FIELD_NATURE -> {
                if (!isOffered(target, bulkValue.getNature(), this::naturesFor)) {
                    return false;
                }
                target.setNature(bulkValue.getNature());
            }
            case FIELD_FORMAT -> {
                if (!isOffered(target, bulkValue.getFormat(), this::formatsFor)) {
                    return false;
                }
                target.setFormat(bulkValue.getFormat());
            }
            case FIELD_DESCRIPTION -> target.setDescription(bulkValue.getDescription().trim());
            case FIELD_RECORDING_UNITS -> target.setRecordingUnits(
                    union(target.getRecordingUnits(), bulkValue.getRecordingUnits(), RecordingUnitSummaryDTO::getId));
            case FIELD_FINDS -> target.setFinds(union(target.getFinds(), bulkValue.getFinds(), SpecimenSummaryDTO::getId));
            case FIELD_PLACES -> target.setPlaces(union(target.getPlaces(), bulkValue.getPlaces(), SpatialUnitDTO::getId));
            default -> {
                return false;
            }
        }
        return true;
    }

    /** The values of {@code current}, then those of {@code added} it does not have yet. */
    private static <T> List<T> union(List<T> current, List<T> added, ToLongFunction<T> id) {
        List<T> result = copyList(current);
        for (T value : added) {
            if (result.stream().noneMatch(existing -> id.applyAsLong(existing) == id.applyAsLong(value))) {
                result.add(value);
            }
        }
        return result;
    }

    /** An entity attached to one or more of the checked rows. */
    @Value
    public static class BulkAttachment {
        Long id;
        String label;
        /** How many of the checked rows have it. */
        long count;
    }

    public boolean isBulkFieldAttachment() {
        return FIELD_RECORDING_UNITS.equals(bulkField) || FIELD_FINDS.equals(bulkField) || FIELD_PLACES.equals(bulkField);
    }

    /** Everything of the picked kind attached to the checked rows, each entity once. */
    public List<BulkAttachment> getBulkAttachments() {
        if (!isBulkFieldAttachment()) {
            return List.of();
        }
        Map<Long, String> labels = new LinkedHashMap<>();
        Map<Long, Long> counts = new HashMap<>();
        for (BulkDocumentRow row : bulkEditTargets()) {
            attachmentsOf(row).forEach((id, label) -> {
                labels.putIfAbsent(id, label);
                counts.merge(id, 1L, Long::sum);
            });
        }
        return labels.entrySet().stream()
                .map(entry -> new BulkAttachment(entry.getKey(), entry.getValue(), counts.get(entry.getKey())))
                .sorted(Comparator.comparing(BulkAttachment::getLabel, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }

    /** « 2/3 » beside an attachment some checked rows lack; nothing when all have it. */
    public String bulkAttachmentShare(BulkAttachment attachment) {
        int selected = bulkEditTargets().size();
        return attachment.getCount() < selected ? attachment.getCount() + "/" + selected : "";
    }

    /** Detaches the entity from every checked row that has it. */
    public void removeBulkAttachment(Long id) {
        if (id == null) {
            return;
        }
        syncSelectedRowIntoList();
        List<BulkDocumentRow> targets = bulkEditTargets();
        for (BulkDocumentRow row : targets) {
            sanitizeTargetLists(row);
            switch (bulkField) {
                case FIELD_RECORDING_UNITS -> row.setRecordingUnits(without(row.getRecordingUnits(), id, RecordingUnitSummaryDTO::getId));
                case FIELD_FINDS -> row.setFinds(without(row.getFinds(), id, SpecimenSummaryDTO::getId));
                case FIELD_PLACES -> row.setPlaces(without(row.getPlaces(), id, SpatialUnitDTO::getId));
                default -> {
                    return;
                }
            }
        }
        draftDirty = true;
    }

    private static <T> List<T> without(List<T> values, long id, ToLongFunction<T> idOf) {
        return values.stream()
                .filter(value -> idOf.applyAsLong(value) != id)
                .collect(Collectors.toCollection(ArrayList::new));
    }

    /** Id and label of the row's entities of the picked kind. */
    private Map<Long, String> attachmentsOf(BulkDocumentRow row) {
        Map<Long, String> found = new LinkedHashMap<>();
        switch (bulkField) {
            case FIELD_RECORDING_UNITS -> row.getRecordingUnits().forEach(ru -> found.put(ru.getId(), recordingUnitLabel(ru)));
            case FIELD_FINDS -> row.getFinds().forEach(find -> found.put(find.getId(), findLabel(find)));
            case FIELD_PLACES -> row.getPlaces().forEach(place -> found.put(place.getId(), placeLabel(place)));
            default -> {
                // Not an attachment field.
            }
        }
        return found;
    }

    private interface RowValues {
        List<ConceptAutocompleteDTO> read(BulkDocumentRow row, String input) throws NoConfigForFieldException;
    }

    private boolean isOffered(BulkDocumentRow row, ConceptAutocompleteDTO value, RowValues values) {
        try {
            return !isOutside(values.read(row, null), value);
        } catch (NoConfigForFieldException e) {
            return true;
        }
    }

    // ---- File list: filters and sort ----

    private static final String NO_TYPE_KEY = "none";
    private static final List<RowState> STATE_ORDER = List.of(RowState.READY, RowState.INCOMPLETE, RowState.DUPLICATE);

    /** What the status column shows. */
    public enum RowState { READY, INCOMPLETE, DUPLICATE }

    public RowState rowState(BulkDocumentRow row) {
        if (isRowReady(row)) {
            return RowState.READY;
        }
        return isFullDuplicate(row) ? RowState.DUPLICATE : RowState.INCOMPLETE;
    }

    /** The rows the table shows: those the filters keep, in the sorted order. */
    public List<BulkDocumentRow> getVisibleRows() {
        Set<String> typeFilter = activeTypeFilter();
        List<String> stateFilter = listState.getStates();
        List<BulkDocumentRow> visible = rows.stream()
                .filter(row -> listState.matchesName(row.getFileName()))
                .filter(row -> typeFilter.isEmpty()
                        || BulkRowListState.matchesChoice(listState.getTypeOperator(), typeFilter, typeKey(row)))
                // A row's state can cost a query: only read when a state is checked.
                .filter(row -> stateFilter == null || stateFilter.isEmpty()
                        || BulkRowListState.matchesChoice(listState.getStateOperator(), stateFilter, rowState(row).name()))
                .collect(Collectors.toCollection(ArrayList::new));
        String column = listState.getSortColumn();
        if (column != null) {
            Comparator<BulkDocumentRow> order = rowOrder(column);
            // The sort is stable: equal values stay in the order the files were added in.
            visible.sort(listState.isSortDescending() ? order.reversed() : order);
        }
        return visible;
    }

    private Comparator<BulkDocumentRow> rowOrder(String column) {
        return switch (column) {
            case "name" -> textOrder(BulkDocumentRow::getFileName);
            case BulkRowListState.TYPE -> textOrder(this::rowTypeLabel);
            case "targets" -> textOrder(this::firstTargetLabel);
            case "state" -> Comparator.comparingInt(row -> STATE_ORDER.indexOf(rowState(row)));
            default -> throw new IllegalArgumentException("Unknown sort column: " + column);
        };
    }

    /** Ignores case and accents; empty values come last in ascending order. */
    private static Comparator<BulkDocumentRow> textOrder(Function<BulkDocumentRow, String> value) {
        return Comparator.comparing(
                (BulkDocumentRow row) -> BulkRowListState.normalize(value.apply(row)),
                Comparator.<String, Boolean>comparing(String::isEmpty).thenComparing(Comparator.naturalOrder()));
    }

    private String rowTypeLabel(BulkDocumentRow row) {
        return row.getType() == null ? "" : typeLabel(row.getType());
    }

    private static String typeKey(BulkDocumentRow row) {
        Long id = conceptId(row.getType());
        return id == null ? NO_TYPE_KEY : String.valueOf(id);
    }

    /** The checked types some row still has: a type no row carries any more must not hide everything. */
    private Set<String> activeTypeFilter() {
        if (listState.getTypes() == null || listState.getTypes().isEmpty()) {
            return Set.of();
        }
        Set<String> present = rows.stream().map(DocumentBulkImportBean::typeKey).collect(Collectors.toSet());
        return listState.getTypes().stream().filter(present::contains).collect(Collectors.toSet());
    }

    /** The types carried by the files of the import, plus « no type » when some have none. */
    public List<SelectItem> getTypeFilterOptions() {
        Map<String, String> labels = new TreeMap<>();
        boolean untyped = false;
        for (BulkDocumentRow row : rows) {
            if (row.getType() == null) {
                untyped = true;
            } else {
                labels.put(typeKey(row), rowTypeLabel(row));
            }
        }
        List<SelectItem> options = labels.entrySet().stream()
                .sorted(Map.Entry.comparingByValue(String.CASE_INSENSITIVE_ORDER))
                .map(entry -> new SelectItem(entry.getKey(), entry.getValue()))
                .collect(Collectors.toCollection(ArrayList::new));
        if (untyped) {
            options.add(new SelectItem(NO_TYPE_KEY, langBean.msg("documents.bulk.filter.noType")));
        }
        return options;
    }

    public List<SelectItem> getStateFilterOptions() {
        return STATE_ORDER.stream()
                .map(state -> new SelectItem(state.name(),
                        langBean.msg("documents.bulk.status." + state.name().toLowerCase(Locale.ROOT))))
                .toList();
    }

    public void toggleSort(String column) {
        listState.toggleSort(column);
    }

    public void addFilter(String column) {
        listState.addFilter(column);
    }

    public void removeFilter(String column) {
        listState.removeFilter(column);
    }

    /** What a filter chip says after its column: the value, preceded by the operator when it is not the usual one. */
    public String filterSummary(String column) {
        return switch (column) {
            case BulkRowListState.NAME -> {
                if (!StringUtils.hasText(listState.getNameQuery())) {
                    yield "";
                }
                String prefix = BulkRowListState.NAME_STARTS_WITH.equals(listState.getNameMode())
                        ? langBean.msg("documents.bulk.filter.startsWith").toLowerCase(Locale.ROOT) + " "
                        : "";
                yield prefix + listState.getNameQuery().trim();
            }
            case BulkRowListState.TYPE ->
                    choiceSummary(listState.getTypeOperator(), listState.getTypes(), getTypeFilterOptions());
            case BulkRowListState.STATE ->
                    choiceSummary(listState.getStateOperator(), listState.getStates(), getStateFilterOptions());
            default -> "";
        };
    }

    private String choiceSummary(String operator, List<String> checked, List<SelectItem> options) {
        if (checked == null || checked.isEmpty()) {
            return "";
        }
        String labels = options.stream()
                .filter(option -> checked.contains(String.valueOf(option.getValue())))
                .map(SelectItem::getLabel)
                .collect(Collectors.joining(", "));
        if (labels.isEmpty() || !BulkRowListState.OP_NOT_IN.equals(operator)) {
            return labels;
        }
        return langBean.msg("documents.bulk.filter.isNot").toLowerCase(Locale.ROOT) + " " + labels;
    }

    /** Title of the detail panel: the name of the open file. Checking rows does not open them. */
    public String detailTitle() {
        return selectedRow == null ? langBean.msg("documents.bulk.detailTitle") : selectedRow.getFileName();
    }

    /** Targets that will receive a copy from {@link #selectedRow} (excludes the source). */
    public long getApplyTargetCount() {
        return resolveApplyTargets().size();
    }

    public boolean isApplyEnabled() {
        return selectedRow != null && getApplyTargetCount() > 0;
    }

    /** True when every row on screen is checked. */
    public boolean isAllMarked() {
        List<BulkDocumentRow> visible = getVisibleRows();
        return !visible.isEmpty() && visible.stream().allMatch(BulkDocumentRow::isMarked);
    }

    /** Checks or unchecks the rows on screen; those a filter hides keep their state. */
    public void setAllMarked(boolean marked) {
        getVisibleRows().forEach(row -> row.setMarked(marked));
    }

    public boolean isHeaderChecked() {
        return isAllMarked();
    }

    /**
     * Applies the header checkbox. Done here rather than in the setter: a request that merely decodes the table
     * would otherwise uncheck rows.
     */
    public void onHeaderCheck() {
        setAllMarked(headerChecked);
    }

    /**
     * Copies all editable fields from the focused row onto marked rows
     * (type, nature, description, projects, UE, finds, places).
     * Identifiers are re-suggested per target when the user has not edited them.
     */
    public void applyConceptsToMarked() {
        List<BulkDocumentRow> targets = resolveApplyTargets();
        if (targets.isEmpty()) {
            MessageUtils.displayErrorMessage(langBean, "documents.bulk.applyDisabled");
            return;
        }
        syncSelectedRowIntoList();
        BulkDocumentRow source = selectedRow;
        sanitizeTargetLists(source);
        for (BulkDocumentRow target : targets) {
            target.setType(source.getType());
            target.setNature(source.getNature());
            target.setDescription(source.getDescription());
            if (isProjectFieldLocked()) {
                ensureLockedProject(target);
            } else {
                target.setProjects(copyList(source.getProjects()));
            }
            target.setRecordingUnits(copyList(source.getRecordingUnits()));
            target.setFinds(copyList(source.getFinds()));
            target.setPlaces(copyList(source.getPlaces()));
            sanitizeTargetLists(target);
        }
        refreshIdentifiers();
        draftDirty = true;
        MessageUtils.displayInfoMessage(langBean, "documents.bulk.conceptsApplied", targets.size());
    }

    private List<BulkDocumentRow> resolveApplyTargets() {
        if (selectedRow == null) {
            return List.of();
        }
        String sourceKey = selectedRow.getClientKey();
        // Checked rows a filter hides are left alone: nothing is copied onto a file that is not on screen.
        return getVisibleRows().stream()
                .filter(BulkDocumentRow::isMarked)
                .filter(row -> sourceKey == null || !sourceKey.equals(row.getClientKey()))
                .toList();
    }

    private static <T> List<T> copyList(List<T> source) {
        if (source == null || source.isEmpty()) {
            return new ArrayList<>();
        }
        return new ArrayList<>(source);
    }

    /**
     * Marks the draft dirty when the selected row is edited (AJAX listeners).
     * Persistence happens on {@link #saveDraft()} or {@link #submit()}.
     */
    public void persistSelectedRow() {
        if (selectedRow != null) {
            ensureLockedProject(selectedRow);
            sanitizeTargetLists(selectedRow);
        }
        draftDirty = true;
    }

    /** Persists every row into the draft and keeps the dialog open. */
    public void saveDraft() {
        if (rows.isEmpty()) {
            MessageUtils.displayErrorMessage(langBean, "documents.bulk.noFiles");
            return;
        }
        syncSelectedRowIntoList();
        for (BulkDocumentRow row : rows) {
            sanitizeTargetLists(row);
            persistRow(row);
        }
        draftDirty = false;
        MessageUtils.displayInfoMessage(langBean, "documents.bulk.draft.saved");
    }

    /** Ensures edits on {@link #selectedRow} are visible on the summary row before persist. */
    private void syncSelectedRowIntoList() {
        if (selectedRow == null || selectedRow.getItemId() == null) {
            return;
        }
        sanitizeTargetLists(selectedRow);
        for (int i = 0; i < rows.size(); i++) {
            if (Objects.equals(rows.get(i).getItemId(), selectedRow.getItemId())) {
                rows.set(i, selectedRow);
                return;
            }
        }
    }

    public void persistRow(BulkDocumentRow row) {
        if (row == null || row.getItemId() == null) {
            return;
        }
        Long personId = currentPersonId();
        Long institutionId = currentInstitutionId();
        if (personId == null || institutionId == null) {
            return;
        }
        try {
            DocumentImportItem updated = draftService.updateItemMetadata(
                    personId, institutionId, row.getItemId(), toMetadata(row));
            BulkDocumentRow refreshed = toRow(updated);
            refreshed.setIdentifierEdited(row.isIdentifierEdited() || refreshed.isIdentifierEdited());
            refreshed.setSuggestedIdentifier(row.getSuggestedIdentifier());
            refreshed.setIdentifierAssignedAtImport(row.isIdentifierAssignedAtImport());
            replaceRowInList(refreshed);
            if (selectedRow != null && Objects.equals(selectedRow.getItemId(), refreshed.getItemId())) {
                selectedRow = refreshed;
            }
            draftUpdatedAt = OffsetDateTime.now();
        } catch (RuntimeException e) {
            log.warn("Unable to persist draft item {}: {}", row.getItemId(), e.getMessage());
        }
    }

    /**
     * Close request: confirm only when there are unsaved edits; otherwise just hide.
     * Does not abandon the persisted draft.
     */
    public void requestClose() {
        if (draftDirty) {
            PrimeFaces.current().executeScript("SiaBulkDocDialog.showCloseConfirm();");
        } else {
            PrimeFaces.current().executeScript("PF('bulkDocumentImportDiag').hide();");
        }
    }

    /**
     * « Annuler » confirmed: the whole draft goes, its files included, and the dialog closes empty.
     */
    public void abandonAndClose() {
        Long personId = currentPersonId();
        Long institutionId = currentInstitutionId();
        if (personId != null && institutionId != null) {
            draftService.abandonDraft(personId, institutionId);
        }
        rows = new ArrayList<>();
        listState = new BulkRowListState();
        selectedRow = null;
        draftUpdatedAt = null;
        draftDirty = false;
        reportVisible = false;
        reportLines = new ArrayList<>();
        PrimeFaces.current().executeScript("PF('bulkDocumentImportDiag').hide();");
    }

    /**
     * User confirmed discarding unsaved edits: reload last saved draft and close.
     * Persisted draft remains available for later resume.
     */
    public void discardUnsavedAndClose() {
        reloadRowsFromDraft();
        draftDirty = false;
    }

    private void replaceRowInList(BulkDocumentRow refreshed) {
        for (int i = 0; i < rows.size(); i++) {
            if (Objects.equals(rows.get(i).getItemId(), refreshed.getItemId())) {
                rows.set(i, refreshed);
                return;
            }
        }
    }

    private DocumentImportDraftService.ItemMetadata toMetadata(BulkDocumentRow row) {
        sanitizeTargetLists(row);
        return new DocumentImportDraftService.ItemMetadata(
                row.getIdentifier(),
                row.isIdentifierEdited(),
                row.getTitle(),
                conceptId(row.getFormat()),
                conceptId(row.getType()),
                conceptId(row.getNature()),
                row.getDescription(),
                row.getProjects().stream().map(ActionUnitDTO::getId).filter(Objects::nonNull).collect(Collectors.toSet()),
                row.getRecordingUnits().stream().map(RecordingUnitSummaryDTO::getId).filter(Objects::nonNull).collect(Collectors.toSet()),
                row.getFinds().stream().map(SpecimenSummaryDTO::getId).filter(Objects::nonNull).collect(Collectors.toSet()),
                row.getPlaces().stream().map(SpatialUnitDTO::getId).filter(Objects::nonNull).collect(Collectors.toSet())
        );
    }

    private static Long conceptId(ConceptAutocompleteDTO dto) {
        return dto == null || dto.concept() == null ? null : dto.concept().getId();
    }

    /** Reloads last saved draft (discards unsaved UI edits). Prefer {@link #requestClose()}. */
    public void cancel() {
        discardUnsavedAndClose();
    }

    public void removeRow(BulkDocumentRow row) {
        if (row == null) {
            return;
        }
        Long personId = currentPersonId();
        Long institutionId = currentInstitutionId();
        if (personId != null && institutionId != null && row.getItemId() != null) {
            try {
                draftService.removeItem(personId, institutionId, row.getItemId());
            } catch (RuntimeException e) {
                log.warn("Unable to remove draft item {}: {}", row.getItemId(), e.getMessage());
            }
        }
        String key = row.getClientKey();
        rows.removeIf(r -> key != null && key.equals(r.getClientKey()));
        if (selectedRow != null && key != null && key.equals(selectedRow.getClientKey())) {
            selectedRow = rows.isEmpty() ? null : rows.get(Math.min(rows.size() - 1, 0));
        }
        refreshIdentifiers();
        draftUpdatedAt = OffsetDateTime.now();
    }

    public int countTargets(BulkDocumentRow row) {
        if (row == null) {
            return 0;
        }
        return countTyped(row.getProjects(), ActionUnitDTO.class)
                + countTyped(row.getRecordingUnits(), RecordingUnitSummaryDTO.class)
                + countTyped(row.getFinds(), SpecimenSummaryDTO.class)
                + countTyped(row.getPlaces(), SpatialUnitDTO.class);
    }

    private static int countTyped(List<?> values, Class<?> type) {
        if (values == null || values.isEmpty()) {
            return 0;
        }
        int n = 0;
        for (Object o : values) {
            if (type.isInstance(o)) {
                n++;
            }
        }
        return n;
    }

    public boolean hasNoTargets(BulkDocumentRow row) {
        return countTargets(row) == 0;
    }

    /** True when the row is attached to nothing but the import's project, which the list does not repeat. */
    public boolean hasNoAttachments(BulkDocumentRow row) {
        return targetLabels(row).isEmpty();
    }

    /** Name of the first target, shown in the list; the others are counted by {@link #otherTargetsCount}. */
    public String firstTargetLabel(BulkDocumentRow row) {
        List<String> labels = targetLabels(row);
        return labels.isEmpty() ? "" : labels.get(0);
    }

    public int otherTargetsCount(BulkDocumentRow row) {
        return Math.max(0, targetLabels(row).size() - 1);
    }

    /** Every target, one per line. */
    public String allTargetsTooltip(BulkDocumentRow row) {
        return String.join("\n", targetLabels(row));
    }

    /**
     * The labels of what a row is attached to: recording units, finds, then places. The project is left out: every
     * row of the import has the same one, named in the dialog's title.
     */
    private List<String> targetLabels(BulkDocumentRow row) {
        if (row == null) {
            return List.of();
        }
        List<String> labels = new ArrayList<>();
        addLabels(labels, row.getRecordingUnits(), RecordingUnitSummaryDTO.class, this::recordingUnitLabel);
        addLabels(labels, row.getFinds(), SpecimenSummaryDTO.class, this::findLabel);
        addLabels(labels, row.getPlaces(), SpatialUnitDTO.class, this::placeLabel);
        return labels;
    }

    /** Skips what is not of the expected type, see {@link #sanitizeTargetLists}. */
    private static <T> void addLabels(List<String> labels, List<?> values, Class<T> type, Function<T, String> label) {
        if (values == null) {
            return;
        }
        for (Object value : values) {
            if (type.isInstance(value)) {
                labels.add(label.apply(type.cast(value)));
            }
        }
    }

    private String recordingUnitLabel(RecordingUnitSummaryDTO ru) {
        if (ru == null) {
            return "";
        }
        return ru.getFullIdentifier() != null ? ru.getFullIdentifier() : "#" + ru.getId();
    }

    private String findLabel(SpecimenSummaryDTO find) {
        if (find == null) {
            return "";
        }
        return find.getFullIdentifier() != null ? find.getFullIdentifier() : "#" + find.getId();
    }

    private String placeLabel(SpatialUnitDTO place) {
        if (place == null) {
            return "";
        }
        return place.getName() != null ? place.getName() : "#" + place.getId();
    }

    /**
     * AutoComplete/selectCheckboxMenu can leave raw Strings in typed lists when converters are
     * missing or fail; drop anything that is not the expected DTO type.
     */
    @SuppressWarnings("rawtypes")
    private void sanitizeTargetLists(BulkDocumentRow row) {
        if (row == null) {
            return;
        }
        if (row.getProjects() != null) {
            List cleaned = new ArrayList<>();
            for (Object o : (List) row.getProjects()) {
                if (o instanceof ActionUnitDTO dto) {
                    cleaned.add(dto);
                }
            }
            row.setProjects(cleaned);
        }
        if (row.getRecordingUnits() != null) {
            List cleaned = new ArrayList<>();
            for (Object o : (List) row.getRecordingUnits()) {
                if (o instanceof RecordingUnitSummaryDTO dto) {
                    cleaned.add(dto);
                }
            }
            row.setRecordingUnits(cleaned);
        }
        if (row.getFinds() != null) {
            List cleaned = new ArrayList<>();
            for (Object o : (List) row.getFinds()) {
                if (o instanceof SpecimenSummaryDTO dto) {
                    cleaned.add(dto);
                }
            }
            row.setFinds(cleaned);
        }
        if (row.getPlaces() != null) {
            List cleaned = new ArrayList<>();
            for (Object o : (List) row.getPlaces()) {
                if (o instanceof SpatialUnitDTO dto) {
                    cleaned.add(dto);
                }
            }
            row.setPlaces(cleaned);
        }
    }

    public String targetSummary(BulkDocumentRow row) {
        if (row == null) {
            return "";
        }
        List<String> parts = new ArrayList<>();
        if (!row.getProjects().isEmpty()) {
            parts.add(langBean.msg("documents.bulk.summary.projects", row.getProjects().size()));
        }
        if (!row.getRecordingUnits().isEmpty()) {
            parts.add(langBean.msg("documents.bulk.summary.recordingUnits", row.getRecordingUnits().size()));
        }
        if (!row.getFinds().isEmpty()) {
            parts.add(langBean.msg("documents.bulk.summary.finds", row.getFinds().size()));
        }
        if (!row.getPlaces().isEmpty()) {
            parts.add(langBean.msg("documents.bulk.summary.places", row.getPlaces().size()));
        }
        if (parts.isEmpty()) {
            return langBean.msg("documents.bulk.summary.noTargets");
        }
        return String.join(" · ", parts);
    }

    public boolean isRowReady(BulkDocumentRow row) {
        if (row == null) {
            return false;
        }
        return row.getType() != null
                && StringUtils.hasText(row.getTitle())
                && hasIdentifier(row)
                && countTargets(row) > 0
                && row.getItemId() != null
                && StringUtils.hasText(row.getMd5Sum())
                && !isFullDuplicate(row);
    }

    private static boolean hasIdentifier(BulkDocumentRow row) {
        return StringUtils.hasText(row.getIdentifier()) || row.isIdentifierAssignedAtImport();
    }

    /**
     * True si le fichier est déjà rattaché à toutes les cibles sélectionnées (rien à créer).
     */
    public boolean isFullDuplicate(BulkDocumentRow row) {
        if (row == null || !StringUtils.hasText(row.getMd5Sum()) || countTargets(row) == 0) {
            return false;
        }
        return countNewTargets(row, row.getMd5Sum(), Set.of()) == 0;
    }

    public String rowReadinessLabel(BulkDocumentRow row) {
        if (isRowReady(row)) {
            return langBean.msg("documents.bulk.status.ready");
        }
        if (row == null) {
            return "";
        }
        if (row.getType() == null) {
            return langBean.msg("documents.typeRequired");
        }
        if (!StringUtils.hasText(row.getTitle())) {
            return langBean.msg("documents.bulk.titleRequired");
        }
        if (!hasIdentifier(row)) {
            return langBean.msg("documents.bulk.identifierRequired");
        }
        if (countTargets(row) == 0) {
            return langBean.msg("documents.bulk.targetRequired");
        }
        if (isFullDuplicate(row)) {
            return langBean.msg("documents.bulk.alreadyExists");
        }
        return langBean.msg("documents.bulk.status.incomplete");
    }

    public long readyCount() {
        return rows.stream().filter(this::isRowReady).count();
    }

    /** « Envoyer les N fiches prêtes »: only the ready ones are sent. */
    public String submitLabel() {
        long ready = readyCount();
        if (ready == 0) {
            return langBean.msg("documents.bulk.submit");
        }
        return ready == 1
                ? langBean.msg("documents.bulk.submitOne")
                : langBean.msg("documents.bulk.submitMany", ready);
    }

    public boolean isSubmitEnabled() {
        return readyCount() > 0;
    }

    /** Save-as-draft is offered while at least one document is incomplete. */
    public boolean isSaveDraftEnabled() {
        return !rows.isEmpty() && rows.stream().anyMatch(row -> !isRowReady(row));
    }

    public List<ConceptAutocompleteDTO> autocompleteType(String input) {
        return typesFor(selectedRow, input);
    }

    private List<ConceptAutocompleteDTO> typesFor(BulkDocumentRow row, String input) {
        Long projectId = resolveTypeCatalogProjectId(row);
        if (projectId == null) {
            return List.of();
        }
        List<Concept> configured = tableFieldConfigService.listConfiguredTypeConcepts(
                projectId, ConfigurableTable.DOCUMENT);
        if (configured.isEmpty()) {
            return List.of();
        }
        Map<Long, ConceptAutocompleteDTO> described =
                conceptDescriptionService.describeAll(configured, languageCode());
        String needle = input == null ? "" : input.trim().toLowerCase(Locale.ROOT);
        return configured.stream()
                .map(concept -> {
                    ConceptAutocompleteDTO rich = described.get(concept.getId());
                    return rich != null ? rich : toAutocomplete(concept);
                })
                .filter(Objects::nonNull)
                .filter(dto -> matchesTypeQuery(dto, needle))
                .sorted(Comparator.comparing(this::typeLabel, String.CASE_INSENSITIVE_ORDER))
                .limit(AUTOCOMPLETE_LIMIT)
                .toList();
    }

    private Long resolveTypeCatalogProjectId(BulkDocumentRow row) {
        if (row != null && row.getProjects() != null) {
            for (ActionUnitDTO project : row.getProjects()) {
                if (project != null && project.getId() != null) {
                    return project.getId();
                }
            }
        }
        return defaultProject != null ? defaultProject.getId() : null;
    }

    private static boolean matchesTypeQuery(ConceptAutocompleteDTO dto, String needle) {
        if (needle.isEmpty()) {
            return true;
        }
        String label = dto.getConceptLabelToDisplay() == null
                ? null
                : dto.getConceptLabelToDisplay().getLabel();
        if (label != null && label.toLowerCase(Locale.ROOT).contains(needle)) {
            return true;
        }
        if (dto.getOriginalPrefLabel() != null
                && dto.getOriginalPrefLabel().toLowerCase(Locale.ROOT).contains(needle)) {
            return true;
        }
        return dto.getAltLabels() != null
                && dto.getAltLabels().stream()
                .anyMatch(alt -> alt != null && alt.toLowerCase(Locale.ROOT).contains(needle));
    }

    private String typeLabel(ConceptAutocompleteDTO dto) {
        if (dto.getConceptLabelToDisplay() != null
                && StringUtils.hasText(dto.getConceptLabelToDisplay().getLabel())) {
            return dto.getConceptLabelToDisplay().getLabel();
        }
        return dto.getOriginalPrefLabel() == null ? "" : dto.getOriginalPrefLabel();
    }

    /**
     * Natures offered for the focused row, resolved as the document fiche resolves its "Nature du support" field
     * (rule RELATED_TO_TYPE of the socle commun): the natures the thesaurus relates to the row's type, within
     * the configuration of the row's project; the field's whole list when there is no type yet or when the type
     * is related to none of them.
     */
    public List<ConceptAutocompleteDTO> autocompleteNature(String input) throws NoConfigForFieldException {
        return naturesFor(selectedRow, input);
    }

    /** The « Format du fichier » values offered for the focused row, resolved like its natures. */
    public List<ConceptAutocompleteDTO> autocompleteFormat(String input) throws NoConfigForFieldException {
        return formatsFor(selectedRow, input);
    }

    private List<ConceptAutocompleteDTO> formatsFor(BulkDocumentRow row, String input) throws NoConfigForFieldException {
        Long projectId = resolveTypeCatalogProjectId(row);
        Concept type = row == null ? null : resolveConcept(row.getType());
        Optional<List<ConceptAutocompleteDTO>> related = relatedToType(type, Document.FORMAT_FIELD_CODE, input, projectId);
        if (related.isPresent()) {
            return related.get();
        }
        return fieldConfigurationService.fetchAutocomplete(
                sessionSettingsBean.getUserInfo(), Document.FORMAT_FIELD_CODE, input, projectId);
    }

    /** The values the thesaurus relates to the type; empty when it relates none and the whole list stands. */
    private Optional<List<ConceptAutocompleteDTO>> relatedToType(Concept type, String fieldCode, String input, Long projectId)
            throws NoConfigForFieldException {
        if (type == null) {
            return Optional.empty();
        }
        List<ConceptAutocompleteDTO> related = fieldConfigurationService.fetchAutocompleteRelated(
                sessionSettingsBean.getUserInfo(), fieldCode, type, null, projectId);
        if (related.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(StringUtils.hasText(input)
                ? fieldConfigurationService.fetchAutocompleteRelated(
                        sessionSettingsBean.getUserInfo(), fieldCode, type, input.trim(), projectId)
                : related);
    }

    /**
     * Gives a row without a format the one its extension stands for, when the list offered to it has exactly one.
     * Nothing is set otherwise: the field then waits for the user.
     */
    private void assignFormatFromExtension(BulkDocumentRow row) {
        String extension = row == null ? null : DocumentImportDraftService.extensionOf(row.getFileName());
        if (extension == null || row.getFormat() != null) {
            return;
        }
        try {
            BulkFileFormatMatcher.match(extension, formatsFor(row, null)).ifPresent(row::setFormat);
        } catch (NoConfigForFieldException | RuntimeException e) {
            log.debug("No format could be guessed for {}", row.getFileName(), e);
        }
    }

    private List<ConceptAutocompleteDTO> naturesFor(BulkDocumentRow row, String input) throws NoConfigForFieldException {
        Long projectId = resolveTypeCatalogProjectId(row);
        Concept type = row == null ? null : resolveConcept(row.getType());
        Optional<List<ConceptAutocompleteDTO>> related = relatedToType(type, Document.NATURE_FIELD_CODE, input, projectId);
        if (related.isPresent()) {
            return related.get();
        }
        return fieldConfigurationService.fetchAutocomplete(
                DocumentForm.supportNaturesField(), input, projectId, type == null ? null : type.getId());
    }

    public void onTypeChange() {
        clearNatureOutsideList(selectedRow);
        reassignFormat(selectedRow);
        refreshIdentifierAndPersistSelectedRow();
    }

    /** Drops a format the row's new type or project does not offer, then guesses one again if it has none. */
    private void reassignFormat(BulkDocumentRow row) {
        if (row == null) {
            return;
        }
        if (row.getFormat() != null) {
            try {
                if (isOutside(formatsFor(row, null), row.getFormat())) {
                    row.setFormat(null);
                }
            } catch (NoConfigForFieldException e) {
                return;
            }
        }
        assignFormatFromExtension(row);
    }

    /** False when the list may be truncated at the result limit: absence then proves nothing. */
    private boolean isOutside(List<ConceptAutocompleteDTO> offered, ConceptAutocompleteDTO value) {
        if (offered.size() >= fieldConfigurationService.resultLimit()) {
            return false;
        }
        Long id = conceptId(value);
        return offered.stream()
                .noneMatch(dto -> dto.concept() != null && Objects.equals(dto.concept().getId(), id));
    }

    /**
     * Type or project changed: drops the row's nature when it is no longer among those offered.
     * Kept when the list cannot be read whole (no configuration, or truncated at the result limit).
     */
    private void clearNatureOutsideList(BulkDocumentRow row) {
        if (row == null || row.getNature() == null) {
            return;
        }
        try {
            if (isOutside(naturesFor(row, null), row.getNature())) {
                row.setNature(null);
            }
        } catch (NoConfigForFieldException e) {
            // No configuration to check against: the nature stays.
        }
    }

    /** Same limit as the fiche's preview (FileCell): a larger file is not read just to be shown. */
    private static final long PREVIEW_MAX_BYTES = 10L * 1024 * 1024;

    /** Why the open file has no preview. */
    public String previewUnavailableLabel() {
        boolean tooLarge = selectedRow != null && selectedRow.getFileSize() > PREVIEW_MAX_BYTES
                && DocumentImportDraftService.previewType(selectedRow.getFileName()) != null;
        return langBean.msg(tooLarge ? "documents.bulk.preview.tooLarge" : "documents.bulk.preview.none");
    }

    /** « image » or « pdf » when the open file can be previewed, otherwise empty. */
    public String previewKind() {
        String type = selectedRow == null || selectedRow.getItemId() == null
                ? null
                : DocumentImportDraftService.previewType(selectedRow.getFileName());
        if (type == null || selectedRow.getFileSize() > PREVIEW_MAX_BYTES) {
            return "";
        }
        return type.startsWith("image/") ? "image" : "pdf";
    }

    public int maxTitleLength() {
        return Document.MAX_TITLE_LENGTH;
    }

    public void onIdentifierInput() {
        if (selectedRow == null) {
            return;
        }
        // The event also fires when the field is only tabbed through: that must not freeze the identifier.
        String typed = StringUtils.hasText(selectedRow.getIdentifier()) ? selectedRow.getIdentifier() : null;
        if (!selectedRow.isIdentifierEdited() && Objects.equals(typed, selectedRow.getSuggestedIdentifier())) {
            return;
        }
        selectedRow.setIdentifierEdited(true);
        selectedRow.setIdentifierAssignedAtImport(false);
        persistSelectedRow();
    }

    /** The button next to the identifier: drops what was typed and goes back to the project's format. */
    public void regenerateIdentifier() {
        if (selectedRow == null || selectedRow.getType() == null) {
            return;
        }
        selectedRow.setIdentifierEdited(false);
        refreshIdentifiers();
        persistSelectedRow();
    }

    public String identifierPlaceholder() {
        if (selectedRow == null) {
            return "";
        }
        if (selectedRow.getType() == null) {
            return langBean.msg("documents.bulk.identifierNeedsType");
        }
        return selectedRow.isIdentifierAssignedAtImport()
                ? langBean.msg("documents.bulk.identifierAtImport")
                : "";
    }

    /**
     * The project was chosen (or changed) in the dialog: every file goes into it, so each row takes it,
     * gets its identifier re-suggested unless edited, and loses a nature that project no longer offers.
     */
    public void onProjectsChange() {
        if (projectFromContext) {
            return;
        }
        syncSelectedRowIntoList();
        for (BulkDocumentRow row : rows) {
            if (isProjectFieldLocked()) {
                ensureLockedProject(row);
            } else {
                row.setProjects(new ArrayList<>());
            }
            clearNatureOutsideList(row);
            reassignFormat(row);
        }
        refreshIdentifiers();
        draftDirty = true;
    }

    /** UE / mobiliers changed: refresh the attachment-based identifier when not manually edited. */
    public void onAttachmentTargetsChange() {
        refreshIdentifierAndPersistSelectedRow();
    }

    /** Recomputes the identifiers not typed by hand, then marks the draft dirty. */
    private void refreshIdentifierAndPersistSelectedRow() {
        if (selectedRow == null) {
            return;
        }
        refreshIdentifiers();
        persistSelectedRow();
    }

    /**
     * Gives every row whose identifier was not typed the one the project's format would give it, in the order of
     * the import, which is the order they are created in. All of them at once: the generator reserves nothing, so
     * each row must skip the numbers shown to the others.
     */
    private void refreshIdentifiers() {
        List<BulkDocumentRow> all = new ArrayList<>(rows);
        if (selectedRow != null && all.stream().noneMatch(row -> row == selectedRow)) {
            all.add(selectedRow);
        }
        Set<String> reserved = all.stream()
                .filter(BulkDocumentRow::isIdentifierEdited)
                .map(BulkDocumentRow::getIdentifier)
                .filter(StringUtils::hasText)
                .collect(Collectors.toCollection(HashSet::new));
        for (BulkDocumentRow row : all) {
            if (!row.isIdentifierEdited()) {
                refreshSuggestedIdentifier(row, reserved);
                if (StringUtils.hasText(row.getIdentifier())) {
                    reserved.add(row.getIdentifier());
                }
            }
        }
    }

    /** Nothing before the type is chosen: the project's format may differ from one type to another. */
    private void refreshSuggestedIdentifier(BulkDocumentRow row, Set<String> reserved) {
        row.setIdentifier(null);
        row.setSuggestedIdentifier(null);
        row.setIdentifierAssignedAtImport(false);
        if (row.getType() == null) {
            return;
        }
        ensureLockedProject(row);
        ActionUnitDTO project = resolveProjectForNaming(row);
        if (project == null) {
            return;
        }
        try {
            Document document = new Document();
            document.setActionUnit(actionUnitMapper.invertConvert(project));
            document.setType(resolveConcept(row.getType()));
            String suggested = documentService.suggestIdentifier(document, reserved);
            row.setIdentifier(suggested);
            row.setSuggestedIdentifier(suggested);
            row.setIdentifierAssignedAtImport(suggested == null);
        } catch (RuntimeException e) {
            // A faulty format or an exhausted range: the identifier stays empty, to be typed.
            log.warn("Could not suggest document identifier for bulk row {}", row.getItemId(), e);
        }
    }

    /**
     * Project used for the identifier: the import's project when there is one, otherwise the first project
     * on the row. Reloaded when the DTO lacks its full identifier, which the format may use.
     */
    private ActionUnitDTO resolveProjectForNaming(BulkDocumentRow row) {
        ActionUnitDTO project = null;
        if (isProjectFieldLocked()) {
            project = defaultProject;
        } else if (row.getProjects() != null && !row.getProjects().isEmpty()) {
            project = row.getProjects().get(0);
        }
        if (project == null || project.getId() == null) {
            return null;
        }
        if (StringUtils.hasText(project.getFullIdentifier())) {
            return project;
        }
        try {
            ActionUnitDTO reloaded = actionUnitService.findById(project.getId());
            return reloaded != null ? reloaded : project;
        } catch (RuntimeException e) {
            log.debug("Unable to reload project {} for identifier suggestion", project.getId(), e);
            return project;
        }
    }

    private String languageCode() {
        UserInfo info = sessionSettingsBean.getUserInfo();
        return info != null && StringUtils.hasText(info.getLang()) ? info.getLang() : "fr";
    }

    public List<ActionUnitDTO> completeProject(String query) {
        InstitutionDTO institution = sessionSettingsBean.getSelectedInstitution();
        if (institution == null) {
            return List.of();
        }
        return actionUnitService.findMatchingInInstitutionByName(institution, query, AUTOCOMPLETE_LIMIT);
    }

    public List<RecordingUnitSummaryDTO> completeRecordingUnit(String query) {
        InstitutionDTO institution = sessionSettingsBean.getSelectedInstitution();
        if (institution == null) {
            return List.of();
        }
        return recordingUnitService.findMatchingInInstitutionByFullIdentifier(institution, query, AUTOCOMPLETE_LIMIT);
    }

    public List<SpecimenSummaryDTO> completeFind(String query) {
        InstitutionDTO institution = sessionSettingsBean.getSelectedInstitution();
        if (institution == null) {
            return List.of();
        }
        return specimenService.findMatchingInInstitutionByFullIdentifier(institution, query, AUTOCOMPLETE_LIMIT);
    }

    public List<SpatialUnitDTO> completePlace(String query) {
        InstitutionDTO institution = sessionSettingsBean.getSelectedInstitution();
        if (institution == null) {
            return List.of();
        }
        return spatialUnitService.findMatchingInInstitutionByName(institution, query, AUTOCOMPLETE_LIMIT);
    }

    public void submit() {
        reportLines = new ArrayList<>();
        if (rows.isEmpty()) {
            MessageUtils.displayErrorMessage(langBean, "documents.bulk.noFiles");
            return;
        }
        syncSelectedRowIntoList();
        // Persist latest edits before sending.
        for (BulkDocumentRow row : rows) {
            persistRow(row);
        }
        draftDirty = false;
        if (!isSubmitEnabled()) {
            MessageUtils.displayErrorMessage(langBean, "documents.bulk.notAllReady");
            return;
        }

        UserInfo userInfo = sessionSettingsBean.getUserInfo();
        Long personId = currentPersonId();
        Long institutionId = currentInstitutionId();
        int created = 0;
        int failed = 0;
        int keptIncomplete = 0;
        Set<String> linkedInBatch = new HashSet<>();
        List<BulkDocumentRow> remaining = new ArrayList<>();

        List<BulkDocumentRow> sendingOrder = rows.stream()
                .sorted(Comparator.comparing(row -> !row.isIdentifierEdited()))
                .toList();
        for (BulkDocumentRow row : sendingOrder) {
            if (!isRowReady(row)) {
                keptIncomplete++;
                remaining.add(row);
                reportLines.add(row.getFileName() + " — " + langBean.msg("documents.bulk.status.pending"));
                continue;
            }
            String outcome = processRow(userInfo, row, linkedInBatch);
            reportLines.add(row.getFileName() + " — " + outcome);
            if (outcome.startsWith("OK")) {
                created++;
                if (personId != null && institutionId != null && row.getItemId() != null) {
                    draftService.removeItemAfterSuccessfulSubmit(personId, institutionId, row.getItemId());
                }
            } else {
                failed++;
                remaining.add(row);
                if (personId != null && institutionId != null && row.getItemId() != null) {
                    draftService.markItemError(personId, institutionId, row.getItemId(), outcome);
                }
            }
        }

        remaining.sort(Comparator.comparingInt(rows::indexOf));
        rows = remaining;
        selectedRow = rows.isEmpty() ? null : rows.get(0);
        refreshIdentifiers();
        reportVisible = true;
        displaySubmitSummary(created, failed, keptIncomplete);

        if (created > 0 && actionOnComplete != null) {
            actionOnComplete.apply();
        }

        if (rows.isEmpty()) {
            PrimeFaces.current().executeScript(
                    "if (PF('buiBulkSubmit')) { PF('buiBulkSubmit').hide(); } PF('bulkDocumentImportDiag').hide()");
        } else {
            PrimeFaces.current().ajax().update("bulkDocumentImport");
        }
    }

    private void displaySubmitSummary(int created, int failed, int pending) {
        if (failed == 0 && pending == 0) {
            MessageUtils.displayInfoMessage(langBean, "documents.bulk.doneOk", created);
        } else if (failed == 0) {
            MessageUtils.displayInfoMessage(langBean, "documents.bulk.doneWithPending", created, pending);
        } else if (pending == 0) {
            MessageUtils.displayInfoMessage(langBean, "documents.bulk.done", created, failed);
        } else {
            MessageUtils.displayInfoMessage(langBean, "documents.bulk.donePartial", created, failed, pending);
        }
    }

    private String processRow(UserInfo userInfo, BulkDocumentRow row, Set<String> linkedInBatch) {
        if (row.getType() == null) {
            return langBean.msg("documents.typeRequired");
        }
        if (row.getItemId() == null) {
            return langBean.msg("documents.nofileset");
        }
        boolean hasTarget = !row.getProjects().isEmpty()
                || !row.getRecordingUnits().isEmpty()
                || !row.getFinds().isEmpty()
                || !row.getPlaces().isEmpty();
        if (!hasTarget) {
            return langBean.msg("documents.bulk.targetRequired");
        }

        Long personId = currentPersonId();
        Long institutionId = currentInstitutionId();
        byte[] fileContent;
        try {
            fileContent = draftService.readFileBytes(personId, institutionId, row.getItemId());
        } catch (IOException e) {
            log.error("IO error reading draft file for item {}", row.getItemId(), e);
            return "IO error";
        }
        if (fileContent == null || fileContent.length == 0) {
            return langBean.msg("documents.nofileset");
        }
        if (!StringUtils.hasText(row.getMd5Sum())) {
            row.setMd5Sum(DocumentUtils.md5(fileContent));
        }
        String md5 = row.getMd5Sum();

        int newTargets = countNewTargets(row, md5, linkedInBatch);
        if (newTargets == 0) {
            return langBean.msg("documents.bulk.alreadyExists");
        }

        Document document = buildDocument(row);
        try (InputStream inputStream = new ByteArrayInputStream(fileContent)) {
            document = documentService.saveFile(userInfo, document, inputStream, servletContext.getContextPath());
        } catch (InvalidFileTypeException e) {
            return langBean.msg("documents.unsupportedtype");
        } catch (InvalidFileSizeException e) {
            return langBean.msg("documents.toolarge");
        } catch (DataIntegrityViolationException e) {
            log.warn("Duplicate document rejected by database for {}", row.getFileName(), e);
            return langBean.msg("documents.bulk.alreadyExists");
        } catch (IOException e) {
            log.error("IO error on bulk document upload", e);
            return "IO error";
        }

        int linked = 0;
        int skipped = 0;
        List<String> errors = new ArrayList<>();
        Long owningProjectId = document.getActionUnit() != null ? document.getActionUnit().getId() : null;

        for (ActionUnitDTO project : row.getProjects()) {
            String key = targetKey(md5, "projects", project.getId());
            if (owningProjectId != null && Objects.equals(owningProjectId, project.getId())) {
                // Already attached as the document's owning project by saveFile.
                linked++;
                linkedInBatch.add(key);
            } else if (linkedInBatch.contains(key) || documentService.existInActionUnitByHash(project, md5)) {
                skipped++;
            } else {
                LinkOutcome out = linkProject(userInfo, document, project);
                if (out == LinkOutcome.LINKED) {
                    linked++;
                    linkedInBatch.add(key);
                } else if (out == LinkOutcome.SKIPPED) {
                    skipped++;
                    linkedInBatch.add(key);
                } else {
                    errors.add("project/" + project.getId());
                }
            }
        }
        for (RecordingUnitSummaryDTO summary : row.getRecordingUnits()) {
            String key = targetKey(md5, "recording-units", summary.getId());
            RecordingUnitDTO ru = recordingUnitService.findById(summary.getId());
            if (linkedInBatch.contains(key) || documentService.existInRecordingUnitByHash(ru, md5)) {
                skipped++;
                continue;
            }
            LinkOutcome out = linkRecordingUnit(userInfo, document, ru);
            if (out == LinkOutcome.LINKED) {
                linked++;
                linkedInBatch.add(key);
            } else if (out == LinkOutcome.SKIPPED) {
                skipped++;
                linkedInBatch.add(key);
            } else {
                errors.add("recording-unit/" + summary.getId());
            }
        }
        for (SpecimenSummaryDTO summary : row.getFinds()) {
            String key = targetKey(md5, "finds", summary.getId());
            SpecimenDTO specimen = specimenService.findById(summary.getId());
            if (linkedInBatch.contains(key) || documentService.existInSpecimenByHash(specimen, md5)) {
                skipped++;
                continue;
            }
            LinkOutcome out = linkFind(userInfo, document, specimen);
            if (out == LinkOutcome.LINKED) {
                linked++;
                linkedInBatch.add(key);
            } else if (out == LinkOutcome.SKIPPED) {
                skipped++;
                linkedInBatch.add(key);
            } else {
                errors.add("find/" + summary.getId());
            }
        }
        for (SpatialUnitDTO place : row.getPlaces()) {
            String key = targetKey(md5, "places", place.getId());
            if (linkedInBatch.contains(key) || documentService.existInSpatialUnitByHash(place, md5)) {
                skipped++;
                continue;
            }
            LinkOutcome out = linkPlace(userInfo, document, place);
            if (out == LinkOutcome.LINKED) {
                linked++;
                linkedInBatch.add(key);
            } else if (out == LinkOutcome.SKIPPED) {
                skipped++;
                linkedInBatch.add(key);
            } else {
                errors.add("place/" + place.getId());
            }
        }

        if (linked == 0 && !errors.isEmpty()) {
            return "FAILED: " + String.join(", ", errors);
        }
        if (linked == 0) {
            return langBean.msg("documents.bulk.alreadyExists");
        }
        StringBuilder ok = new StringBuilder("OK (linked=").append(linked).append(", skipped=").append(skipped).append(")");
        if (!errors.isEmpty()) {
            ok.append("; refused: ").append(String.join(", ", errors));
        }
        return ok.toString();
    }

    private int countNewTargets(BulkDocumentRow row, String md5, Set<String> linkedInBatch) {
        int count = 0;
        for (ActionUnitDTO project : row.getProjects()) {
            String key = targetKey(md5, "projects", project.getId());
            if (!linkedInBatch.contains(key) && !documentService.existInActionUnitByHash(project, md5)) {
                count++;
            }
        }
        for (RecordingUnitSummaryDTO summary : row.getRecordingUnits()) {
            String key = targetKey(md5, "recording-units", summary.getId());
            if (linkedInBatch.contains(key)) {
                continue;
            }
            RecordingUnitDTO ru = recordingUnitService.findById(summary.getId());
            if (!documentService.existInRecordingUnitByHash(ru, md5)) {
                count++;
            }
        }
        for (SpecimenSummaryDTO summary : row.getFinds()) {
            String key = targetKey(md5, "finds", summary.getId());
            if (linkedInBatch.contains(key)) {
                continue;
            }
            SpecimenDTO specimen = specimenService.findById(summary.getId());
            if (!documentService.existInSpecimenByHash(specimen, md5)) {
                count++;
            }
        }
        for (SpatialUnitDTO place : row.getPlaces()) {
            String key = targetKey(md5, "places", place.getId());
            if (!linkedInBatch.contains(key) && !documentService.existInSpatialUnitByHash(place, md5)) {
                count++;
            }
        }
        return count;
    }

    private static String targetKey(String md5, String type, Long id) {
        return md5 + "|" + type + "/" + id;
    }

    private Document buildDocument(BulkDocumentRow row) {
        Document document = new Document();
        document.setType(resolveConcept(row.getType()));
        // A computed identifier is only a preview: left empty, it is allocated at creation and the project's
        // counter moves on with it.
        if (row.isIdentifierEdited() && StringUtils.hasText(row.getIdentifier())) {
            document.setIdentifier(row.getIdentifier().trim());
        }
        document.replaceNatureBy(resolveConcept(row.getNature()));
        document.setTitle(row.getTitle() == null ? null : row.getTitle().trim());
        if (row.getFormat() != null) {
            document.setFormatConcept(resolveConcept(row.getFormat()));
            // The fiche and the export templates read the « Format du fichier » field, which holds text.
            document.setFormat(typeLabel(row.getFormat()));
        }
        document.setDescription(row.getDescription() == null ? null : row.getDescription().trim());
        document.setFileName(row.getFileName());
        document.setMimeType(row.getContentType());
        document.setSize(row.getFileSize());

        ActionUnitDTO owningProject = row.getProjects().isEmpty() ? null : row.getProjects().get(0);
        if (owningProject != null) {
            document.setActionUnit(actionUnitMapper.invertConvert(owningProject));
        }

        if (Boolean.TRUE.equals(sessionSettingsBean.getInstitutionSettings().getArkIsEnabled())) {
            Ark ark = arkService.generateAndSave(sessionSettingsBean.getInstitutionSettings());
            document.setArk(ark);
        }
        return document;
    }

    private Concept resolveConcept(ConceptAutocompleteDTO dto) {
        if (dto == null || dto.concept() == null) {
            return null;
        }
        return conceptService.findById(dto.concept().getId())
                .orElseThrow(() -> new IllegalArgumentException("No concept for id " + dto.concept().getId()));
    }

    private LinkOutcome linkProject(UserInfo userInfo, Document document, ActionUnitDTO project) {
        // Aligné sur la création unitaire / API projet : pas d'exigence PROJECT_MANAGE_SETTINGS.
        if (project == null || project.getId() == null) {
            return LinkOutcome.REFUSED;
        }
        if (document.getMd5Sum() != null && documentService.existInActionUnitByHash(project, document.getMd5Sum())) {
            return LinkOutcome.SKIPPED;
        }
        try {
            documentService.addToActionUnit(document, project);
            return LinkOutcome.LINKED;
        } catch (DataIntegrityViolationException e) {
            return LinkOutcome.SKIPPED;
        }
    }

    private LinkOutcome linkRecordingUnit(UserInfo userInfo, Document document, RecordingUnitDTO ru) {
        if (!profilePermissionService.hasRecordingUnitWritePermission(userInfo, ru)) {
            return LinkOutcome.REFUSED;
        }
        if (document.getMd5Sum() != null && documentService.existInRecordingUnitByHash(ru, document.getMd5Sum())) {
            return LinkOutcome.SKIPPED;
        }
        try {
            documentService.addToRecordingUnit(document, ru);
            return LinkOutcome.LINKED;
        } catch (DataIntegrityViolationException e) {
            return LinkOutcome.SKIPPED;
        }
    }

    private LinkOutcome linkFind(UserInfo userInfo, Document document, SpecimenDTO specimen) {
        if (!profilePermissionService.hasSpecimenWritePermission(userInfo, specimen)) {
            return LinkOutcome.REFUSED;
        }
        if (document.getMd5Sum() != null && documentService.existInSpecimenByHash(specimen, document.getMd5Sum())) {
            return LinkOutcome.SKIPPED;
        }
        try {
            documentService.addToSpecimen(document, specimen);
            return LinkOutcome.LINKED;
        } catch (DataIntegrityViolationException e) {
            return LinkOutcome.SKIPPED;
        }
    }

    private LinkOutcome linkPlace(UserInfo userInfo, Document document, SpatialUnitDTO place) {
        // Aligné sur la création unitaire : pas d'exigence ORGANIZATION_MANAGE_PLACES ici.
        if (place == null || place.getId() == null) {
            return LinkOutcome.REFUSED;
        }
        if (document.getMd5Sum() != null && documentService.existInSpatialUnitByHash(place, document.getMd5Sum())) {
            return LinkOutcome.SKIPPED;
        }
        try {
            documentService.addToSpatialUnit(document, place);
            return LinkOutcome.LINKED;
        } catch (DataIntegrityViolationException e) {
            return LinkOutcome.SKIPPED;
        }
    }

    public String regexSupportedTypes() {
        List<MimeType> supported = documentService.supportedMimeTypes();
        return DocumentUtils.allowedTypesRegex(supported);
    }

    public String allowedExtensions() {
        List<MimeType> supported = documentService.supportedMimeTypes();
        return DocumentUtils.allowedExtensionsStringList(supported);
    }

    public long maxFileSize() {
        return documentService.maxFileSize();
    }

    public int maxIdentifierLength() {
        return 255;
    }

    public int maxDescriptionSize() {
        return Document.MAX_DESCRIPTION_LENGTH;
    }

    private enum LinkOutcome {
        LINKED, SKIPPED, REFUSED
    }

    @Data
    public static class BulkDocumentRow implements Serializable {
        private Long itemId;
        private String clientKey;
        private String fileName;
        private String contentType;
        private long fileSize;
        /** Empreinte MD5 du contenu, calculée à l'upload pour détecter les doublons. */
        private String md5Sum;
        private String identifier;
        private boolean identifierEdited;
        /** The identifier last computed for the row, to tell a real edit from a field that merely lost focus. */
        private String suggestedIdentifier;
        /** The project configures no format for this type: the document is named when it is created. */
        private boolean identifierAssignedAtImport;
        private String title;
        private ConceptAutocompleteDTO format;
        private ConceptAutocompleteDTO type;
        private ConceptAutocompleteDTO nature;
        private String description;
        private List<ActionUnitDTO> projects = new ArrayList<>();
        private List<RecordingUnitSummaryDTO> recordingUnits = new ArrayList<>();
        private List<SpecimenSummaryDTO> finds = new ArrayList<>();
        private List<SpatialUnitDTO> places = new ArrayList<>();
        /** Checked in the summary table for bulk apply from the focused row. */
        private boolean marked;

        @Override
        public boolean equals(Object o) {
            if (this == o) {
                return true;
            }
            if (!(o instanceof BulkDocumentRow that)) {
                return false;
            }
            return clientKey != null && clientKey.equals(that.clientKey);
        }

        @Override
        public int hashCode() {
            return clientKey != null ? clientKey.hashCode() : 0;
        }
    }

    private BulkDocumentRow toRow(DocumentImportItem item) {
        BulkDocumentRow row = new BulkDocumentRow();
        row.setItemId(item.getId());
        row.setClientKey(item.getClientKey());
        row.setFileName(item.getOriginalFileName());
        row.setContentType(item.getContentType());
        row.setFileSize(item.getFileSize() == null ? 0L : item.getFileSize());
        row.setMd5Sum(item.getMd5Sum());
        row.setIdentifier(item.getIdentifier());
        // Drafts saved before these fields existed have none: they get what a new file would.
        row.setTitle(item.getTitle() != null
                ? item.getTitle()
                : DocumentImportDraftService.defaultTitle(item.getOriginalFileName()));
        row.setFormat(toAutocomplete(item.getFormatConcept()));
        row.setIdentifierEdited(item.isIdentifierEdited());
        row.setType(toAutocomplete(item.getType()));
        row.setNature(toAutocomplete(item.getNature()));
        row.setDescription(item.getDescription());
        row.setProjects(item.getProjects().stream().map(actionUnitMapper::convert).collect(Collectors.toCollection(ArrayList::new)));
        row.setRecordingUnits(item.getRecordingUnits().stream().map(recordingUnitSummaryMapper::convert).collect(Collectors.toCollection(ArrayList::new)));
        row.setFinds(item.getFinds().stream().map(specimenSummaryMapper::convert).collect(Collectors.toCollection(ArrayList::new)));
        row.setPlaces(item.getPlaces().stream().map(spatialUnitMapper::convert).collect(Collectors.toCollection(ArrayList::new)));
        return row;
    }

    private ConceptAutocompleteDTO toAutocomplete(Concept concept) {
        return toAutocomplete(concept, languageCode());
    }

    private ConceptAutocompleteDTO toAutocomplete(Concept concept, String lang) {
        if (concept == null) {
            return null;
        }
        String label = labelService.findLabelOf(concept, lang).getLabel();
        return new ConceptAutocompleteDTO(conceptMapper.convert(concept), label, lang);
    }
}