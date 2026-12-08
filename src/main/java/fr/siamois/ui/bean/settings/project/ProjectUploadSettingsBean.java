package fr.siamois.ui.bean.settings.project;


import fr.siamois.domain.models.UserInfo;
import fr.siamois.domain.services.exporttemplate.ExportTemplateService;
import fr.siamois.domain.models.events.LoginEvent;
import fr.siamois.domain.models.exceptions.permission.ForbiddenOperationException;
import fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition;
import fr.siamois.domain.models.exporttemplate.ExportTemplateJson;
import fr.siamois.domain.models.exporttemplate.InvalidExportTemplateException;
import fr.siamois.domain.models.importtemplate.DuplicateImportTemplateException;
import fr.siamois.domain.models.misc.ImportProgress;
import fr.siamois.domain.models.misc.SeedCounts;
import fr.siamois.domain.services.dataimport.ImportAsyncRunner;
import fr.siamois.domain.services.dataimport.ImportTemplateCatalog;
import fr.siamois.domain.services.dataimport.ImportTemplateService;
import fr.siamois.ui.bean.SessionSettingsBean;
import fr.siamois.domain.services.dataimport.ImportVocabularyLinkService;
import fr.siamois.dto.entity.ActionUnitDTO;
import fr.siamois.dto.entity.ImportTemplateDTO;
import fr.siamois.infrastructure.database.initializer.seeder.ProjectDataSeeder;
import fr.siamois.infrastructure.database.initializer.seeder.SeedException;
import fr.siamois.infrastructure.dataimport.*;
import fr.siamois.utils.MessageUtils;
import jakarta.faces.application.FacesMessage;
import jakarta.faces.context.FacesContext;
import lombok.Data;
import lombok.RequiredArgsConstructor;
import lombok.Value;
import org.primefaces.PrimeFaces;
import org.primefaces.event.FileUploadEvent;
import org.primefaces.model.DefaultStreamedContent;
import org.primefaces.model.StreamedContent;
import org.primefaces.model.file.UploadedFile;
import org.springframework.context.annotation.Scope;
import org.springframework.context.annotation.ScopedProxyMode;
import org.springframework.context.event.EventListener;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Component
@Scope(value = "session", proxyMode = ScopedProxyMode.TARGET_CLASS)
@RequiredArgsConstructor
@Data
public class ProjectUploadSettingsBean {

    public static final String TEMPLATE_FORM_CC_TEMPLATE_FORM_TEMPLATE_GROWL = "templateFormCC:templateForm:templateGrowl";
    public static final String FEUILLE = " feuille";
    private static final String FIRST_VERSION = "1.0.0";
    public static final String ERREUR = " erreur";
    private static final String SEVERITY_ERROR = "error";
    private static final String SEVERITY_WARN = "warn";
    public static final String PHASE = "phase";
    public static final String STRATI = "strati";
    public static final String UE_REL = "uerel";
    public static final String LIEU_REL = "lieurel";
    public static final String LIGNE = " ligne";

    @Value
    public static class SheetMappingView {
        String sheetName;
        String tableId;
        List<ColumnAliasView> columnAliases;
        boolean unmapped;
        public boolean hasAliases() { return !columnAliases.isEmpty(); }
        /** French label for the table this sheet maps to (falls back to the technical ID if unknown). */
        public String getTableLabel() { return ImportSchema.TABLE_LABELS.getOrDefault(tableId, tableId); }
        public int getUnmappedColumnCount() {
            return (int) columnAliases.stream().filter(ColumnAliasView::isColumnUnmapped).count();
        }
        public boolean isHasUnmappedColumns() { return getUnmappedColumnCount() > 0; }
    }

    @Value
    public static class ColumnAliasView {
        String alias;
        String canonical;
        boolean columnUnmapped;
        /** The person chose not to read this column. */
        boolean columnIgnored;
        /** Key of this column of this sheet in {@link #columnFields}. */
        String editKey;
    }

    /** What saving the mapping does, given the mapping it started from. */
    public enum SaveMode {
        /** It started from the file's own mapping: a new template. */
        NEW,
        /** It started from a published template, which cannot change: a new version of it. */
        NEW_VERSION,
        /** It started from a draft template: the template is updated, and can be renamed or re-versioned. */
        UPDATE
    }

    /** A value the person can pick in a mapping menu: the key that is kept and the label shown. */
    public record Choice(String key, String label) {
    }

    /** Separates the sheet name from the column header in {@link ColumnAliasView#getEditKey()}. */
    private static final char EDIT_KEY_SEPARATOR = '\u001F';

    /**
     * One row in the post-import summary, representing what actually happened in the DB for one
     * entity type: rows created, rows updated (upsert match onto an already-existing entity), and
     * rows ignored as duplicates of another row within the same file. For entity types without an
     * upsert-aware seeder, {@link #simple(String, int)} reports only a plain row count, matching
     * today's behavior for those types.
     */
    @Value
    public static class ImportSummaryRow {
        String label;
        int created;
        int updated;
        int skippedDuplicate;

        public static ImportSummaryRow simple(String label, int count) {
            return new ImportSummaryRow(label, count, 0, 0);
        }

        public String getSummaryLabel() {
            List<String> parts = new ArrayList<>();
            if (created > 0) parts.add(created + LIGNE + pluralSuffix(created) + " créée" + pluralSuffix(created));
            if (updated > 0) parts.add(updated + LIGNE + pluralSuffix(updated) + " modifiée" + pluralSuffix(updated));
            if (skippedDuplicate > 0) {
                parts.add(skippedDuplicate + " doublon" + pluralSuffix(skippedDuplicate) + " ignoré" + pluralSuffix(skippedDuplicate));
            }
            return parts.isEmpty() ? "0" + LIGNE : String.join(", ", parts);
        }
    }

    /** One tab in the validation section, representing one entity type. */
    @Value
    public static class ValidationTabView {
        String tableId;
        String label;
        List<ImportError> errors;
        int totalCount;
        public int getErrorCount() { return errors.size(); }
        public boolean hasErrors() { return !errors.isEmpty(); }
        /** True when this tab's errors hit the global collection cap — some errors from this sheet may not be shown. */
        public boolean isErrorsCapped() { return errors.size() >= ExcelCellHelper.MAX_ERRORS; }
    }

    private final OOXMLImportService importService;
    private final ProjectDataSeeder seeder;
    private final ImportAsyncRunner asyncRunner;
    private final ImportVocabularyLinkService vocabularyLinkService;
    private final ImportTemplateCatalog templateCatalog;
    private final SessionSettingsBean sessionSettingsBean;
    private final fr.siamois.domain.services.exporttemplate.ExportFieldResolver fieldResolver;
    private final fr.siamois.ui.bean.LangBean langBean;
    private final fr.siamois.domain.services.vocabulary.FieldConfigurationService fieldConfigurationService;
    /** Type field code → the labels of its values. */
    private final Map<String, List<String>> typeLabels = new HashMap<>();
    /** Table → the fields of the project its columns can also go to. */
    private final Map<String, List<Choice>> projectFieldChoices = new HashMap<>();
    /** Field key → the unit symbols of a measurement field, filled with the field choices. */
    private final Map<String, List<String>> fieldUnits = new HashMap<>();
    private final ImportTemplateService importTemplateService;
    private final Map<String, ImportVocabularyLinkService.VocabularyLinks> vocabularyLinksCache = new HashMap<>();

    ActionUnitDTO project;
    UploadedFile originalFile;
    StreamedContent templateFile;
    ImportResult importResult;
    List<ImportError> persistenceErrors = new ArrayList<>();
    boolean readyToUpload = false;
    /**
     * The mapping the loaded file is read with: {@link ImportTemplateCatalog#FROM_FILE} (the file's own, that is its
     * {@code _meta} sheet, else the usual names) or the key of an import template, which replaces it.
     */
    String selectedTemplateKey = ImportTemplateCatalog.FROM_FILE;
    /** The import templates of the institution, read once when the page opens (and again after a save). */
    List<ImportTemplateCatalog.Option> templateOptions = new ArrayList<>();
    /** True once the mapping was corrected on this screen: it is no longer exactly the one of its source. */
    boolean mappingEdited = false;
    /** What the mapping menus show: sheet name → table id (empty: the sheet feeds no table). */
    Map<String, String> sheetTables = new HashMap<>();
    /** What the mapping menus show: {@link ColumnAliasView#getEditKey()} → internal key of the field (empty: not read). */
    Map<String, String> columnFields = new HashMap<>();
    /** The two maps above as the loaded analysis has them, to tell what was picked since. */
    Map<String, String> analysedSheetTables = new HashMap<>();
    /** Sheet name → type given to its rows that have none. */
    Map<String, String> sheetTypes = new HashMap<>();
    Map<String, String> analysedSheetTypes = new HashMap<>();
    Map<String, String> analysedColumnFields = new HashMap<>();
    /** What the split, list and concat inputs hold, under the keys of {@link #ruleKey}. */
    Map<String, String> ruleInputs = new HashMap<>();
    Map<String, String> analysedRuleInputs = new HashMap<>();
    // Interface state, kept here rather than in the page so that refreshing the panels folds and opens nothing.
    Boolean mappingOpenChoice;
    Map<String, Boolean> sheetOpenChoices = new HashMap<>();
    int validationTab = 0;
    /** Saving the mapping as an import template: name and version typed, and the outcome. */
    String saveName = "";
    String saveVersion = "";
    String saveMessage = "";
    boolean saveFailed = false;
    /** True once the save fields were filled for the current corrections. */
    boolean savePrefilled = false;
    /** The mapping source the current analysis was read with (the selector may already show another one). */
    String activeSourceKey = ImportTemplateCatalog.FROM_FILE;
    /** The source the person asked for while corrections were unsaved, waiting for their answer. */
    String requestedSourceKey;
    /** The bytes of the loaded file, kept to read it again when the mapping is corrected. */
    byte[] uploadedBytes;
    String uploadedFileName = "";
    long uploadedFileSize = 0;

    boolean importDone = false;
    List<ImportSummaryRow> importSummary = new ArrayList<>();
    int importedTotal = 0;
    int importedCreated = 0;
    int importedUpdated = 0;
    int importedSkippedDuplicate = 0;

    final ImportProgress progress = new ImportProgress();
    final SeedCounts seedCounts = new SeedCounts();
    // set by the background parse/persist task once it finishes, flushed to a real growl message
    // by pollProgress() — never touched from the background thread itself, since FacesContext is
    // thread-local to the request thread and would be null/stale there.
    private volatile String pendingGrowlSeverity;
    private volatile String pendingGrowlTarget;
    private volatile String pendingGrowlSummary;
    private volatile String pendingGrowlDetail;

    public void init(ActionUnitDTO project) {
        reset();
        this.project = project;
        templateOptions = new ArrayList<>(templateCatalog.options(sessionSettingsBean.getUserInfo()));

        templateFile = DefaultStreamedContent.builder()
                .name("Import_Chartres_Projet.xlsx")
                .contentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
                .stream(() -> {
                    try {
                        return new ClassPathResource(
                                "datasets/Import_Chartres_Projet.xlsx")
                                .getInputStream();
                    } catch (IOException e) {

                        throw new UncheckedIOException(e);
                    }
                })
                .build();
    }

    @EventListener(LoginEvent.class)
    public void reset() {
        project = null;
        selectedTemplateKey = ImportTemplateCatalog.FROM_FILE;
        clearImportState();
    }

    /**
     * Clears the parse/persist flow state but keeps {@link #project} set — used when finishing or
     * restarting an import while staying on the page, so that {@code ProjectDetailsBean.checkProjectOrRedirect()}'s
     * resync guard (triggered whenever {@link #project} is null) doesn't re-run {@link #init} and wipe
     * the just-set {@link #importDone} summary before it can be rendered.
     */
    private void clearImportState() {
        projectFieldChoices.clear();
        typeLabels.clear();
        readyToUpload = false;
        clearMapping();
        uploadedBytes = null;
        importResult = null;
        originalFile = null;
        persistenceErrors = new ArrayList<>();
        vocabularyLinksCache.clear();
        uploadedFileName = "";
        uploadedFileSize = 0;
        importDone = false;
        importSummary = new ArrayList<>();
        importedTotal = 0;
        importedCreated = 0;
        importedUpdated = 0;
        importedSkippedDuplicate = 0;
        seedCounts.reset();
    }

    public void resetForNewFile() {
        clearMapping();
        uploadedBytes = null;
        importResult = null;
        persistenceErrors = new ArrayList<>();
        readyToUpload = false;
        uploadedFileName = "";
        uploadedFileSize = 0;
    }

    public String getUploadedFileSizeLabel() {
        if (uploadedFileSize <= 0) return "";
        if (uploadedFileSize < 1024) return uploadedFileSize + " o";
        if (uploadedFileSize < 1024 * 1024) return (uploadedFileSize / 1024) + " Ko";
        return String.format("%.1f Mo", uploadedFileSize / (1024.0 * 1024));
    }

    public String getUploadedFileDetail() {
        if (importResult == null) return "";
        int sheets = importResult.allSheetColumns().size();
        String mapping = selectedOption().map(o -> "modèle « " + o.label() + " »")
                .orElse(importResult.fileHasMeta() ? "mapping du fichier (_meta)" : "mapping détecté");
        return sheets + FEUILLE + (sheets > 1 ? "s" : "") + " · " + mapping + (mappingEdited ? ", modifié ici" : "");
    }

    public String getMappingHeadBg() {
        return isMappingOk() ? "#f2f7f2" : "#fffbe9";
    }

    public String getValidationHeadBg() {
        return isImportBlocked() ? "#fdf1f0" : "#f2f7f2";
    }

    // ─── Sheet mapping ──────────────────────────────────────────────────────

    public List<SheetMappingView> getSheetMappings() {
        if (importResult == null) return List.of();
        SheetMetadata meta = importResult.meta();
        Map<String, String> sheetToTable = buildSheetToTableMap(meta);

        List<SheetMappingView> result = new ArrayList<>();
        for (Map.Entry<String, List<String>> sheetEntry : importResult.allSheetColumns().entrySet()) {
            result.add(buildSheetMappingView(sheetEntry.getKey(), sheetEntry.getValue(), sheetToTable, meta));
        }
        return result;
    }

    /** sheetName → tableId, derived from the (possibly multi-sheet-per-table) tableToSheets mapping. */
    private Map<String, String> buildSheetToTableMap(SheetMetadata meta) {
        Map<String, String> sheetToTable = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : meta.tableToSheets().entrySet()) {
            for (String sheetName : entry.getValue()) {
                sheetToTable.put(sheetName, entry.getKey());
            }
        }
        return sheetToTable;
    }

    private SheetMappingView buildSheetMappingView(String sheetName, List<String> columns,
                                                    Map<String, String> sheetToTable, SheetMetadata meta) {
        String tableId = sheetToTable.get(sheetName);
        boolean unmapped = (tableId == null);

        // aliases already combines explicit _meta aliases with auto-matched canonical names
        // (columns whose normalized header equals one of EXPECTED_COLUMNS for this table) —
        // see OOXMLImportService.readSheetMetadata(). Anything not in this map is genuinely
        // unmapped: neither a known default column nor aliased. An unmapped sheet has no
        // aliases at all, so every one of its columns naturally falls into that case below.
        Map<String, String> aliases = unmapped ? Map.of() : meta.columnAliases().getOrDefault(sheetName, Map.of());

        List<ColumnAliasView> aliasList = new ArrayList<>();
        for (String col : columns) {
            aliasList.add(buildColumnAliasView(sheetName, col, aliases));
        }

        return new SheetMappingView(sheetName, unmapped ? "" : tableId, aliasList, unmapped);
    }

    private ColumnAliasView buildColumnAliasView(String sheetName, String col, Map<String, String> aliases) {
        String norm = ExcelCellHelper.normalize(col);
        String editKey = sheetName + EDIT_KEY_SEPARATOR + col;
        String key = aliases.get(norm);
        if (importResult != null && importResult.meta().rules().containsKey(sheetName)
                && importResult.meta().rules().get(sheetName).splits().containsKey(norm)) {
            return new ColumnAliasView(col, "découpée", false, false, editKey);
        }
        if (key == null) {
            return new ColumnAliasView(col, "", true, false, editKey);
        }
        if (ImportSchema.IGNORED_COLUMN.equals(key)) {
            return new ColumnAliasView(col, "", false, true, editKey);
        }
        return new ColumnAliasView(col, ImportSchema.columnLabel(key), false, false, editKey);
    }

    public String getMappingSummary() {
        if (importResult == null) return "";
        int sheets = getSheetMappings().size();
        // a template can list the sheets of tables the file does not have: only the tables fed by a sheet count
        long tables = getSheetMappings().stream().filter(m -> !m.isUnmapped()).map(SheetMappingView::getTableId).distinct().count();
        return sheets + FEUILLE + (sheets > 1 ? "s" : "") + " → " + tables + " table" + (tables > 1 ? "s" : "");
    }

    public boolean isMappingOk() {
        return importResult != null && getUnmappedSheetCount() == 0 && getUnmappedColumnCount() == 0;
    }

    /** Sheets not recognized as belonging to any table. */
    public int getUnmappedSheetCount() {
        return (int) getSheetMappings().stream().filter(SheetMappingView::isUnmapped).count();
    }

    /** Unmapped columns within recognized sheets (columns of an already-unmapped sheet aren't counted twice). */
    public int getUnmappedColumnCount() {
        return getSheetMappings().stream()
                .filter(m -> !m.isUnmapped())
                .mapToInt(SheetMappingView::getUnmappedColumnCount)
                .sum();
    }

    // ─── Mapping corrections ────────────────────────────────────────────────

    /** The template the mapping was taken from, if the person chose one rather than the file's own. */
    public java.util.Optional<ImportTemplateCatalog.Option> selectedOption() {
        return templateOptions.stream().filter(o -> o.key().equals(selectedTemplateKey)).findFirst();
    }

    /** True when the file carried a {@code _meta} sheet: the default mapping is then that one. */
    public boolean isFileHasMeta() {
        return importResult != null && importResult.fileHasMeta();
    }

    /** Label of the default choice of the selector. */
    public String getFileMappingLabel() {
        return isFileHasMeta() ? "Mapping du fichier (feuille _meta)" : "Détection automatique (noms habituels)";
    }

    /** True when corrections were made and are neither saved as a template nor dropped. */
    public boolean isDirty() {
        return importResult != null && (mappingEdited || isHasPendingEdits());
    }

    /**
     * The person picked another mapping source. With unsaved corrections the selector goes back to the source in use and
     * the page asks first ({@link #confirmMappingSourceChange()} / {@link #keepCurrentMapping()}).
     */
    public void onMappingSourceChange() {
        if (uploadedBytes == null || progress.isRunning()) return;
        if (isDirty() && !java.util.Objects.equals(selectedTemplateKey, activeSourceKey)) {
            requestedSourceKey = selectedTemplateKey;
            selectedTemplateKey = activeSourceKey;
            PrimeFaces.current().executeScript("PF('mappingLeaveDialog').show()");
            return;
        }
        switchSource();
    }

    /** The person accepted to lose their corrections to read the file with the other mapping. */
    public void confirmMappingSourceChange() {
        if (requestedSourceKey != null) {
            selectedTemplateKey = requestedSourceKey;
            requestedSourceKey = null;
            switchSource();
        }
    }

    /** The person stays on the current mapping, to save it. */
    public void keepCurrentMapping() {
        requestedSourceKey = null;
        selectedTemplateKey = activeSourceKey;
    }

    private void switchSource() {
        SheetMetadata imposed;
        try {
            imposed = templateCatalog.metadataOf(sessionSettingsBean.getUserInfo(), selectedTemplateKey);
        } catch (java.util.NoSuchElementException | ForbiddenOperationException e) {
            selectedTemplateKey = ImportTemplateCatalog.FROM_FILE;
            imposed = null;
            setPendingGrowl(SEVERITY_WARN, null, "Mapping", "Ce modèle n'est plus disponible : mapping du fichier utilisé.");
        }
        activeSourceKey = selectedTemplateKey;
        mappingEdited = false;
        savePrefilled = false;
        saveMessage = "";
        saveFailed = false;
        showSelectedTemplate();
        startParse(imposed);
    }

    /** The save fields show the template picked, or nothing for the file's own mapping. */
    private void showSelectedTemplate() {
        saveName = selectedOption().map(ImportTemplateCatalog.Option::name).orElse("");
        saveVersion = selectedOption().map(ImportTemplateCatalog.Option::version).orElse("");
    }

    /** A menu of the mapping changed: the save fields are filled the first time something differs. */
    public void onMappingMenuChange() {
        if (!savePrefilled && isShowSave()) prefillSave();
    }

    /** Fills the menus from the analysis just read; called each time the file has been read. */
    void initMappingState() {
        Map<String, String> tables = new HashMap<>();
        Map<String, String> fields = new HashMap<>();
        SheetMetadata meta = importResult.meta();
        Map<String, String> sheetToTable = buildSheetToTableMap(meta);
        importResult.allSheetColumns().forEach((sheet, columns) -> {
            String table = sheetToTable.get(sheet);
            tables.put(sheet, table == null ? "" : table);
            Map<String, String> aliases = table == null ? Map.of() : meta.columnAliases().getOrDefault(sheet, Map.of());
            Map<String, String> assignable = table == null ? Map.of() : ImportTemplateMapper.assignableFields(table);
            for (String col : columns) {
                String key = aliases.get(ExcelCellHelper.normalize(col));
                boolean usable = key != null && (assignable.containsKey(key)
                        || (table != null && projectFieldChoices(table).stream().anyMatch(c -> c.key().equals(key))));
                fields.put(sheet + EDIT_KEY_SEPARATOR + col, usable ? key : "");
            }
        });
        sheetTables = tables;
        columnFields = fields;
        analysedSheetTables = new HashMap<>(tables);
        analysedColumnFields = new HashMap<>(fields);
        Map<String, String> types = new HashMap<>();
        importResult.allSheetColumns().keySet().forEach(sheet ->
                types.put(sheet, meta.sheetTypes().getOrDefault(sheet, "")));
        sheetTypes = types;
        analysedSheetTypes = new HashMap<>(types);
        initRuleInputs(meta);
    }

    private void clearMapping() {
        selectedTemplateKey = ImportTemplateCatalog.FROM_FILE;
        activeSourceKey = ImportTemplateCatalog.FROM_FILE;
        requestedSourceKey = null;
        savePrefilled = false;
        mappingEdited = false;
        sheetTables = new HashMap<>();
        columnFields = new HashMap<>();
        analysedSheetTables = new HashMap<>();
        analysedColumnFields = new HashMap<>();
        sheetTypes = new HashMap<>();
        analysedSheetTypes = new HashMap<>();
        ruleInputs = new HashMap<>();
        analysedRuleInputs = new HashMap<>();
        mappingOpenChoice = null;
        sheetOpenChoices = new HashMap<>();
        validationTab = 0;
        saveName = "";
        saveVersion = "";
        saveMessage = "";
        saveFailed = false;
    }

    /** What a column is, as its menu currently shows it. */
    private enum ColumnState { MAPPED, TO_MAP, NOT_READ }

    private ColumnState stateOf(SheetMappingView sheet, ColumnAliasView column) {
        // a sheet just put on another table has stale menus: its columns stay as they were read until applied
        boolean stale = isSheetRetabled(sheet.getSheetName());
        String shown = stale ? "" : columnFields.getOrDefault(column.getEditKey(), "");
        String analysed = stale ? "" : analysedColumnFields.getOrDefault(column.getEditKey(), "");
        if (shown != null && !shown.isBlank()) return ColumnState.MAPPED;
        if (column.isColumnIgnored() || !analysed.isBlank()) return ColumnState.NOT_READ;
        return column.isColumnUnmapped() ? ColumnState.TO_MAP : ColumnState.MAPPED;
    }

    private int countColumns(SheetMappingView sheet, ColumnState state) {
        return (int) sheet.getColumnAliases().stream().filter(c -> stateOf(sheet, c) == state).count();
    }

    /** Columns that feed a field, corrections not yet applied included. */
    public int mappedCount(SheetMappingView sheet) {
        return countColumns(sheet, ColumnState.MAPPED);
    }

    /** Columns nothing claims yet. */
    public int toMapCount(SheetMappingView sheet) {
        return countColumns(sheet, ColumnState.TO_MAP);
    }

    /** Columns the person chose not to read. */
    public int notReadCount(SheetMappingView sheet) {
        return countColumns(sheet, ColumnState.NOT_READ);
    }

    /** The tables a sheet can be attached to. */
    public List<Choice> getTableChoices() {
        return ImportTemplateMapper.projectTables().stream()
                .map(id -> new Choice(id, ImportSchema.TABLE_LABELS.getOrDefault(id, id)))
                .toList();
    }

    /** The fields a column of this sheet can feed, given the table the menu currently shows for the sheet. */
    public List<Choice> fieldChoices(String sheetName) {
        String table = sheetTables.get(sheetName);
        if (table == null || table.isBlank()) return List.of();
        List<Choice> choices = new ArrayList<>(ImportTemplateMapper.assignableFields(table).entrySet().stream()
                .map(e -> new Choice(e.getKey(), e.getValue()))
                .toList());
        choices.addAll(projectFieldChoices(table));
        return choices;
    }

    /** The system and additional fields configured for the table in this project, named by their concept. */
    private List<Choice> projectFieldChoices(String tableId) {
        fr.siamois.domain.models.exporttemplate.ExportSubject subject = switch (tableId) {
            case ImportSchema.RECORDING_UNIT -> fr.siamois.domain.models.exporttemplate.ExportSubject.RECORDING_UNIT;
            case ImportSchema.SPECIMEN -> fr.siamois.domain.models.exporttemplate.ExportSubject.SPECIMEN;
            case ImportSchema.PHASE -> fr.siamois.domain.models.exporttemplate.ExportSubject.PHASE;
            case ImportSchema.CONTAINER -> fr.siamois.domain.models.exporttemplate.ExportSubject.CONTAINER;
            case ImportSchema.DOCUMENT -> fr.siamois.domain.models.exporttemplate.ExportSubject.DOCUMENT;
            case ImportSchema.STUDY -> fr.siamois.domain.models.exporttemplate.ExportSubject.STUDY;
            default -> null;
        };
        if (subject == null || project == null || fieldResolver == null) return List.of();
        return projectFieldChoices.computeIfAbsent(tableId, id -> offeredFields(id, subject));
    }

    /** Without the system fields an import column already fills, nor those the import cannot write. */
    private List<Choice> offeredFields(String tableId, fr.siamois.domain.models.exporttemplate.ExportSubject subject) {
        Set<String> hidden = fieldResolver.systemFields(subject).stream()
                .filter(f -> f.getConcept() != null && f.getConcept().getVocabulary() != null)
                .filter(f -> fr.siamois.infrastructure.dataimport.ImportedFields.isCovered(tableId, f)
                        || !fr.siamois.infrastructure.dataimport.ImportedFields.isWritable(f))
                .map(f -> fr.siamois.infrastructure.dataimport.ProjectFieldKeys.of(
                        f.getConcept().getVocabulary().getExternalVocabularyId(), f.getConcept().getExternalId()))
                .collect(java.util.stream.Collectors.toSet());
        List<Choice> choices = new ArrayList<>();
        for (var option : fieldResolver.listFields(subject, project.getId())) {
            String key = fr.siamois.infrastructure.dataimport.ProjectFieldKeys.of(
                    option.concept().thesaurusId(), option.concept().conceptId());
            if (!hidden.contains(key)) {
                choices.add(new Choice(key,
                        option.system() ? langBean.msg(option.label()) : option.label()));
                if (option.measurement()) {
                    fieldUnits.put(key, unitsOf(subject, option.concept()));
                }
            }
        }
        return choices;
    }

    private List<String> unitsOf(fr.siamois.domain.models.exporttemplate.ExportSubject subject,
                                 fr.siamois.domain.models.exporttemplate.ExportTemplateDefinition.ConceptRef concept) {
        return fieldResolver.resolve(subject, concept, project.getId(), List.of()).stream()
                .map(org.hibernate.Hibernate::unproxy)
                .filter(fr.siamois.domain.models.form.customfield.recordingunit.CustomFieldMeasurement.class::isInstance)
                .flatMap(f -> ((fr.siamois.domain.models.form.customfield.recordingunit.CustomFieldMeasurement) f)
                        .unitsToChooseFrom().stream())
                .map(fr.siamois.domain.models.form.measurement.UnitDefinition::getSymbol)
                .distinct()
                .toList();
    }

    /** The units the column can be read in: none unless its field is a measurement. */
    public List<String> unitChoices(String editKey) {
        String field = columnFields.get(editKey);
        return isSplit(editKey) || field == null ? List.of() : fieldUnits.getOrDefault(field, List.of());
    }

    /** True when the sheet was attached to another table in the menu, so its columns have to be read again first. */
    public boolean isSheetRetabled(String sheetName) {
        return !java.util.Objects.equals(sheetTables.getOrDefault(sheetName, ""), analysedSheetTables.getOrDefault(sheetName, ""));
    }

    /** True when something picked in the mapping menus has not been applied yet. */
    public boolean isHasPendingEdits() {
        return !sheetTables.equals(analysedSheetTables) || !columnFields.equals(analysedColumnFields)
                || !sheetTypes.equals(analysedSheetTypes)
                || !filled(ruleInputs).equals(filled(analysedRuleInputs));
    }

    /** Drops what was picked in the menus since the last reading. */
    public void discardPendingEdits() {
        sheetTables = new HashMap<>(analysedSheetTables);
        columnFields = new HashMap<>(analysedColumnFields);
        sheetTypes = new HashMap<>(analysedSheetTypes);
        ruleInputs = new HashMap<>(analysedRuleInputs);
    }

    /** Whether the table chosen for the sheet has a type, so one can be given to the whole sheet. */
    public boolean hasType(String sheetName) {
        String table = sheetTables.get(sheetName);
        return table != null && ImportSchema.typeKeyOf(table) != null;
    }

    /**
     * The types a whole sheet can be given: every value of the type field of its table, in French as the import reads
     * them. A type already chosen (by a template) stays listed even if the vocabulary does not have it.
     */
    public List<String> typeChoices(String sheetName) {
        String fieldCode = typeFieldCode(sheetTables.get(sheetName));
        if (fieldCode == null) return List.of();
        List<String> labels = typeLabels.computeIfAbsent(fieldCode, this::loadTypeLabels);
        String chosen = sheetTypes.get(sheetName);
        if (chosen == null || chosen.isBlank() || labels.contains(chosen)) return labels;
        List<String> withChosen = new ArrayList<>(labels);
        withChosen.add(0, chosen);
        return withChosen;
    }

    private static String typeFieldCode(String tableId) {
        if (tableId == null) return null;
        return switch (tableId) {
            case ImportSchema.SPATIAL_UNIT -> fr.siamois.domain.models.spatialunit.SpatialUnit.TYPE_FIELD_CODE;
            case ImportSchema.RECORDING_UNIT -> fr.siamois.domain.models.recordingunit.RecordingUnit.TYPE_FIELD_CODE;
            case ImportSchema.SPECIMEN -> fr.siamois.domain.models.specimen.Specimen.TYPE_FIELD;
            case ImportSchema.PHASE -> fr.siamois.domain.models.phase.Phase.TYPE_FIELD;
            case ImportSchema.CONTAINER -> fr.siamois.domain.models.container.Container.TYPE_FIELD;
            case ImportSchema.DOCUMENT -> fr.siamois.domain.models.document.Document.TYPE_FIELD;
            case ImportSchema.STUDY -> fr.siamois.domain.models.study.Study.TYPE_FIELD;
            default -> null;
        };
    }

    private List<String> loadTypeLabels(String fieldCode) {
        fr.siamois.domain.models.UserInfo user = sessionSettingsBean.getUserInfo();
        if (user == null || fieldConfigurationService == null) return List.of();
        try {
            return fieldConfigurationService
                    .fetchAllValues(new fr.siamois.domain.models.UserInfo(user.getInstitution(), user.getUser(), "fr"), fieldCode)
                    .stream()
                    .map(value -> value.getConceptLabelToDisplay().getLabel())
                    .distinct()
                    .sorted(String.CASE_INSENSITIVE_ORDER)
                    .toList();
        } catch (fr.siamois.domain.models.exceptions.vocabulary.NoConfigForFieldException e) {
            return List.of();
        }
    }

    // ─── Split, list and concat ─────────────────────────────────────────────

    private static final String RULE_SPLIT_ON = "on";
    private static final String RULE_PARTS = "n";
    private static final String RULE_SPLIT = "split";
    private static final String RULE_LIST = "list";
    private static final String RULE_JOIN = "join";
    private static final String DEFAULT_SPLIT_SEPARATOR = "&";
    private static final String RULE_COPIES = "copies";
    private static final String RULE_UNIT = "unit";

    /** The numbers of the other fields a column also goes to, from 0. */
    public List<Integer> copyNumbers(String editKey) {
        int count = Integer.parseInt(ruleInputs.getOrDefault(ruleKey(RULE_COPIES, editKey), "0"));
        return java.util.stream.IntStream.range(0, count).boxed().toList();
    }

    public String copyKey(String editKey, int copy) {
        return ruleKey("copy" + copy, editKey);
    }

    public void addCopy(String editKey) {
        ruleInputs.put(ruleKey(RULE_COPIES, editKey), String.valueOf(copyNumbers(editKey).size() + 1));
        onMappingMenuChange();
    }

    public String ruleKey(String kind, String editKey) {
        return kind + EDIT_KEY_SEPARATOR + editKey;
    }

    public String partKey(String editKey, int part) {
        return ruleKey("part" + part, editKey);
    }

    public boolean isSplit(String editKey) {
        return "1".equals(ruleInputs.get(ruleKey(RULE_SPLIT_ON, editKey)));
    }

    /** The numbers of the parts of a split column, from 0. */
    public List<Integer> splitParts(String editKey) {
        int count = Integer.parseInt(ruleInputs.getOrDefault(ruleKey(RULE_PARTS, editKey), "2"));
        return java.util.stream.IntStream.range(0, count).boxed().toList();
    }

    public void toggleSplit(String editKey) {
        if (isSplit(editKey)) {
            ruleInputs.remove(ruleKey(RULE_SPLIT_ON, editKey));
        } else {
            ruleInputs.put(ruleKey(RULE_SPLIT_ON, editKey), "1");
        }
        onMappingMenuChange();
    }

    public void addSplitPart(String editKey) {
        ruleInputs.put(ruleKey(RULE_PARTS, editKey), String.valueOf(splitParts(editKey).size() + 1));
        onMappingMenuChange();
    }

    /** Whether the field chosen for the column can hold several values, so their separator can be set. */
    public boolean takesList(String editKey) {
        String field = columnFields.get(editKey);
        return !isSplit(editKey) && field != null && !field.isEmpty()
                && fr.siamois.infrastructure.dataimport.ColumnRules.takesList(field) && !isShared(editKey);
    }

    public String separatorTitle(String editKey) {
        return fr.siamois.infrastructure.dataimport.ColumnRules.isPersonName(columnFields.getOrDefault(editKey, ""))
                ? "Le texte entre le nom et le prénom (nom d'abord) ; les personnes sont séparées par | ou ;"
                : "Liste : le texte qui sépare les valeurs de la cellule";
    }

    /** Whether another column of the sheet goes to the same field: their values are put together. */
    public boolean isShared(String editKey) {
        String field = columnFields.get(editKey);
        if (field == null || field.isEmpty() || isSplit(editKey)) return false;
        String sheet = editKey.substring(0, editKey.indexOf(EDIT_KEY_SEPARATOR) + 1);
        return columnFields.entrySet().stream().anyMatch(other -> !other.getKey().equals(editKey)
                && other.getKey().startsWith(sheet) && field.equals(other.getValue()) && !isSplit(other.getKey()));
    }

    /** One separator per field and sheet, whichever of its columns it is typed on. */
    public String joinKey(String editKey) {
        String sheet = editKey.substring(0, editKey.indexOf(EDIT_KEY_SEPARATOR));
        return ruleKey(RULE_JOIN, sheet + EDIT_KEY_SEPARATOR + columnFields.getOrDefault(editKey, ""));
    }

    private static Map<String, String> filled(Map<String, String> inputs) {
        Map<String, String> filled = new HashMap<>(inputs);
        filled.values().removeIf(value -> value == null || value.isEmpty());
        return filled;
    }

    private Map<String, fr.siamois.infrastructure.dataimport.ColumnRules> editedRules() {
        Map<String, fr.siamois.infrastructure.dataimport.ColumnRules> rules = new HashMap<>();
        columnFields.forEach((editKey, field) -> {
            int cut = editKey.indexOf(EDIT_KEY_SEPARATOR);
            if (cut <= 0) return;
            String sheet = editKey.substring(0, cut);
            String column = ExcelCellHelper.normalize(editKey.substring(cut + 1));
            var sheetRules = rules.computeIfAbsent(sheet, k -> new fr.siamois.infrastructure.dataimport.ColumnRules(
                    new HashMap<>(), new HashMap<>(), new HashMap<>()));
            List<String> copies = copyNumbers(editKey).stream()
                    .map(i -> java.util.Objects.toString(ruleInputs.get(copyKey(editKey, i)), ""))
                    .filter(copy -> !copy.isEmpty())
                    .toList();
            if (!copies.isEmpty()) {
                sheetRules.copies().put(column, copies);
            }
            if (!isSplit(editKey)) {
                putIfFilled(sheetRules.units(), column, ruleInputs.get(ruleKey(RULE_UNIT, editKey)));
            }
            if (isSplit(editKey)) {
                String separator = ruleInputs.get(ruleKey(RULE_SPLIT, editKey));
                sheetRules.splits().put(column, new fr.siamois.infrastructure.dataimport.ColumnRules.Split(
                        separator == null || separator.isEmpty() ? DEFAULT_SPLIT_SEPARATOR : separator,
                        splitParts(editKey).stream()
                                .map(i -> java.util.Objects.toString(ruleInputs.get(partKey(editKey, i)), ""))
                                .toList()));
            } else if (takesList(editKey)) {
                putIfFilled(sheetRules.lists(), column, ruleInputs.get(ruleKey(RULE_LIST, editKey)));
            } else if (isShared(editKey)) {
                putIfFilled(sheetRules.joins(), field, ruleInputs.get(joinKey(editKey)));
            }
        });
        return rules;
    }

    private static void putIfFilled(Map<String, String> map, String key, String value) {
        if (value != null && !value.isEmpty()) map.put(key, value);
    }

    private void initRuleInputs(SheetMetadata meta) {
        Map<String, String> inputs = new HashMap<>();
        importResult.allSheetColumns().forEach((sheet, columns) -> {
            var rules = meta.rules().get(sheet);
            if (rules == null) return;
            for (String col : columns) {
                String editKey = sheet + EDIT_KEY_SEPARATOR + col;
                String column = ExcelCellHelper.normalize(col);
                var split = rules.splits().get(column);
                if (split != null) {
                    putSplitInputs(inputs, editKey, split);
                }
                putCopyInputs(inputs, editKey, rules.copies().getOrDefault(column, List.of()), split != null);
                putIfFilled(inputs, ruleKey(RULE_LIST, editKey), rules.lists().get(column));
                putIfFilled(inputs, ruleKey(RULE_UNIT, editKey), rules.units().get(column));
                String field = columnFields.getOrDefault(editKey, "");
                putIfFilled(inputs, joinKey(editKey), rules.joins().get(field));
            }
        });
        ruleInputs = inputs;
        analysedRuleInputs = new HashMap<>(inputs);
    }

    private void putSplitInputs(Map<String, String> inputs, String editKey, ColumnRules.Split split) {
        inputs.put(ruleKey(RULE_SPLIT_ON, editKey), "1");
        inputs.put(ruleKey(RULE_SPLIT, editKey), split.separator());
        inputs.put(ruleKey(RULE_PARTS, editKey), String.valueOf(Math.max(2, split.fields().size())));
        for (int i = 0; i < split.fields().size(); i++) {
            inputs.put(partKey(editKey, i), split.fields().get(i));
        }
    }

    private void putCopyInputs(Map<String, String> inputs, String editKey, List<String> ruleCopies, boolean split) {
        List<String> copies = new ArrayList<>(ruleCopies);
        String own = columnFields.getOrDefault(editKey, "");
        if (split && !own.isEmpty()) {
            // a split column has no field of its own on screen
            copies.add(0, own);
            columnFields.put(editKey, "");
            analysedColumnFields.put(editKey, "");
        }
        if (copies.isEmpty()) {
            return;
        }
        inputs.put(ruleKey(RULE_COPIES, editKey), String.valueOf(copies.size()));
        for (int i = 0; i < copies.size(); i++) {
            inputs.put(copyKey(editKey, i), copies.get(i));
        }
    }

    private SheetMetadata editedMeta() {
        Set<String> retabled = new java.util.HashSet<>();
        sheetTables.keySet().forEach(sheet -> {
            if (isSheetRetabled(sheet)) retabled.add(sheet);
        });
        Map<String, Map<String, String>> columns = new HashMap<>();
        columnFields.forEach((editKey, chosen) -> {
            String field = isSplit(editKey) ? "" : chosen;
            int cut = editKey.indexOf(EDIT_KEY_SEPARATOR);
            if (cut > 0) {
                columns.computeIfAbsent(editKey.substring(0, cut), k -> new HashMap<>()).put(editKey.substring(cut + 1), field);
            }
        });
        return ImportTemplateMapper.exactMapping(sheetTables, columns, importResult.allSheetColumns(), retabled, sheetTypes, editedRules());
    }

    /** Reads the loaded file again with the mapping the menus show. */
    public void applyMappingEdits() {
        if (importResult == null || uploadedBytes == null || progress.isRunning() || !isHasPendingEdits()) return;
        SheetMetadata edited = editedMeta();
        mappingEdited = true;
        if (!savePrefilled) prefillSave();
        startParse(edited);
    }

    /**
     * Reads the file again with the mapping in use, once the cause of its errors is fixed (a term added to the
     * thesaurus, a list reconfigured): what was read of the project's lists is forgotten.
     */
    public void refreshValidation() {
        if (importResult == null || uploadedBytes == null || progress.isRunning()) return;
        if (isHasPendingEdits()) {
            applyMappingEdits();
            return;
        }
        SheetMetadata meta = mappingEdited ? editedMeta()
                : templateCatalog.metadataOf(sessionSettingsBean.getUserInfo(), selectedTemplateKey);
        projectFieldChoices.clear();
        typeLabels.clear();
        vocabularyLinksCache.clear();
        startParse(meta);
    }

    // ─── Saving the mapping ─────────────────────────────────────────────────

    /** True as soon as the mapping differs from its source, applied or not: the person can save it. */
    public boolean isShowSave() {
        return isDirty();
    }

    public SaveMode getSaveMode() {
        return selectedOption().map(o -> o.published() ? SaveMode.NEW_VERSION : SaveMode.UPDATE).orElse(SaveMode.NEW);
    }

    private void prefillSave() {
        savePrefilled = true;
        saveMessage = "";
        saveFailed = false;
        Optional<ImportTemplateCatalog.Option> option = selectedOption();
        switch (getSaveMode()) {
            case NEW -> {
                saveName = "";
                saveVersion = FIRST_VERSION;
            }
            case NEW_VERSION -> {
                saveName = option.map(ImportTemplateCatalog.Option::name).orElse("");
                saveVersion = ExportTemplateService.nextVersion(option.map(ImportTemplateCatalog.Option::version).orElse(FIRST_VERSION));
            }
            default -> {
                saveName = option.map(ImportTemplateCatalog.Option::name).orElse("");
                saveVersion = option.map(ImportTemplateCatalog.Option::version).orElse(FIRST_VERSION);
            }
        }
    }

    /** Saves the mapping the file is read with: a new template, a new version of the published one, or the draft updated. */
    public void saveMapping() {
        save(getSaveMode());
    }

    /** Leaves the selected draft as it is and saves the mapping beside it, under the next version if none was typed. */
    public void saveAsNewVersion() {
        selectedOption().ifPresent(draft -> {
            if (draft.version().equals(saveVersion == null ? "" : saveVersion.trim())) {
                saveVersion = ExportTemplateService.nextVersion(draft.version());
            }
        });
        save(SaveMode.NEW_VERSION);
    }

    private void save(SaveMode mode) {
        saveMessage = "";
        saveFailed = true;
        if (!isShowSave()) return;
        String name = saveName == null ? "" : saveName.trim();
        String version = saveVersion == null ? "" : saveVersion.trim();
        if (name.isEmpty() || version.isEmpty()) {
            saveMessage = "Donnez un nom et une version au modèle.";
            return;
        }
        try {
            UserInfo userInfo = sessionSettingsBean.getUserInfo();
            Optional<ImportTemplateCatalog.Option> option = selectedOption();
            String uuid = mode == SaveMode.UPDATE ? option.map(ImportTemplateCatalog.Option::uuid).orElseThrow()
                    : UUID.randomUUID().toString();
            boolean pending = isHasPendingEdits();
            SheetMetadata meta = pending ? editedMeta() : importResult.meta();
            ExportTemplateDefinition definition = ImportTemplateMapper.fromSheetMetadata(
                    meta, importResult.allSheetColumns(), uuid, name, version);
            ImportTemplateDTO saved = mode == SaveMode.UPDATE
                    ? importTemplateService.updateDefinition(userInfo, Long.valueOf(option.orElseThrow().key()), definition)
                    : importTemplateService.importJson(userInfo, ExportTemplateJson.toJson(definition));
            templateOptions = new ArrayList<>(templateCatalog.options(userInfo));
            selectedTemplateKey = String.valueOf(saved.id());
            activeSourceKey = selectedTemplateKey;
            mappingEdited = false;
            savePrefilled = false;
            if (pending) startParse(meta);
            saveMessage = "Modèle « " + saved.name() + " » (" + saved.version() + ") enregistré.";
            saveFailed = false;
        } catch (DuplicateImportTemplateException e) {
            saveMessage = "Un modèle porte déjà ce nom et cette version : changez l'un des deux.";
        } catch (ForbiddenOperationException | InvalidExportTemplateException e) {
            saveMessage = MessageUtils.describe(e);
        }
    }

    // ─── Interface state, kept on the server so refreshing the panels does not fold or open anything ───

    /** The section is open by default; once toggled, the person's choice stands. */
    public boolean isMappingOpen() {
        return mappingOpenChoice == null || mappingOpenChoice;
    }

    public void toggleMapping() {
        mappingOpenChoice = !isMappingOpen();
    }

    /** The sheets are folded by default: their header already says what is left to map. */
    public boolean isSheetOpen(String sheetName) {
        return sheetOpenChoices.getOrDefault(sheetName, false);
    }

    public void toggleSheet(String sheetName) {
        sheetOpenChoices.put(sheetName, !isSheetOpen(sheetName));
    }

    // ─── Errors ─────────────────────────────────────────────────────────────

    /** Combined parsing errors + persistence errors. */
    public List<ImportError> getImportErrors() {
        List<ImportError> all = new ArrayList<>(importResult == null ? List.of() : importResult.errors());
        all.addAll(persistenceErrors);
        return all;
    }

    public int getErrorCount() {
        return getImportErrors().size();
    }

    /** Display label for an error's "sheet" — real sheet names pass through, table IDs (from persistence errors) get their French label. */
    public String getErrorSheetLabel(ImportError e) {
        return ImportSchema.TABLE_LABELS.getOrDefault(e.sheet(), e.sheet());
    }

    /**
     * The links shown under a vocabulary error: the field's configuration in the project and its thesaurus branch.
     * Cached per field and type, since the screen asks for every row of every tab, again at each refresh.
     */
    public ImportVocabularyLinkService.VocabularyLinks getVocabularyLinks(ImportError e) {
        if (e == null || !e.isVocabularyError()) {
            return ImportVocabularyLinkService.VocabularyLinks.NONE;
        }
        return vocabularyLinksCache.computeIfAbsent(e.sheet() + "|" + e.vocabulary(), key -> {
            FacesContext context = FacesContext.getCurrentInstance();
            String contextPath = context == null ? "" : context.getExternalContext().getRequestContextPath();
            return vocabularyLinkService.linksFor(project, e, contextPath);
        });
    }

    public boolean isImportBlocked() {
        return getErrorCount() > 0;
    }

    // ─── Validation tabs ─────────────────────────────────────────────────────

    private Map<String, String> buildSheetToKeyMap() {
        if (importResult == null) return Map.of();
        Map<String, String> map = new LinkedHashMap<>();
        for (Map.Entry<String, List<String>> entry : importResult.meta().tableToSheets().entrySet()) {
            String tableId = entry.getKey();
            String key = resolveTableKey(tableId);
            for (String sheet : entry.getValue()) {
                map.put(sheet, key);
            }
        }
        return map;
    }

    private String resolveTableKey(String tableId) {
        // handles both snake_case IDs from _meta sheet and French display names from DEFAULT_SHEET_NAMES
        return switch (tableId) {
            case "lieu", "spatial_unit"                          -> "lieu";
            case "ue", "recording_unit"                          -> "ue";
            case "relation stratigraphique", "stratirel", "stratiRel",
                 "recording_unit_strati_rel"                     -> STRATI;
            case "groupement d'ue", "recordingrel", "recordingRel",
                 "recording_unit_rel"                            -> UE_REL;
            case "relations lieu", "spatialunitrel", "spatialUnitRel" -> LIEU_REL;
            case "specimen", "mobilier"                          -> "mob";
            case PHASE -> PHASE;
            case ImportSchema.CONTAINER, "contenants" -> ImportSchema.CONTAINER;
            case ImportSchema.DOCUMENT, "documents" -> ImportSchema.DOCUMENT;
            case ImportSchema.STUDY, "etudes" -> ImportSchema.STUDY;
            default                                              -> tableId;
        };
    }

    private int getSpecCountForKey(String key) {
        if (importResult == null) return 0;
        var specs = importResult.specs();
        return switch (key) {
            case "lieu"   -> specs.spatialUnits().size();
            case "ue"     -> specs.recordingUnits().size();
            case UE_REL -> specs.recordingUnitRelSpecs().size();
            case STRATI -> specs.recordingUnitStratiRelSpecs().size();
            case LIEU_REL -> specs.spatialUnitRelSpecs().size();
            case "mob"    -> specs.specimenSpecs().size();
            case PHASE -> specs.phaseSpecs().size();
            case ImportSchema.CONTAINER -> specs.containerSpecs().size();
            case ImportSchema.DOCUMENT -> specs.documentSpecs().size();
            case ImportSchema.STUDY -> specs.studySpecs().size();
            default       -> 0;
        };
    }

    public int getTotalImportRows() {
        if (importResult == null) return 0;
        var s = importResult.specs();
        return s.spatialUnits().size()
             + s.recordingUnits().size()
             + s.recordingUnitRelSpecs().size()
             + s.recordingUnitStratiRelSpecs().size()
             + s.spatialUnitRelSpecs().size()
             + s.specimenSpecs().size()
             + s.phaseSpecs().size()
             + s.containerSpecs().size()
             + s.documentSpecs().size()
             + s.studySpecs().size();
    }

    public String getSummaryText() {
        if (importResult == null) return "";
        int errors = getErrorCount();
        int rows = getTotalImportRows();
        if (errors > 0) return errors + ERREUR + (errors > 1 ? "s" : "") + " à corriger avant import";
        return rows + LIGNE + (rows > 1 ? "s" : "") + " prête" + (rows > 1 ? "s" : "") + " à importer";
    }

    public String getImportButtonLabel() {
        int rows = getTotalImportRows();
        return "Importer " + rows + LIGNE + (rows > 1 ? "s" : "");
    }

    /** What the import left out without failing. */
    public List<String> getImportWarnings() {
        return seedCounts.getWarnings();
    }

    // ─── Post-import summary ────────────────────────────────────────────────

    private List<ImportSummaryRow> buildImportSummary() {
        List<ImportSummaryRow> rows = new ArrayList<>();
        addUpsertSummaryRow(rows, "Lieu", ImportSchema.SPATIAL_UNIT);
        addSummaryRow(rows, "Relations Lieu", getSpecCountForKey(LIEU_REL));
        addUpsertSummaryRow(rows, "UE", ImportSchema.RECORDING_UNIT);
        addSummaryRow(rows, "Relations UE", getSpecCountForKey(UE_REL));
        addSummaryRow(rows, "Stratigraphie", getSpecCountForKey(STRATI));
        addUpsertSummaryRow(rows, "Mobilier", ImportSchema.SPECIMEN);
        addUpsertSummaryRow(rows, "Phase", ImportSchema.PHASE);
        addUpsertSummaryRow(rows, "Contenant", ImportSchema.CONTAINER);
        addUpsertSummaryRow(rows, "Document", ImportSchema.DOCUMENT);
        addUpsertSummaryRow(rows, "Étude", ImportSchema.STUDY);
        return rows;
    }

    private void addSummaryRow(List<ImportSummaryRow> rows, String label, int count) {
        if (count > 0) rows.add(ImportSummaryRow.simple(label, count));
    }

    private void addUpsertSummaryRow(List<ImportSummaryRow> rows, String label, String tableId) {
        SeedCounts.Counts c = seedCounts.get(tableId);
        if (c.created() > 0 || c.updated() > 0 || c.skippedDuplicate() > 0) {
            rows.add(new ImportSummaryRow(label, c.created(), c.updated(), c.skippedDuplicate()));
        }
    }

    public String getImportDoneSummaryText() {
        List<String> parts = new ArrayList<>();
        if (importedCreated > 0) {
            parts.add(importedCreated + LIGNE + pluralSuffix(importedCreated) + " créée" + pluralSuffix(importedCreated));
        }
        if (importedUpdated > 0) {
            parts.add(importedUpdated + LIGNE + pluralSuffix(importedUpdated) + " modifiée" + pluralSuffix(importedUpdated));
        }
        if (importedSkippedDuplicate > 0) {
            parts.add(importedSkippedDuplicate + " doublon" + pluralSuffix(importedSkippedDuplicate)
                    + " ignoré" + pluralSuffix(importedSkippedDuplicate));
        }
        String detail = parts.isEmpty() ? "0" + LIGNE : String.join(", ", parts);
        return "✓ Import terminé · " + detail + " dans le projet";
    }

    private static String pluralSuffix(int n) {
        return n > 1 ? "s" : "";
    }

    /** Discards the completed-import summary and returns to the empty upload dropzone. */
    public void startNewImport() {
        clearImportState();
    }

    public String getValidationStatusLabel() {
        if (isImportBlocked()) {
            int n = getErrorCount();
            return "⚠ " + n + ERREUR + (n > 1 ? "s" : "");
        }
        return "✓ Aucune erreur";
    }

    public String getValidationStatusStyle() {
        return isImportBlocked()
            ? "margin-left:auto;font-size:12px;border-radius:6px;padding:2px 9px;color:#b5403a;background:#fbeeee;border:1px solid #eccfcf;"
            : "margin-left:auto;font-size:12px;border-radius:6px;padding:2px 9px;color:#3a5a3c;background:#eaf3ea;border:1px solid #cfe3cf;";
    }

    public String getMappingStatusLabel() {
        if (isMappingOk()) return "✓ Mapping complet";

        int sheets = getUnmappedSheetCount();
        int cols = getUnmappedColumnCount();
        List<String> parts = new ArrayList<>();
        if (sheets > 0) parts.add(sheets + FEUILLE + (sheets > 1 ? "s" : "") + " non mappée" + (sheets > 1 ? "s" : ""));
        if (cols > 0) parts.add(cols + " colonne" + (cols > 1 ? "s" : "") + " non mappée" + (cols > 1 ? "s" : ""));
        return "⚠ Mapping incomplet (" + String.join(", ", parts) + ")";
    }

    public String getMappingStatusStyle() {
        return isMappingOk()
            ? "margin-left:auto;font-size:12px;border-radius:6px;padding:2px 9px;color:#3a5a3c;background:#eaf3ea;border:1px solid #cfe3cf;"
            : "margin-left:auto;font-size:12px;border-radius:6px;padding:2px 9px;color:#8a6d1e;background:#fdf6e3;border:1px solid #ecdca0;";
    }

    public String getBlockedMessage() {
        int n = getErrorCount();
        return "Corrigez les " + n + ERREUR + (n > 1 ? "s" : "") + " pour importer";
    }

    // ─── Per-tab accessors (used from hardcoded tabs in XHTML) ───────────────

    public ValidationTabView getLieuTab()    { return buildTabForKey("lieu",   "Lieu"); }
    public ValidationTabView getLieuRelTab() { return buildTabForKey(LIEU_REL, "Relations Lieu"); }
    public ValidationTabView getUeTab()      { return buildTabForKey("ue",     "UE"); }
    public ValidationTabView getUeRelTab()   { return buildTabForKey(UE_REL, "Relations UE"); }
    public ValidationTabView getStratiTab()  { return buildTabForKey(STRATI, "Stratigraphie"); }
    public ValidationTabView getMobTab()     { return buildTabForKey("mob",    "Mobilier"); }
    public ValidationTabView getPhaseTab()   { return buildTabForKey(PHASE,  "Phase"); }
    public ValidationTabView getDocumentTab() { return buildTabForKey(ImportSchema.DOCUMENT, "Documents"); }
    public ValidationTabView getStudyTab() { return buildTabForKey(ImportSchema.STUDY, "Études"); }
    public ValidationTabView getContainerTab() { return buildTabForKey(ImportSchema.CONTAINER, "Contenants"); }

    private ValidationTabView buildTabForKey(String key, String label) {
        Map<String, String> sheetToKey = buildSheetToKeyMap();
        Map<String, List<ImportError>> errorsByKey = new LinkedHashMap<>();
        for (ImportError e : getImportErrors()) {
            // persistence errors are tagged with a table ID (not a real sheet name) — resolveTableKey
            // handles both, so fall back to it when the sheet isn't in the workbook's sheetToKey map.
            String k = sheetToKey.containsKey(e.sheet()) ? sheetToKey.get(e.sheet()) : resolveTableKey(e.sheet());
            errorsByKey.computeIfAbsent(k, x -> new ArrayList<>()).add(e);
        }
        List<ImportError> errs = errorsByKey.getOrDefault(key, List.of());
        return new ValidationTabView(key, label, errs, getSpecCountForKey(key));
    }

    // ─── Upload / persistence ────────────────────────────────────────────────
    // Both phases run on a background thread (ImportAsyncRunner) so the UI can poll ImportProgress
    // for live status. The async callbacks below only ever touch plain bean fields — never
    // FacesContext/PrimeFaces, which are thread-local to the JSF request thread and would be
    // null/stale from a background thread. Growl messages are queued as "pending" and flushed by
    // pollProgress(), which runs on a real p:poll request thread.

    /**
     * Dispatches the persist phase (seeding the previously-parsed {@link #importResult} into the
     * database) to a background thread; a no-op if there's nothing to persist, import is blocked,
     * or a phase is already running.
     */
    public void uploadSpec() {
        if (importResult == null || isImportBlocked() || progress.isRunning()) return;
        persistenceErrors = new ArrayList<>();
        seedCounts.reset();
        // set synchronously, before dispatching, so the initiating request's own response already
        // reflects PERSISTING — otherwise the progress panel/p:poll might not render on the first
        // response if the background thread hasn't reached its own progress.start(...) call yet,
        // and nothing would ever refresh the view again.
        progress.start(ImportProgress.Phase.PERSISTING, 0);
        asyncRunner.persistAsync(importResult.specs(), project, progress, seedCounts, sessionSettingsBean.getUserInfo(),
                this::onPersistSuccess, this::onPersistError);
    }

    private static final List<String> UPSERT_TABLE_IDS = List.of(
            ImportSchema.SPATIAL_UNIT, ImportSchema.RECORDING_UNIT, ImportSchema.SPECIMEN, ImportSchema.PHASE,
            ImportSchema.CONTAINER, ImportSchema.DOCUMENT,
            ImportSchema.STUDY);

    /** Sums created/updated/skipped-duplicate counts across the 4 upsert-aware entity types. */
    private SeedCounts.Counts sumUpsertCounts() {
        int created = 0;
        int updated = 0;
        int skippedDuplicate = 0;
        for (String tableId : UPSERT_TABLE_IDS) {
            SeedCounts.Counts c = seedCounts.get(tableId);
            created += c.created();
            updated += c.updated();
            skippedDuplicate += c.skippedDuplicate();
        }
        return new SeedCounts.Counts(created, updated, skippedDuplicate);
    }

    private void onPersistSuccess() {
        List<ImportSummaryRow> summary = buildImportSummary();
        int total = getTotalImportRows();
        SeedCounts.Counts upsertTotals = sumUpsertCounts();
        // types without an upsert-aware seeder (relations) have no created/updated split — their rows
        // are still counted as "created" for the top summary, matching today's behavior for them.
        int created = upsertTotals.created() + getSpecCountForKey(LIEU_REL) + getSpecCountForKey(UE_REL) + getSpecCountForKey(STRATI);
        // pure field resets, no FacesContext — safe here; progress itself is reset separately by
        // pollProgress(). Keeps project set (unlike reset()) — see clearImportState() javadoc.
        clearImportState();
        importDone = true;
        importSummary = summary;
        importedTotal = total;
        importedCreated = created;
        importedUpdated = upsertTotals.updated();
        importedSkippedDuplicate = upsertTotals.skippedDuplicate();
    }

    private void onPersistError(Exception e) {
        if (e instanceof SeedException se) {
            persistenceErrors.add(ImportError.forTable(se.getTableId(), se, MessageUtils.describe(se)));
        } else {
            persistenceErrors.add(ImportError.forTable("Import", e, MessageUtils.describe(e)));
        }
        readyToUpload = false;
        // panels re-render via the poll's update attribute
    }

    /**
     * Reads the uploaded file's bytes and dispatches the parse phase to a background thread; a no-op
     * if a phase is already running.
     *
     * @param event PrimeFaces upload event carrying the uploaded file
     */
    public void handleFileUpload(FileUploadEvent event) {
        if (progress.isRunning()) return;
        this.originalFile = null;
        persistenceErrors = new ArrayList<>();
        UploadedFile file = event.getFile();

        if (file != null && file.getFileName() != null) {
            uploadedFileName = file.getFileName();
            uploadedFileSize = file.getSize();
            byte[] bytes;
            try (InputStream is = file.getInputStream()) {
                bytes = is.readAllBytes();
            } catch (IOException e) {
                onParseError(e);
                return;
            }
            uploadedBytes = bytes;
            clearMapping();
            startParse(null);
        }
    }

    /** Reads the loaded file in the background, with the mapping of a template or of the person's corrections; null: the file's own. */
    private void startParse(SheetMetadata imposedMeta) {
        persistenceErrors = new ArrayList<>();
        progress.start(ImportProgress.Phase.OPENING, 0);
        asyncRunner.parseAsync(uploadedBytes, OOXMLImportService.ImportScope.PROJECT, project, progress, imposedMeta,
                this::onParseSuccess, this::onParseError);
    }

    private void onParseSuccess(ImportResult result) {
        this.importResult = result;
        this.readyToUpload = !result.hasErrors();
        initMappingState();
        if (result.hasErrors()) {
            String msg = result.errors().size() + " ligne(s) ignorée(s) lors du chargement";
            setPendingGrowl(SEVERITY_WARN, TEMPLATE_FORM_CC_TEMPLATE_FORM_TEMPLATE_GROWL, "Import partiel", msg);
        }
    }

    private void onParseError(Exception e) {
        setPendingGrowl(SEVERITY_ERROR, null, "Erreur", "Échec du chargement du fichier : " + MessageUtils.describe(e));
    }

    private void setPendingGrowl(String severity, String target, String summary, String detail) {
        pendingGrowlSeverity = severity;
        pendingGrowlTarget = target;
        pendingGrowlSummary = summary;
        pendingGrowlDetail = detail;
    }

    /** Bound to p:poll — runs on a real request thread, so this is where the pending growl (if any) is safely flushed. */
    public void pollProgress() {
        if (progress.isFinished()) {
            flushPendingGrowl();
            progress.reset();
        }
    }

    private void flushPendingGrowl() {
        if (pendingGrowlSeverity == null) return;
        FacesMessage.Severity sev = switch (pendingGrowlSeverity) {
            case SEVERITY_WARN -> FacesMessage.SEVERITY_WARN;
            case SEVERITY_ERROR -> FacesMessage.SEVERITY_ERROR;
            default -> FacesMessage.SEVERITY_INFO;
        };
        FacesContext.getCurrentInstance().addMessage(pendingGrowlTarget,
                new FacesMessage(sev, pendingGrowlSummary, pendingGrowlDetail));
        if (pendingGrowlTarget != null) {
            PrimeFaces.current().ajax().update(pendingGrowlTarget);
        }
        pendingGrowlSeverity = null;
        pendingGrowlTarget = null;
        pendingGrowlSummary = null;
        pendingGrowlDetail = null;
    }
}
